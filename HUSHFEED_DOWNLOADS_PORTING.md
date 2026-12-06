# HushFeed Downloads category — porting ledger

Target: TikTok `com.zhiliaoapp.musically` 48.0.4, HushLSP package `io.hushlsp`.

This ledger defines completion against the upstream HushFeed catalog, not against a count of settings added to HushLSP. A setting is not implemented until it has a working runtime path and a test. A compiling APK is not runtime verification.

## Upstream catalog entries in the Downloads category

The current upstream catalog contains five entries:

1. Advanced downloads
2. Allow Duet and Stitch
3. Allow screenshots and Circle to Search
4. Disable screen capture detection
5. Downloads (watermark-free native downloads, folders and naming)

## Advanced downloads — complete option inventory

| Upstream setting | Default | HushLSP status |
|---|---:|---|
| download_button | false | Not ported |
| hold_save_to_download | false | Not ported |
| hold_save_with | same | Not ported |
| download_button_position | empty | Not ported |
| download_video_quality | auto | Partial: rendition selection hook; device behavior unverified |
| download_video_codec | auto | Partial: H.264/HEVC preference; device behavior unverified |
| download_ask_quality | false | Not ported |
| download_original_photos | false | Partial: runtime photo-save interception and original URL download; format conversion, full retry semantics and device verification remain |
| keep_photos_as_sent | false | Not ported |
| download_photos_as_video | false | Partial: runtime fingerprint intercepts TikTok's Photo Mode "Download video" choice and, when original-photo saving is enabled, saves source photos; HushFeed's slideshow MP4 encoder/quality/duration controls are not ported |
| photo_video_seconds | 3 | Not ported |
| download_audio_track | false | Not ported |
| download_sound_format | original | Not ported |
| download_watermark_fallback | false | Not ported |
| download_cover | false | Not ported |
| save_cover_button | false | Not ported |
| save_sound_button | false | Not ported |
| save_episodes_button | false | Not ported |
| download_without_sound | false | Not ported |
| download_progress | false | Not ported |
| download_saves_at_once | 3 | Partial: configurable 1–5 worker concurrency for HushLSP original-photo saves only |
| download_unmetered_only | false | Partial: original-photo worker checks Android's active network metering; native TikTok/video and other download routes are not governed |
| download_details | false | Not ported |
| download_details_json | false | Not ported |
| download_tags | false | Not ported |
| download_burn_caption | false | Not ported |
| check_saved_videos | false | Not ported |
| mark_saved_videos | false | Not ported |
| external_downloader_package | empty | Not ported |
| ytdlnis_download_type | video | Not ported |
| ytdlnis_background | false | Not ported |
| save_profile_picture | false | Partial: DexKit now matches the paired upstream own/other profile-avatar long-press handlers on one listener class and reads its unique captured object field; URL saving exists, but device verification and native viewer integration remain |
| profile_picture_viewer | false | Not ported |
| save_story | false | Partial: long-press video download and photo-mode story routing; native hold timer and full upstream media pipeline not ported |
| save_story_from_share | false | Not ported |
| save_story_pick | false | Not ported |
| pick_grid_videos | false | Not ported |
| delete_picked_posts | false | Not ported; destructive action must remain off by default |
| save_whole_profile | false | Not ported |
| whole_profile_posts | 50 | Not ported |
| whole_profile_quality | same | Not ported |
| follow_list_export_button | false | Not ported |
| follow_list_export_count | 500 | Not ported |
| follow_list_export_format | csv | Not ported |
| download_video_path | DCIM/TikTok | Partial: MediaStore path override |
| download_photo_path | DCIM/TikTok | Partial: MediaStore path override |
| download_video_filename_template | {creator}_{date}_{video_id} | Partial: prefix/date only; template not implemented |
| download_photo_filename_template | {creator}_{date}_{video_id}_{index} | Partial: prefix/date only; template not implemented |
| share_after_save | false | Not ported |
| video_button_size | 48 | Not ported |
| video_buttons_over_rail | false | Not ported |

The separate upstream Downloads patch also includes sticker and comment-media saving, sticker format/box controls, saved-sticker automation, comment-media naming, concurrency, metered-network controls, and the native download share-sheet behavior. These are part of the overall Downloads category scope and must be audited separately from Advanced downloads.


## New runtime implementation — screen-capture detection callback suppression

- TikTok's calls to `Activity.registerScreenCaptureCallback` and `unregisterScreenCaptureCallback` are suppressed inside the TikTok process.
- This mirrors the upstream patch's Android Activity callback suppression without changing the installed TikTok APK.
- This is partial parity: upstream also neutralizes two internal display-added/display-removed handlers and checks every matching call site in the target APK. Those internal handlers are not yet identified or verified for TikTok 48.0.4.
- The hook is always on, matching the upstream patch's no-toggle behavior. Android versions without these Activity APIs simply have no matching methods to hook.

