#!/system/bin/sh
# Starts the Pgy SD-WAN host and supervises it.
# The host runs as root app_process with the arm64 SDK bundled in this module;
# it creates its own TUN and does not use the Android VpnService slot.
# The official PgyVisitor app is not required at runtime.
#
# Set NO_WAIT=1 to skip the boot network wait (manual starts from the WebUI).

MODDIR=${0%/*}
BASE=/data/adb/pgyvpn
LOG=$BASE/pgy-host.log
. "$MODDIR/bin/desc.sh"

log() {
    echo "$(date '+%m-%d %H:%M:%S') supervisor: $*" >> "$LOG"
}

mkdir -p "$BASE/lib" "$BASE/run" "$BASE/native-logs" 2>/dev/null
chmod 700 "$BASE" 2>/dev/null

if [ ! -f "$BASE/config.env" ]; then
    cp "$MODDIR/defaults.env" "$BASE/config.env" 2>/dev/null
fi
chmod 600 "$BASE/config.env" 2>/dev/null
. "$BASE/config.env" 2>/dev/null

case "$enabled" in
    1|true|yes) ;;
    *) set_module_desc "已停用"; log "disabled in config.env"; exit 0 ;;
esac

# Serialize concurrent starts (boot, panel, CLI): two supervisors would each
# start a host, and the second loses the login and TUN races.
LOCK="$BASE/run/service.lock"
n=0
while ! mkdir "$LOCK" 2>/dev/null; do
    holder=$(cat "$LOCK/pid" 2>/dev/null)
    if [ -n "$holder" ] && ! kill -0 "$holder" 2>/dev/null; then
        rm -rf "$LOCK"
        continue
    fi
    n=$((n + 1))
    if [ "$n" -ge 10 ]; then
        log "another start is in progress, giving up"
        exit 0
    fi
    sleep 1
done
echo $$ > "$LOCK/pid"
set_module_desc "正在启动…"
trap 'rm -f "$LOCK/pid"; rmdir "$LOCK" 2>/dev/null' EXIT

case "$(getprop ro.product.cpu.abilist) $(getprop ro.product.cpu.abi)" in
    *arm64*) ;;
    *) set_module_desc "设备不支持（需 arm64）"; log "arm64 device required (official SDK ships arm64-v8a only)"; exit 1 ;;
esac

if [ -f "$BASE/host-stdout.log" ]; then
    SIZE=$(wc -c < "$BASE/host-stdout.log" 2>/dev/null)
    [ -n "$SIZE" ] && [ "$SIZE" -gt 2097152 ] && mv -f "$BASE/host-stdout.log" "$BASE/host-stdout.log.1"
fi

i=0
while [ "$i" -lt 120 ]; do
    [ "$(getprop sys.boot_completed)" = "1" ] && break
    i=$((i + 1))
    sleep 1
done

LIB="$BASE/lib/libpgysdwanclient.so"
BUNDLED_SDK="$MODDIR/lib/libpgysdwanclient.so"
if [ ! -s "$BUNDLED_SDK" ]; then
    set_module_desc "模块文件缺失（SDK）"
    log "module payload missing: $BUNDLED_SDK (see README: SDK provisioning)"
    exit 1
fi
if [ ! -s "$LIB" ] || [ "$BUNDLED_SDK" -nt "$LIB" ]; then
    log "installing bundled libpgysdwanclient.so"
    cp -f "$BUNDLED_SDK" "$LIB"
    chmod 644 "$LIB"
fi

HOST_DEX="$MODDIR/host/pgy-host.dex"
HOST_LIB="$BASE/lib/libpgyhost.so"
if [ ! -s "$HOST_DEX" ] || [ ! -s "$MODDIR/lib/libpgyhost.so" ]; then
    set_module_desc "模块文件缺失"
    log "module payload missing: $HOST_DEX or $MODDIR/lib/libpgyhost.so"
    exit 1
fi
cp -f "$MODDIR/lib/libpgyhost.so" "$HOST_LIB"
chmod 755 "$HOST_LIB" 2>/dev/null

if [ -f "$BASE/run/supervisor.pid" ]; then
    OLD=$(cat "$BASE/run/supervisor.pid" 2>/dev/null)
    # The pid file survives reboots, so the pid may belong to an unrelated
    # process now. Only kill it when its cmdline still points at this module.
    if [ -n "$OLD" ] && [ -r "/proc/$OLD/cmdline" ] \
        && tr '\0' ' ' < "/proc/$OLD/cmdline" 2>/dev/null | grep -q pgyvpn; then
        kill "$OLD" 2>/dev/null
        n=0
        while [ "$n" -lt 3 ] && kill -0 "$OLD" 2>/dev/null; do
            n=$((n + 1))
            sleep 1
        done
        kill -9 "$OLD" 2>/dev/null
    fi
    rm -f "$BASE/run/supervisor.pid"
fi
# app_process rewrites its cmdline to the nice name, so the full command line
# is exactly "pgy-host"; its comm is "main" because ART renames the main
# thread. Match the exact cmdline, never a substring, to avoid killing shells.
if command -v pkill >/dev/null 2>&1; then
    pkill -f -x pgy-host 2>/dev/null
else
    killall -q pgy-host 2>/dev/null
fi
i=0
while pidof pgy-host >/dev/null 2>&1 && [ "$i" -lt 5 ]; do
    i=$((i + 1))
    sleep 1
done
if pidof pgy-host >/dev/null 2>&1; then
    log "pgy host did not exit on SIGTERM, sending SIGKILL"
    pkill -9 -f -x pgy-host 2>/dev/null
fi
sleep 1
/system/bin/ip link del "${ifname:-oray_vnc}" 2>/dev/null

# The SDK probes the default route once at login and pins its P2P tunnels to
# that interface for the life of the process. Starting while cellular is still
# the system default sends the tunnels out rmnet; they die when Wi-Fi takes
# over, and the SDK's relogin keeps the cached cellular binding (ENETUNREACH)
# until the process is restarted. So wait for Wi-Fi only when Wi-Fi is
# actually enabled; cellular-only devices start once any default route exists.
wait_network() {
    local HAVE_WLAN=0
    local WIFI_ON
    local PREFER_WLAN=0
    local N
    WIFI_ON=$(/system/bin/settings get global wifi_on 2>/dev/null)
    for N in /sys/class/net/wlan*; do
        [ -e "$N" ] && HAVE_WLAN=1
    done
    if [ "$HAVE_WLAN" = "1" ] && [ "$WIFI_ON" != "0" ]; then
        PREFER_WLAN=1
    fi
    local WAIT="${net_wait_sec:-180}"
    local i=0
    local ROUTE=
    while [ "$i" -lt "$WAIT" ]; do
        ROUTE=$(/system/bin/ip route get 223.5.5.5 2>/dev/null)
        case "$ROUTE" in
            *" dev wlan"*) break ;;
            *" dev lo "*) ;;
            *" dev "*)
                [ "$PREFER_WLAN" = "0" ] && break
                ;;
        esac
        i=$((i + 1))
        sleep 1
    done
    local DEV
    DEV=$(printf '%s\n' "$ROUTE" | sed -n 's/.* dev \([^ ]*\).*/\1/p')
    if [ "$i" -ge "$WAIT" ]; then
        log "network not ready after ${WAIT}s (dev=${DEV:-none}), starting anyway"
    elif [ "$i" -gt 0 ]; then
        log "network ready after ${i}s (dev=${DEV:-none})"
    else
        log "network already ready (dev=${DEV:-none})"
    fi
}

