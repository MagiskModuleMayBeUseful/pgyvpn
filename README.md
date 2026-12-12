# pgyvpn

Maintained by **MagiskModuleMayBeUseful** (anonymous authors; see
[AUTHORS.md](./AUTHORS.md)).

Root module (APatch/Magisk/KernelSU) that runs the official PgyVisitor Android
SD-WAN client without the PgyVisitor app installed. The host is a root
`app_process` running `dev.pgyvpn.host.Main` from a bundled dex; it creates its
own TUN device (`oray_vnc`) instead of using Android's VpnService, so it does
not occupy the single VPN slot and can coexist with a main VPN.

Layout:

- `sdk/libpgysdwanclient.so` — the official SDK native library (arm64-v8a).
  **Not in this repository**: provision it locally with `fetch-sdk.sh`. It is
  Oray proprietary software: keep the resulting zip private and do not
  redistribute it.
- `host/src/com/oray/vpnnativelib/` — reimplemented Java wrapper classes
  matching the JNI signatures the library expects. The official app is not
  needed at runtime.
- `host/src/dev/pgyvpn/host/` — the host: config, SDK reflection facade,
  TUN/JNI, route management, underlay watcher, supervisor-facing status.
- `native/pgyhost.c` — JNI helper: `open("/dev/net/tun")`, TUNSETIFF,
  address/MTU/UP, machine-code JNI bridge, socket protect
  (SO_BINDTODEVICE / SO_MARK).
- `module/bin/pgyctl.sh` — allowlisted control backend for the WebUI.
- `module/webroot/index.html` — module control panel (KernelSU/APatch WebUI).

## Build

Provision the SDK first, from an APK you downloaded yourself:

```bash
./fetch-sdk.sh /path/to/PgyVisitor.apk
# or: PGY_APK=/path/to/PgyVisitor.apk ./fetch-sdk.sh
```

The script extracts `lib/arm64-v8a/libpgysdwanclient.so`, verifies its sha256
against the known-good 1.1.1.6 build (from PgyVisitor 6.17.1), and records
provenance in the gitignored `sdk/.source`. Then:

```bash
./build.sh
# -> out/pgyvpn-0.2.0.zip
```

Needs `~/Android/Sdk` (build-tools, platform android-36, NDK 29), JDK 17, `zip`.
On NixOS the NDK clang is run through `steam-run` automatically.

### CI build

`.github/workflows/build.yml` runs on manual dispatch and monthly on the 12th
at 00:13 Asia/Shanghai. It downloads the official PgyVisitor APK from the
distributor linked by Oray (or from `PGY_APK_URL` if that secret is set),
extracts the SDK with `./fetch-sdk.sh --strict`, builds the module, and uploads
the ready-to-flash `pgyvpn-0.2.0.zip` as an artifact. `--strict` makes the
build fail if Oray ships a different SDK than the 1.1.1.6 the wrappers target.

GitHub's `schedule` is best-effort: it can be delayed by tens of minutes or
skipped. For an exact monthly trigger, call `gh workflow run build.yml` from
an external timer (systemd timer or cron) on an always-on machine; keep the
in-repo schedule only as a fallback.

The SDK `.so` is never committed to git; the workflow downloads the APK and
extracts it at build time. The artifact therefore contains the Oray library:
on a public repository, anyone who can read the repository can download the
artifact, so publish it only if you have the right to redistribute it.

## Install

1. Device is arm64, rooted (APatch, Magisk or KernelSU).
2. Install `out/pgyvpn-0.2.0.zip` as a module and reboot
   (APatch: `apd module install out/pgyvpn-0.2.0.zip`).
3. Open the module in the manager to reach the WebUI, or edit
   `/data/adb/pgyvpn/config.env` (root only, mode 600) and run
   `su -c '/data/adb/modules/pgyvpn/service.sh'`.
4. Stop with `su -c 'touch /data/adb/pgyvpn/disable'` (or remove the module).

`config.env` is copied from `defaults.env` on first start. Two login modes:

- `login_mode=account` with `account=` / `password=` (no app needed).
- `login_mode=token` with `access_token=` and optional `refresh_token=`,
  `device_token=`; `token_prefs=` can import the official app's `config.xml` if
  it happens to be installed. The access token is a JWT. If it is expired or
  within 5 minutes of `exp` when starting, or while running, the host refreshes
  it with the stored refresh token through the official
  `/authorize/refreshing` API and writes the new `access_token` /
  `refresh_token` back to `config.env` (mode 600). Accepted account logins
  also persist their fresh tokens.

### Testing account login

Account login needs no app and no token; test it end to end on your own
account:

1. Panel → 配置 → 登录与账号: set `login_mode=account`, fill `account` and
   `password` (leave the secret field blank to keep the stored one), and set
   `login_fallback_token=0` if you want a failed password to fail loudly
   instead of silently retrying the token path. Save & restart.
2. Watch the log:
   `su -c 'tail -f /data/adb/pgyvpn/pgy-host.log'`. Account login uses the
   official app's HTTPS flow (password RSA-encrypted in memory, never logged):
   success prints `http POST .../visitor/login -> 200`, `account login ok`,
   then `callback onLogin` / `login ok`. A wrong password prints
   `account login failed: ...`, the host exits with code 4, and the
   supervisor waits 5 min before retrying (no hot loop against the API).
