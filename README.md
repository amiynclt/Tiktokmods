# HushLSP — TikTok 48.0.4

HushLSP is an LSPosed module project targeting the TikTok package `com.zhiliaoapp.musically`.

## Build

The GitHub Actions workflow **Build HushLSP APK** builds the debug APK on pushes to `main` or `hushlsp-runtime-port-48.0.4`, and can also be run manually.

Download the `HushLSP-debug-APK` artifact from the workflow run.

## Install

1. Install the APK.
2. Open LSPosed and enable HushLSP.
3. Select TikTok (`com.zhiliaoapp.musically`) in the module scope.
4. Force-stop and reopen TikTok.

The module checks the TikTok version and only installs hooks when the version begins with **48.0.4**. Other versions are intentionally skipped.

## Important

- This is a **debug build**, not a release-signed production APK.
- A successful CI build confirms compilation and packaging only. It does not prove every hook works correctly on a real device.
- Back up TikTok settings/data before testing. Disable the module in LSPosed if TikTok crashes.
- The current catalogue contains existing HushLSP features and runtime-port candidates; it is not a claim of full HushFeed feature parity.
- HushFeed-derived runtime ports must preserve the upstream project's GPLv3 licensing and attribution where its code is incorporated.
