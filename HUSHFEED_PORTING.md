# HushFeed runtime port — engineering ledger

Target: global TikTok 48.0.4, package `com.zhiliaoapp.musically`, version code 2024800040.

## Source and licensing

HushLSP uses HushFeed (SysAdminDoc/HushFeed) as the feature specification and implementation reference. HushFeed is a Morphe patch bundle, not an LSPosed module. Its patch-time DEX/resource edits cannot be copied into an LSPosed module as if they were runtime hooks. Preserve the upstream GPL-3.0 license and NOTICE when adapting code.

Upstream source: https://github.com/SysAdminDoc/HushFeed
Upstream catalog: https://raw.githubusercontent.com/SysAdminDoc/HushFeed/main/patches-list.json
Upstream patch-development notes: https://github.com/SysAdminDoc/HushFeed/blob/main/concepts/patch-development.md

## Porting rules

1. Runtime behavior only. Exclude resource/manifest/DEX edits that only happen while patching, app identity changes, removed assets, signing changes, and bundled language/font/native assets.
2. A setting is not considered implemented until it has a real TikTok 48.0.4 runtime hook, a safe default, a preference binding, and a test or reproducible verification.
3. Do not expose a switch for an unimplemented hook. No placeholder toggles.
4. Resolve obfuscated methods from build-specific evidence. Never guess a method name or hook broad framework methods that can break unrelated app behavior.
5. Keep risky/account-changing actions opt-in and require explicit confirmation.
6. Voice comments are a special case: upstream enables the lazy AB gate `audio_comment_publish` through a patch-time bytecode rewrite. A runtime equivalent must identify the exact gate reader safely before enabling it. Until then, it must remain marked unported.

## Port status

The existing HushLSP hooks are its own LSPosed features; they are not proof that the HushFeed feature set has been ported. The existing catalog and settings screen are not a HushFeed implementation.

| HushFeed area | Runtime-port requirement | Status |
|---|---|---|
| Interface | TikTok view/resource behavior and configurable settings | Not ported as a HushFeed feature set |
| Privacy | Per-call telemetry/privacy hooks with regression tests | Partial, existing independent hooks only |
| Inbox | Message/activity UI and behavior hooks | Not ported |
| Downloads | TikTok save/share/download pipeline hooks | Not ported |
| Feed | Feed-card filtering and navigation hooks | Not ported |
| Interaction | Follow/like/repost/touch confirmation hooks | Not ported |
| Playback | Player controls, quality, looping and background behavior | Not ported |
| Performance | Runtime-only optimizations; exclude asset removal | Not ported |
| Comments | Comment filters/translation/voice-comment gate | Not ported; voice gate requires exact runtime resolution |
| Settings | HushFeed-style grouped settings and typed options | UI parity not complete |
| Search | Search behavior hooks | Not ported |

## Verification

A successful Gradle build proves compilation and packaging only. It does not prove that a hook resolves on TikTok 48.0.4 or that the feature works in-app. Release notes must distinguish build success from runtime verification.