## New runtime implementation — Duet, Stitch and Add to Story

- Hooks the stable TikTok model getters `Aweme.getDuetSetting()`, `Aweme.getStitchSetting()`, `User.getDuetSetting()`, `User.getStitchSetting()`, and `InteractPermission.getAllowAddingToStory()`.
- Duet/Stitch changes only the creator's friends-only value to TikTok's "anyone" value. It does not rewrite commercial restrictions or unrelated privacy/eligibility checks.
- Add to Story is separately opt-in and changes the content-reuse permission getter to the "anyone" value; private/expired/otherwise ineligible content can still be refused by other checks.
- Both settings default off and are exposed in the Downloads settings page.
- This is a runtime getter-level equivalent, not the full upstream DEX patch. Exact getter availability and all call sites must be verified on TikTok 48.0.4; TikTok/server-side checks can still deny the action.

## New runtime implementation — original photo posts

A first runtime-equivalent photo-save path has been added:

- Discovers TikTok's static photo-save job by its stable ten-argument signature when its obfuscated class is loaded; no obfuscated class or method name is hardcoded.
- When enabled, accepts ordinary still-photo selections, reads the selected image indices from the post's photo-mode model, prefers `displayImageNoWatermark`, and falls back to `displayImage`.
- Downloads the selected image URLs off the main thread and publishes source-format images through MediaStore, using the configured photo folder, prefix and optional date stamp.
- Exposes a 1–5 worker concurrency limit for this photo worker and an unmetered-network-only guard; these controls do not yet govern TikTok's native video saves or other HushFeed download types.
- Live-photo/video jobs, unknown signatures, missing image URLs and unsupported model shapes are left to TikTok's native save path.
- The worker retries each source once, falls back across the discovered URL list, rejects empty responses and enforces a 100 MB streaming limit. The setting is off by default. Actual TikTok 48.0.4 runtime signature discovery, image URL shape, gallery output and network behavior still require device verification.

This is a focused first implementation, not a claim that the complete upstream OriginalPhotos engine (photo/video conversion, live-photo coordination, queue/progress, duplicate checks, covers, sound and native-save resumption) has been ported.

## Separate upstream Downloads patch — additional options

| Upstream setting | Default | HushLSP status |
|---|---:|---|
| download_sticker_format | mp4 | Not ported |
| dm_sticker_save_box | true | Not ported |
| save_new_saved_stickers | false | Not ported |
| download_sticker_path | DCIM/TikTok | Not ported |
| download_comment_media_filename_template | comment_{date}_{media_id} | Not ported |
| down_watermark | true | Partial: video clean-address preference only; photo and sticker paths are not ported |
| skip_post_download_share_sheet | false | Not ported |

The Downloads patch reuses several Advanced downloads settings (photo preservation, concurrency, metered-network policy, folders and filename templates). Those shared settings are listed above and must not be counted as complete merely because one native video path uses them.

## Additional behavior included in category acceptance

- Watermark-free downloads for both videos and photo posts, including creator-disabled native saves where the upstream patch supports it.
- TikTok Lite-compatible clean saves where applicable.
- Sticker downloads from DMs and saving newly received saved stickers.
- Comment media downloads and their naming rules.
- Native post-download share-sheet suppression when enabled.
- Full path and filename template support, not only prefixes and date stamps.
- Concurrent download limits and unmetered-network-only behavior.
- Separate photo/audio/video routing with safe native fallbacks.

## Runtime constraints and implementation requirements

HushFeed's Advanced downloads patch injects calls into TikTok's DEX at specific method fingerprints. Those insertions cover the native save entry point, the photo-save job, photo gallery-copy completion, story play-area binding and view creation, profile-avatar long-press listeners, and settings initialization. The upstream extension then supplies the download engine, media transport, queue/progress, filename formatting, audio extraction/transcoding, original-photo handling, covers, stories, profile pictures, and share-sheet actions.

An LSPosed module can hook methods at runtime, but it cannot automatically reproduce injected DEX instructions or add TikTok's own share-sheet entries and buttons merely by loading an extension DEX. Runtime equivalents must identify the corresponding 48.0.4 methods safely, preserve TikTok's native behavior when disabled, and be tested against the actual app. Do not use guessed obfuscated method names or add inert UI controls.

## Completion gate

Downloads is complete only when:
- Every applicable catalog feature above has a working implementation or a clearly documented, technically unavoidable incompatibility with the unchanged-APK constraint.
- No settings are presented as active unless the runtime behavior exists.
- The project builds successfully.
- Hooks are verified on TikTok 48.0.4 on-device, including native fallback paths and Android media permissions.
- Photo, video, audio, story, avatar, cover, episode, batch, progress/cancel, share-sheet and filename/path flows are exercised where implemented.
- Destructive profile-grid deletion remains explicitly opt-in and separately tested.

