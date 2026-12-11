#!/system/bin/sh
# Best-effort cleanup when the module is removed. Reboot clears any rule left
# behind if the ip tooling on this device cannot delete it.

BASE=/data/adb/pgyvpn
touch "$BASE/disable" 2>/dev/null

if [ -f "$BASE/run/supervisor.pid" ]; then
    SUP=$(cat "$BASE/run/supervisor.pid" 2>/dev/null)
    if [ -n "$SUP" ] && [ -r "/proc/$SUP/cmdline" ] \
        && tr '\0' ' ' < "/proc/$SUP/cmdline" 2>/dev/null | grep -q pgyvpn; then
        kill "$SUP" 2>/dev/null
    fi
    rm -f "$BASE/run/supervisor.pid"
fi
# The host's argv is exactly "pgy-host" after the nice-name rewrite; its comm
# is "main", so only the exact full cmdline identifies it.
pkill -f -x pgy-host 2>/dev/null
i=0
while pidof pgy-host >/dev/null 2>&1 && [ "$i" -lt 3 ]; do
    i=$((i + 1))
    sleep 1
done
if pidof pgy-host >/dev/null 2>&1; then
    pkill -9 -f -x pgy-host 2>/dev/null
fi
sleep 1

. "$BASE/config.env" 2>/dev/null
TABLE="${table_id:-40000}"
/system/bin/ip link del "${ifname:-oray_vnc}" 2>/dev/null
# Delete only our destination rules; the table may be free now, but never
# flush it blindly in case another app picked it.
/system/bin/ip rule show 2>/dev/null | while read -r line; do
    case "$line" in
        *"to "*"lookup $TABLE"*)
            pref=${line%%:*}
            /system/bin/ip rule del pref "$pref" 2>/dev/null
            ;;
    esac
done
echo "pgyvpn stopped; pgy routes/rules, if any remain, are cleared by reboot" >&2
exit 0
