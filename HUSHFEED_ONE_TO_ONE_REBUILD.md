# HushFeed One-to-One Rebuild

## Objective

Rebuild HushFeed v0.86.0 feature-for-feature for global TikTok 48.0.4, with no placeholder implementations and no feature counted complete merely because a setting or catalogue entry exists.

## Pinned parity target

- Upstream: https://github.com/SysAdminDoc/HushFeed
- Reference release: v0.86.0
- Target package: `com.zhiliaoapp.musically`
- Target version: TikTok 48.0.4 (version code 2024800040)
- Reference release: 158 patches
- Source catalogue: inspect and record the exact release tag/commit and all patch IDs before implementation.
- Reference bundle: `patches-bundle.json`; source catalogue: `patches-list.json`.

Do not silently mix the current upstream main branch with the pinned release. The main branch may contain entries beyond the published v0.86.0 bundle. Record any difference separately.

## Fidelity requirement

For every upstream patch, preserve:
1. User-visible name, description, category, default state and settings behavior.
2. Actual behavior, including edge cases and supported TikTok UI/content types.
3. Required DEX, resource, manifest, native, preference or runtime changes.
4. Compatibility checks and failure behavior.
5. Localization and settings placement where present.

A setting, stub, log message, or detected method is not an implementation. Mark a patch complete only after source-level implementation and the relevant automated or device verification evidence exist.

## Architecture

HushFeed is a Morphe patch bundle. Its behavior includes patch-time APK transformations as well as injected/runtime behavior. A pure LSPosed runtime-hook rewrite must not be presented as one-to-one parity where the original requires DEX/resource/manifest transformations.

Use the original patch sources and the Morphe patching model as the parity baseline. Use NexAlloy as a reference for LSPosed/runtime integration where that is technically appropriate. Keep patch-time transformations and runtime hooks as explicit, separately tested layers. Preserve the requirement for an in-app HushFeed-style settings page.

Do not replace a patch-time operation with a guessed runtime hook just to keep everything inside LSPosed. Where an LSPosed-only implementation cannot reproduce the original behavior, document that limitation and implement the correct patch-time equivalent.

## Rebuild procedure

1. Inventory the complete v0.86.0 source and bundle. Extract every patch ID, category, metadata, source file, resource and dependency.
2. Produce a machine-readable parity ledger with one row per patch and fields for source, implementation status, dependencies, compatibility, tests and evidence.
3. Compare the existing HushLSP work against the upstream source. Reuse only code that passes review; do not inherit unverified stubs or false completion statuses.
4. Implement in batches of up to 20 independent patches, keeping dependencies ordered.
5. Build through GitHub Actions using pinned toolchain versions. Every commit must build before the next batch is considered stable.
6. Add static checks for missing patch IDs, missing settings, unresolved hook targets, duplicate IDs and unsupported target builds.
7. Test on the exact TikTok 48.0.4 target. Record hook/patch installation diagnostics, feature-specific results and crash logs.
8. Compare the final patch inventory against all 158 release patches. Report any excluded patch and the technical reason; do not claim 100% parity if any remain.

## Required categories

Inventory and implement every category in the upstream v0.86.0 catalogue, including but not limited to feed, touch controls, playback, downloads, comments/inbox, privacy, screen time, appearance/interface and advanced options. The upstream catalogue, not this list, is authoritative.

## Build and verification rules

- Pin the exact HushFeed release and target TikTok build. Reject mismatched APKs rather than applying uncertain hooks.
- Do not commit APKs, signing keys, OAuth tokens or other secrets.
- Use GitHub Actions for Android builds; do not require a local Android SDK if CI can provide the pinned toolchain.
- Keep the original signing key private and never request it in chat.
- Separate CI compilation success from patch-application success and device/runtime success.
- Save build artifacts, test reports, parity ledger and diagnostics for every milestone.
- Follow the upstream repository's GPL-3.0 license and preserve required notices for copied or modified code.

## Completion definition

The rebuild is complete only when all 158 patches in the pinned v0.86.0 release have matching behavior, settings and compatibility, all required patch-time and runtime components are present, CI builds successfully, and feature-by-feature verification on the target TikTok build is documented. Any unverified behavior must remain explicitly marked unverified.