Current CI success only establishes that the present source compiles and packages. It does not satisfy the device-test gate.

## Uploaded AdvancedDownloadsPatchKt smali — runtime port mapping

The supplied decompiled patcher files were inspected and mapped to the unchanged-APK runtime architecture:

- isPhotoSaveJob / interceptPhotoSaveJob: existing ten-argument job discovery and interception; photo selection and live-photo fallback have been tightened.
- isPhotoVideoConversion / interceptPhotoVideoConversion: now has a DexKit fingerprint using the three upstream marker strings and the exact static (Aweme, String, Function1) -> void signature. When original-photo saving is enabled, still-photo posts route to the photo worker; live-photo posts remain native.
- OwnProfileAvatarLongPressFingerprint / OtherProfileAvatarLongPressFingerprint: discovery now requires the paired own/other handlers on the same listener class and exactly one captured object field, matching the supplied avatarCaptureField contract. The hook reads that captured field before resolving the User.
- StoryPlayAreaViewFingerprint / StoryPlayAreaBindFingerprint: existing runtime story component discovery covers view creation and both (int, Aweme) binding methods, but it does not yet port the native timer bridge or picker-release coordination.
- PhotoGalleryCopyFingerprint / recordPhotoGalleryCopy: not yet ported; already-saved photo bookkeeping is not claimed.
- StoryLongPressBridge, StoryShareSaveHooks, owned share actions, GridPickHook, and FollowListExportHooks: still require separate runtime equivalents. Their upstream DEX insertion code cannot be loaded directly as LSPosed hooks.

The uploaded patcher smali is not a standalone runtime implementation: it depends on Morphe patcher fingerprints, mutable DEX instructions, and HushFeed extension classes. HushLSP therefore ports each behavior through runtime discovery and hooks rather than packaging the patcher classes into the LSPosed APK.

## Additional uploaded Downloads patcher smali — 6 December 2026

The second upload batch adds nine decompiled files. These are source evidence for further runtime ports, not executable LSPosed hooks by themselves.

| Supplied fingerprint / patcher | What the upstream source establishes | HushLSP status |
|---|---|---|
| `CleanDownloadAddressFingerprint.smali` | `Video.getDownloadNoWatermarkAddr(): UrlModel`; the Advanced downloads patch routes both normal and clean download-address getters through `QualitySelector.download`. | Existing clean-address handling is only partial. The exact paired getter interception and quality-selector contract must be verified against TikTok 48.0.4. |
| `CommentImageWatermarkFingerprint.smali` + `$0` | A void method taking a Bitmap, containing `[tiktok_logo]`, and drawing a Bitmap through `Canvas.drawBitmap`; this is the comment-image watermark drawing path. | Runtime DexKit fingerprint and LSPosed hook added. It requires a unique match and only skips this method when the no-watermark preference is enabled; exact TikTok 48.0.4 discovery and visual behavior remain unverified on-device. |
| `CommentPhotoSaveFingerprint.smali` | The comment-photo save path is identified by `bpea-comment_photo_save_request_storage`; upstream uses it to preserve the tapped comment media/live-photo context. | Not ported. Must inspect the tapped comment/photo model and preserve TikTok's native fallback for unsupported media. |
| `CollectionGridHolderBindFingerprint.smali` + `$0` | Favorites collection cells use a distinct `AbsAwemeViewHolder`; the bind takes no Aweme argument and reads the post from its own first `iget-object` field. The holder is associated with `CollectionContentAssem`. | Not ported. The existing collection-grid hook needs a runtime equivalent that reads the exact bound Aweme field and passes it to the picker without replacing TikTok listeners. |
| `DownloadsPatchKt.smali` + `$0` + `$1` | The separate Downloads patch includes destination-name capture/formatting, camera-path validation, clean-watermark checks, post-download Share-to suppression, photo/live-photo comment saving, sticker-source registration, video/photo MediaStore URI routing, and other bytecode edits. | Not ported as a whole. Its mutable-DEX helper lambdas cannot be reused as runtime hooks; each behavior needs a corresponding method/field fingerprint and native fallback. |

The new files also confirm two important boundaries: (1) the clean download address is a distinct TikTok model getter and must not be conflated with the generic video URL path; (2) comment-photo saving and comment-image watermark drawing are separate operations, so disabling the watermark must not accidentally suppress saving or ordinary image rendering.

The CI run that already packages the preceding source is [Build #194](https://github.com/amiynclt/Tiktokmods/actions/runs/47594180208). It predates this second upload batch and does not include any implementation from these nine files.
