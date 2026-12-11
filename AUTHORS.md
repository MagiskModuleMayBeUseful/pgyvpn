# Authors

This module is maintained by **MagiskModuleMayBeUseful**, an organization for
root-module tooling where individual authors stay anonymous. No personal
names or handles are listed here by design; report issues through the
organization, not through individual maintainers.

The module runs the proprietary Oray PgyVisitor SDK. That SDK is not part of
this repository and is not redistributed: `fetch-sdk.sh` extracts
`libpgysdwanclient.so` from an APK you provide, and the resulting module zip
(built locally by `build.sh`) must stay private.

Upstream credit: the `com.oray.vpnnativelib` wrapper classes in
`host/src/com/oray/vpnnativelib/` reimplement the JNI surface of Oray's SDK
for interop; all rights to the SDK remain with Oray. PgyVisitor and Pgy are
trademarks of Oray.