3. Confirm in the panel: state `connected`, a virtual IP, your group/nick.
   `ping` a member's virtual IP to prove the tunnel carries traffic.

Account login follows the official app's HTTPS API (the password is encrypted
with the server's RSA key and never logged). If the log shows HTTP 400
`code=400035 客户端授权数不足`, the account simply has no free client
authorization: free or add one in the Pgy management console, or stay on token
mode. The module does not bypass licensing, and with
`login_fallback_token=1` it falls back to the stored token. A rejected login
makes the supervisor wait 5 min before retrying.

Keep `login_mode=token` if you do not want the account password stored in
`config.env`; token mode now refreshes across days as long as the refresh
token itself is still valid. The panel shows the token's `exp` so an expired
token is visible before a restart tries to use it.

## Control panel

KernelSU/APatch managers show `module/webroot/index.html` as the module's
WebUI. It talks to `module/bin/pgyctl.sh` through the manager's `ksu.exec`
bridge and offers:

- status (state, virtual IP, group/nick, PID, underlay interface), refreshed
  every 5 s while open;
- start / stop / restart (writes or clears the `disable` flag);
- host logs (`pgy-host.log` tail, last 200 lines);
- a "设备" tab listing the members visible to the account in the current
  groups: online state, virtual IP, LAN IP/prefix, platform, member type,
  tunnel type, group name and MAC, with the current device marked. The list
  comes from the SDK's member callbacks and `run/members.json`; it only
  includes members the account is allowed to see, and there is no public WAN
  IP. Platform and tunnel values can be `UNKNOWN` when the peer does not
  report them. Members also present in multiple group entries are shown once;
- a config editor that shows only the fields relevant to the selected login
  mode (account/password/fallback for account mode; token fields for token
  mode); routing, underlay, SDK and timing knobs live under a collapsed
  "高级参数" section. Secret fields are never sent to the browser; saving
  with a secret field left blank keeps the current value.
- access-token expiry, decoded locally from the JWT (`exp`), so a token that
  dies across days is visible before it bites.

The panel only runs allowlisted commands; there is no general shell behind it.
It uses the WebUI bridge's callback form of `ksu.exec` (APatch and KernelSU
both return only the last output line from the synchronous form), so status,
config and logs are read in full. The manager's module-list description also
follows the host state (未运行 / 正在启动… / 已连接 · IP · Wi-Fi|蜂窝 /
已停止 / 登录失败，等待重试).

## Network switching

The SDK probes the default route once at login and pins its P2P tunnels to that
interface for the life of the process. Two mechanisms keep a switch from
wedging the tunnel:

- `service.sh` waits at boot (up to `net_wait_sec`, default 180 s) for the
  default route to settle, preferring a `wlan*` interface **only when Wi-Fi is
  actually enabled** (`settings get global wifi_on`). Cellular-only boots start
  as soon as any default route exists. Manual starts from the panel skip this
  wait.
- With `net_follow_switch=1` (default), the host samples the default interface
  every `net_check_sec` (default 5) seconds. When it changes twice in a row to
  a different physical interface (wlan*/rmnet*/eth*/...), the host exits with
  code 3, which the supervisor restarts after ~2 s, so the SDK re-binds its
  tunnels to the new underlay. Wi-Fi→cellular and cellular→Wi-Fi both work.
- The host also exits non-zero after 3 consecutive login errors and the
  supervisor restarts it, clearing stale bindings in that case too.

The current underlay is written to `run/status.json` and shown in the panel.

## Checks

```bash
su -c 'tail -n 80 /data/adb/pgyvpn/pgy-host.log'
su -c 'tail -n 40 /data/adb/pgyvpn/host-stdout.log'
su -c 'cat /data/adb/pgyvpn/run/status.json'
su -c 'ip -4 addr show oray_vnc'
su -c 'ip route show table 40000'
su -c 'ip -4 rule | grep -w 40000'
su -c 'ping -c 3 172.16.1.130'   # a pgy member's virtual IP
```

The official SDK writes its own logs to `/data/adb/pgyvpn/native-logs/` when
`native_log_level` is enabled.

## Notes

- `route_mode=rule` (default) keeps coexistence: member prefixes go to table
  `table_id` (default 40000) via a high-priority `ip rule`; the main routing
  table and the main VPN are untouched. Do not flush the table in scripts:
  cleanup only deletes routes on `dev <ifname>` and rules that carry
  `to <cidr> lookup <table>`.
- Pick a `table_id` no other VPN uses (NekoBox keeps its fwmark table at 31000).
- `protect_mode=none` is usually fine on root; `iface` binds the SDK's internet
  sockets with SO_BINDTODEVICE when the native library falls back to
  `VpnService.protect` (for example under a restrictive SELinux policy).
  `protect_iface=auto` probes the default route.
- `network_export=off` by default; `on` adds `0.0.0.0/0` to the tunnel and
  conflicts with a main VPN.
- IPv4 only; no system DNS takeover, broadcast/multicast discovery or UI in
  0.2.0. Android's always-on/lockdown VPN settings do not manage this host
  (it is not a VpnService); no such integration is provided.
- The official lib is 4 KB-page aligned; Android 15+ devices configured for
  16 KB pages may refuse to load it.
- `/data/adb/pgyvpn/config.env` and logs contain plaintext credentials/tokens
  and member names. Keep them private; the module zip contains Oray binaries,
  so keep it private too.
- Use of the official service remains subject to Oray's terms.
