#!/system/bin/sh
# pgyctl: allowlisted control backend for the module WebUI.
# Every command runs as root. There is intentionally no generic shell here.
#
#   pgyctl.sh status
#   pgyctl.sh start | stop | restart
#   pgyctl.sh logs [lines]
#   pgyctl.sh members
#   pgyctl.sh config-get
#   pgyctl.sh config-set <key> <base64(value)>

MODDIR=${0%/*}/..
. "$MODDIR/bin/desc.sh"
BASE=/data/adb/pgyvpn
CONF=$BASE/config.env
STATUS=$BASE/run/status.json
SVC=$MODDIR/service.sh
IP=/system/bin/ip

die() { echo "error=$*" >&2; exit 1; }

cfg() {
    v=$(sed -n "s/^$1=//p; s/^export $1=//p" "$CONF" 2>/dev/null | tail -n 1)
    case "$v" in
        \"*\") v=${v#\"}; v=${v%\"} ;;
        \'*\') v=${v#\'}; v=${v%\'} ;;
    esac
    printf '%s' "$v"
}

jstr() { printf '%s' "$J" | sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
jnum() { printf '%s' "$J" | sed -n "s/.*\"$1\":\([0-9][0-9]*\).*/\1/p"; }

elapsed_sec() {
    local e d h m s r
    e=$(ps -o ELAPSED= -p "$1" 2>/dev/null | tr -d ' ')
    [ -n "$e" ] || { echo 0; return; }
    d=0
    case "$e" in
        *-*) d=${e%%-*}; e=${e#*-} ;;
    esac
    h=0; m=0; s=0
    case "$e" in
        *:*:*) h=${e%%:*}; r=${e#*:}; m=${r%%:*}; s=${r#*:} ;;
        *:*) m=${e%%:*}; s=${e#*:} ;;
        *) s=$e ;;
    esac
    echo $((d * 86400 + h * 3600 + m * 60 + s))
}

live_dev() {
    probe=$(cfg protect_iface_probe)
    [ -n "$probe" ] || probe=223.5.5.5
    $IP route get "$probe" 2>/dev/null | sed -n 's/.* dev \([^ ]*\).*/\1/p'
}

jwt_exp() {
    tok=$(cfg access_token)
    [ -n "$tok" ] || { echo 0; return; }
    p=$(printf '%s' "$tok" | cut -d. -f2 | tr '_-' '/+')
    case $((${#p} % 4)) in
        2) p="$p==" ;;
        3) p="$p=" ;;
    esac
    e=$(printf '%s' "$p" | /system/bin/base64 -d 2>/dev/null \
        | sed -n 's/.*"exp"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p')
    printf '%s' "${e:-0}"
}

valid_pid() {
    [ -n "$1" ] && [ -r "/proc/$1/cmdline" ] \
        && tr '\0' ' ' < "/proc/$1/cmdline" 2>/dev/null | grep -q "$2"
}

cleanup_routes() {
    local table ifn line cidr pref
    table=$(cfg table_id)
    [ -n "$table" ] || table=40000
    ifn=$(cfg ifname)
    [ -n "$ifn" ] || ifn=oray_vnc
    $IP link del "$ifn" 2>/dev/null
    # Only routes that point at our interface; the table is shared.
    $IP route show table "$table" 2>/dev/null | while IFS= read -r line; do
        case "$line" in
            *"dev $ifn"*)
                cidr=${line%% *}
                $IP route del "$cidr" dev "$ifn" table "$table" 2>/dev/null
                ;;
        esac
    done
    # Only destination rules into our table; never flush the table or
    # other apps' fwmark rules.
    $IP rule show 2>/dev/null | while IFS= read -r line; do
        case "$line" in
            *"to "*"lookup $table"*)
                pref=${line%%:*}
                $IP rule del pref "$pref" 2>/dev/null
                ;;
        esac
    done
}

stop_host() {
    local n
    touch "$BASE/disable" 2>/dev/null
    sup=$(cat "$BASE/run/supervisor.pid" 2>/dev/null)
    if valid_pid "$sup" pgyvpn; then
        kill "$sup" 2>/dev/null
        n=0
        while [ "$n" -lt 3 ] && kill -0 "$sup" 2>/dev/null; do
            n=$((n + 1))
            sleep 1
        done
        kill -9 "$sup" 2>/dev/null
    fi
    # Exact full-cmdline match: the host rewrites its argv to "pgy-host" and
    # its comm is "main", so a name or substring match is wrong here.
    if command -v pkill >/dev/null 2>&1; then
        pkill -f -x pgy-host 2>/dev/null
    else
        killall -q pgy-host 2>/dev/null
    fi
    n=0
    while pidof pgy-host >/dev/null 2>&1 && [ "$n" -lt 5 ]; do
        n=$((n + 1))
        sleep 1
    done
    if pidof pgy-host >/dev/null 2>&1; then
        pkill -9 -f -x pgy-host 2>/dev/null
    fi
    rm -f "$BASE/run/supervisor.pid"
    sleep 1
    # app_process dies on SIGTERM without running the JVM shutdown hook, so
    # the shell has to do the cleanup the hook would have done.
    cleanup_routes
    rm -f "$BASE/run/members.json"
    printf '{"state":"stopped","updated":%s}\n' "$(date +%s)" > "$STATUS.tmp" 2>/dev/null \
        && mv -f "$STATUS.tmp" "$STATUS" 2>/dev/null
    set_module_desc "已停止"
}

