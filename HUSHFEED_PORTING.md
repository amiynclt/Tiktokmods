# HushFeed port — implementation ledger

Target: global TikTok 48.0.4, package com.zhiliaoapp.musically, version code 2024800040.

Upstream: https://github.com/SysAdminDoc/HushFeed (GPL-3.0).
The upstream patches-list.json is the source of truth for patch names, descriptions,
categories, options and target compatibility.

## Architecture decision

HushFeed is a Morphe patch bundle. Its Kotlin patch recipes modify TikTok DEX/resources
at patch time; its Java extension payload supplies runtime behavior after those changes.
An LSPosed module can provide runtime hooks, but cannot reproduce patch-time DEX/resource
rewrites merely by listing a switch. Therefore HushLSP uses two explicit implementation
classes:

1. Runtime port — LSPosed hooks for behavior that can be safely intercepted at runtime.
2. Patch-time port — a separate, explicit APK transformation stage for features whose
   upstream implementation rewrites DEX, resources, manifest, assets or app metadata.

Do not silently substitute one class for the other. Do not present a feature as working
until the implementation exists and its verification has passed.

## Non-negotiable acceptance criteria

A feature is implemented only when all are true:
- Its upstream patch and extension implementation have been inspected.
- Its target TikTok 48.0.4 call site/resource has build-specific evidence.
- Its setting is bound to a real implementation and safe default.
- The hook/patch is guarded to the supported package and build.
- It has a reproducible test, fixture, or on-device acceptance check.
- Failure is fail-closed and reported in diagnostics.

A successful Gradle build proves compilation and packaging only. It does not prove
that a hook resolves or that behavior works in TikTok.

## Current status

- The feature reference catalogue is metadata only. It must never be described as a
  working feature list or expose unimplemented toggles.
- The previous experimental standalone voice-comment resolver/settings page has been
  removed from the build path. Voice comments remain an upstream feature to port, not
  a verified HushLSP feature.
- Interface: Turn off screen transitions and Hide the launcher shortcuts have LSPosed runtime code and controls; device acceptance is still required.
- Privacy: Block contact list access and Block installed app scanning have LSPosed runtime code and controls; device acceptance is still required.
- Privacy: Device privacy guard now has runtime controls for clipboard reads and Google AdvertisingIdClient.Info; VPN hiding, root hiding and other device-identity paths are not ported.\n- Privacy: Location access governor currently blocks Android LocationManager access only. HushFeed also redirects TikTok's network location API, which is not yet ported; this entry is PARTIAL.
- All other entries remain NOT PORTED unless explicitly listed above. A successful APK build is not proof of runtime behavior.
- The existing HushLSP project bundle still contains legacy module code; it is not
  proof that HushFeed behavior has been ported.

## Porting order

1. Shared runtime foundation: preferences, pause gate, version guard, diagnostics,
   hook status and crash isolation.
2. Low-risk, runtime-observable features: feed filtering, playback controls,
   comment presentation and inbox visibility.
3. Interaction controls: confirmation gates, gesture remapping and navigation.
4. Download pipeline features, with explicit storage and permission handling.
5. Privacy features, each reviewed independently for account/network side effects.
6. Features requiring patch-time changes: resource/layout edits, DEX call-site
   rewrites, manifest/asset changes and app identity/signing behavior.

## Audit output

The build generates HUSHFEED_PORT_AUDIT.md from the upstream catalog. Every entry
starts as NOT PORTED. Status changes must be backed by source changes and tests;
the audit generator never marks a feature complete automatically.

- Downloads: Allow screenshots and Circle to Search now has an opt-in runtime Window FLAG_SECURE guard. This is a runtime approximation of upstream behavior, not the upstream DEX-scoped patch; verify on device and restart TikTok after changing it.


## Runtime DEX extension loader (new foundation)

HushLSP now contains an optional in-memory DEX loader, bootstrapped only in the
TikTok process. It reads `assets/hush-runtime.dex`, creates an
`InMemoryDexClassLoader` with TikTok's class loader as parent, and invokes
`io.hushlsp.runtime.EntryPoint.install(ClassLoader, Object)`. The extension
can add classes and register further LSPosed hooks without changing TikTok's
installed APK. The loader validates the DEX magic, is one-shot per process,
and logs failures without preventing the existing module hooks from loading.

Important limitations:
- This is class injection, not arbitrary rewriting of already-loaded ART methods.
  Existing TikTok methods still need verified LSPosed hooks or a supported ART
  instrumentation backend.
- The current repository does not yet package `hush-runtime.dex`. Until a
  compatible extension payload is built and added, the loader intentionally logs
  that the payload is absent and leaves existing hooks active.
- No Advanced Downloads behavior is marked implemented by this loader. Quality
  selection, codec switching, watermark removal, media extraction and batch
  saving still require TikTok 48.0.4 call-site research and real implementations.


## Runtime download work in progress (2026-12-05)

- Added a guarded LSPosed hook for TikTok 48.0.4's upstream-identified
  `Video.getDownloadAddr()` / `Video.getDownloadNoWatermarkAddr()` pair. When
  the new **Prefer watermark-free download URL** setting is enabled, the former
  returns the latter when available. This uses TikTok's existing clean-address
  accessor; it does not synthesize URLs or remove a watermark already baked into
  a media file.
- Added the setting to the Downloads section of the HushLSP catalogue UI.
- Changed extension bootstrap to wait for TikTok's `Application.attach`, then
  open HushLSP's package context. The runtime DEX asset must be read from the
  module APK, not TikTok's asset manager.
- The in-memory loader remains an extension mechanism only. No
  `assets/hush-runtime.dex` payload is packaged yet, so it logs a safe
  "payload absent" message until a compatible extension build is added.
- Quality/codec selection, watermark-free fallback for creator-disabled
  downloads, photo/audio/subtitle/story/profile/grid saving, batch queues and
  filename/path controls are not implemented by this change. Those require
  verified 48.0.4 method paths and additional runtime bridges. Do not mark them
  as implemented merely because the clean-address hook exists.


## Custom download folder routing (2026-12-05)

- Added separate video and photo folder controls to the HushLSP settings UI.
- Runtime hook intercepts MediaStore insert operations for video and image collections on Android 10+ and supplies the configured `RELATIVE_PATH`.
- Paths are normalized under `DCIM/`; absolute paths, traversal segments and malformed separators are rejected.
- This only affects TikTok save flows that create media through Android MediaStore. It does not redirect app-private files or legacy direct-file writers, and must be verified on TikTok 48.0.4 on-device.
- The control is therefore recorded as a PARTIAL runtime port, not a guaranteed universal save path.

## Download runtime expansion (2026-12-05)

- Added a quality selector to TikTok's existing Video.getDownloadAddr() path. Supported choices: Automatic, highest, 1080p, 720p, 540p, 480p, 360p and lowest. It reads the raw bitrate gear list and chooses a usable UrlModel; it deliberately leaves DASH videos on TikTok's native route because DASH audio is a separate track.
- Added a codec preference for Automatic (H.264 first), H.264 only, or HEVC first. ByteVC2 is not selected because it is not broadly playable outside TikTok.
- Added separate video and photo filename prefixes to the MediaStore save path. Prefixes are sanitized and capped at 32 characters.
- Added independent date-stamp options for video and photo filenames (`yyyyMMdd_`), applied before the original filename.
- Quality selection and clean-address preference now share one getDownloadAddr hook so one before-hook cannot short-circuit the other.
- These are source-level runtime implementations. The current CI build and on-device behavior still need verification; a hook resolving is not established merely by compiling.
