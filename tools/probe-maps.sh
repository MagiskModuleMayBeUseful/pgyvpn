#!/system/bin/sh
# Starts the pgy host once and samples its SDK mappings to detect duplicate copies.
BASE=/data/adb/pgyvpn
MOD=/data/adb/modules_update/pgyvpn
PKG=dandelion.com.oray.dandelion

mkdir -p "$BASE/run"
if [ -f "$BASE/run/supervisor.pid" ]; then
    kill "$(cat "$BASE/run/supervisor.pid")" 2>/dev/null
    rm -f "$BASE/run/supervisor.pid"
fi
pkill -f 'dev.pgyvpn.host.Main' 2>/dev/null
sleep 1

APK=$(pm path "$PKG" 2>/dev/null | sed -n 's/^package://p' | grep '/base\.apk$' | head -n 1)
if [ -z "$APK" ]; then
    echo "official apk not found"
    exit 1
fi

ANDROID_DATA=/data ANDROID_ROOT=/system \
    /system/bin/app_process \
        -Djava.class.path="$MOD/host/pgy-host.dex" \
        -Djava.library.path="$BASE/lib" \
        /system/bin --nice-name=pgy-probe \
        dev.pgyvpn.host.Main "$BASE" "$APK" "$BASE/lib" "$BASE/lib/libpgyhost.so" \
        > /data/local/tmp/probe.out 2>&1 &

PID=""
i=0
while [ "$i" -lt 60 ]; do
    PID=$(pidof pgy-probe)
    if [ -n "$PID" ]; then
        break
    fi
    i=$((i + 1))
    sleep 0.05
done
if [ -n "$PID" ]; then
    echo "== pid $PID =="
    : > /data/local/tmp/probe-maps.txt
    while kill -0 "$PID" 2>/dev/null; do
        cat "/proc/$PID/maps" 2>/dev/null >> /data/local/tmp/probe-maps.txt
    done
    grep -E 'pgysdwan|\.so' /data/local/tmp/probe-maps.txt | awk '{print $1, $6}' | sort -u | grep -E 'pgysdwan|pgyhost' || true
    echo "== sdk mappings: $(grep -c pgysdwan /data/local/tmp/probe-maps.txt) =="
    echo "== unique sdk files: $(grep pgysdwan /data/local/tmp/probe-maps.txt | awk '{print $6}' | sort -u | tr '\n' ' ') =="
else
    echo "probe process not found"
fi
sleep 2
echo "== tail output =="
tail -n 15 /data/local/tmp/probe.out 2>/dev/null