status() {
    J=$(cat "$STATUS" 2>/dev/null)
    host_pid=$(pidof pgy-host 2>/dev/null | cut -d' ' -f1)
    sup_pid=$(cat "$BASE/run/supervisor.pid" 2>/dev/null)
    valid_pid "$sup_pid" pgyvpn || sup_pid=
    echo "webui=1"
    echo "enabled=$(cfg enabled)"
    if [ -f "$BASE/disable" ]; then echo "disabled=1"; else echo "disabled=0"; fi
    echo "pid=${host_pid:--}"
    echo "supervisor=${sup_pid:--}"
    echo "state=$(jstr state)"
    echo "error=$(jstr error)"
    echo "virtual_ip=$(jstr virtual_ip)"
    echo "prefix=$(jnum prefix)"
    echo "group=$(jstr group)"
    echo "nick=$(jstr nick)"
    if [ -n "$host_pid" ]; then
        echo "uptime_sec=$(elapsed_sec "$host_pid")"
    else
        echo "uptime_sec=0"
    fi
    echo "underlay=$(jstr underlay)"
    echo "live_dev=$(live_dev)"
    echo "token_exp=$(jwt_exp)"
    echo "version=$(sed -n 's/^version=//p' "$MODDIR/module.prop" 2>/dev/null)"
}

config_get() {
    for k in enabled login_mode account login_extra login_flag login_fallback_token \
        token_prefs ifname mtu route_mode table_id rule_priority network_export \
        protect_mode protect_iface protect_iface_probe protect_mark native_log_level \
        restart_delay net_wait_sec net_follow_switch net_check_sec login_timeout_sec \
        member_timeout_sec sdk_appid ip_bin; do
        echo "$k=$(cfg "$k")"
    done
    for s in password access_token refresh_token device_token sdk_appkey; do
        if [ -n "$(cfg "$s")" ]; then echo "${s}_set=1"; else echo "${s}_set=0"; fi
    done
}

validate() {
    case "$1" in
        enabled|login_flag|login_fallback_token|net_follow_switch)
            case "$2" in 0|1|true|false|yes|no) ;; *) die "bad boolean for $1" ;; esac ;;
        login_mode) case "$2" in account|token) ;; *) die "bad login_mode" ;; esac ;;
        route_mode) case "$2" in rule|main) ;; *) die "bad route_mode" ;; esac ;;
        network_export) case "$2" in off|on|auto) ;; *) die "bad network_export" ;; esac ;;
        protect_mode) case "$2" in none|iface|mark|both) ;; *) die "bad protect_mode" ;; esac ;;
        mtu|table_id|rule_priority|native_log_level|restart_delay|net_wait_sec|net_check_sec|login_timeout_sec|member_timeout_sec)
            case "$2" in ''|*[!0-9-]*) die "bad number for $1" ;; esac ;;
        ifname|ip_bin|protect_iface_probe)
            case "$2" in *' '*) die "no spaces allowed in $1" ;; esac ;;
    esac
}

if [ ! -d "$MODDIR" ] || [ ! -f "$SVC" ]; then
    die "module files not found at $MODDIR"
fi

case "$1" in
    status)
        status
        ;;
    start)
        rm -f "$BASE/disable"
        NO_WAIT=1 sh "$SVC"
        echo "started"
        ;;
    stop)
        stop_host
        echo "stopped"
        ;;
    restart)
        stop_host
        rm -f "$BASE/disable"
        NO_WAIT=1 sh "$SVC"
        echo "restarted"
        ;;
    logs)
        n=${2:-120}
        case "$n" in ''|*[!0-9]*) n=120 ;; esac
        [ "$n" -gt 0 ] 2>/dev/null || n=120
        [ "$n" -le 500 ] 2>/dev/null || n=500
        if [ -f "$BASE/pgy-host.log" ]; then
            tail -n "$n" "$BASE/pgy-host.log"
        else
            die "no log yet"
        fi
        ;;
    members)
        if [ -f "$BASE/run/members.json" ]; then
            cat "$BASE/run/members.json"
        else
            printf '%s\n' '{"members":[]}'
        fi
        ;;
    config-get)
        config_get
        ;;
    config-set)
        key=$2
        b64=$3
        [ -n "$key" ] || die "usage: config-set <key> <base64(value)>"
        case "$key" in
            enabled|login_mode|account|password|login_extra|login_flag|login_fallback_token|\
            access_token|refresh_token|device_token|token_prefs|ifname|mtu|route_mode|table_id|\
            rule_priority|network_export|protect_mode|protect_iface|protect_iface_probe|\
            protect_mark|native_log_level|restart_delay|net_wait_sec|net_follow_switch|\
            net_check_sec|login_timeout_sec|member_timeout_sec|sdk_appid|sdk_appkey|ip_bin)
                ;;
            *) die "key not editable: $key" ;;
        esac
        val=
        if [ -n "$b64" ]; then
            val=$(printf '%s' "$b64" | /system/bin/base64 -d 2>/dev/null) \
                || die "invalid base64"
        fi
        case "$val" in
            *'
'*) die "newline not allowed" ;;
        esac
        validate "$key" "$val"
        [ -f "$CONF" ] || : > "$CONF"
        tmp=$CONF.tmp
        found=0
        while IFS= read -r line || [ -n "$line" ]; do
            case "$line" in
                "$key="*|"export $key="*)
                    printf '%s=%s\n' "$key" "$val"
                    found=1
                    ;;
                *) printf '%s\n' "$line" ;;
            esac
        done < "$CONF" > "$tmp"
        if [ "$found" = "0" ]; then
            printf '%s=%s\n' "$key" "$val" >> "$tmp"
        fi
        chmod 600 "$tmp"
        mv -f "$tmp" "$CONF"
        echo "ok=$key"
        ;;
    *)
        die "usage: pgyctl.sh {status|start|stop|restart|logs|members|config-get|config-set}"
        ;;
esac
exit 0