(
    # The lock belongs to the starter process, not to this long-lived
    # supervisor; a later start may hold a new lock on this same path.
    trap - EXIT
    # Detach from the caller (WebUI ksu.exec, adb shell). fd 1/2 are moved to
    # the log; the low extra fds (3-9) are the caller's pipe/socket duplicates
    # and must be closed or the caller waits for EOF. Do not touch fd 10
    # (mksh's script fd) or 11+: closing the su session sockets there kills
    # this supervisor.
    log "supervisor detaching from caller"
    exec </dev/null >>"$LOG" 2>&1
    for fd in 3 4 5 6 7 8 9; do
        eval "exec $fd>&-" 2>/dev/null
    done
    log "supervisor detached"
    FIRST=1
    while :; do
        if [ -f "$BASE/disable" ]; then
            log "disable flag found, stopping"
            exit 0
        fi
        if [ "$FIRST" = "1" ]; then
            [ -z "$NO_WAIT" ] && wait_network
            FIRST=0
        fi
        log "starting pgy host"
        set_module_desc "正在启动…"
        ANDROID_DATA=/data ANDROID_ROOT=/system \
            /system/bin/app_process \
                -Djava.class.path="$HOST_DEX" \
                -Djava.library.path="$BASE/lib" \
                /system/bin --nice-name=pgy-host \
                dev.pgyvpn.host.Main "$BASE" "$LIB" "$HOST_LIB" "$MODDIR" \
                >> "$BASE/host-stdout.log" 2>&1
        RC=$?
        log "pgy host exited rc=$RC"
        if [ "$RC" = "0" ]; then
            set_module_desc "已停止"
            exit 0
        fi
        if [ "$RC" = "3" ]; then
            set_module_desc "重连中…"
            sleep 2
        elif [ "$RC" = "4" ]; then
            # Credentials/tokens were rejected; back off hard so a wrong
            # password or a full client-license quota does not hammer the
            # login API. The panel's restart button retries immediately.
            set_module_desc "登录失败，等待重试"
            log "login rejected, backing off 300s"
            sleep 300
        else
            set_module_desc "重连中…"
            sleep "${restart_delay:-15}"
        fi
    done
) &
echo $! > "$BASE/run/supervisor.pid"
log "supervisor started, pid=$(cat "$BASE/run/supervisor.pid" 2>/dev/null)"
exit 0
