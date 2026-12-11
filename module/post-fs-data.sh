#!/system/bin/sh
# Runs before /data is mounted? No: post-fs-data runs after /data is mounted.
# Keep this short; it blocks boot.

BASE=/data/adb/pgyvpn
mkdir -p "$BASE/lib" "$BASE/run" "$BASE/native-logs" 2>/dev/null
chmod 700 "$BASE" 2>/dev/null
[ -f "$BASE/config.env" ] && chmod 600 "$BASE/config.env" 2>/dev/null
exit 0
