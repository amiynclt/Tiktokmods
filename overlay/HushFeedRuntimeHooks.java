package io.hushlsp;

import android.app.Activity;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.pm.ShortcutManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.location.LocationManager;
import android.view.Window;
import android.view.View;
import android.view.WindowManager;
import android.os.Build;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * HushFeed Interface and Privacy runtime ports, restricted to TikTok's process.
 * Each hook fails open: if preferences or framework APIs fail, TikTok retains native behavior.
 */
public final class HushFeedRuntimeHooks implements IXposedHookLoadPackage {
    private static final String TARGET = "com.zhiliaoapp.musically";
    private static final String PREF_FILE = "io.hushlsp_preferences";
    private static final String KEY_NO_TRANSITIONS = "hush_interface_no_transitions";
    private static final String KEY_HIDE_SHORTCUTS = "hush_interface_hide_shortcuts";
    private static final String KEY_BLOCK_CONTACTS = "hush_privacy_block_contacts";
    private static final String KEY_BLOCK_APPS = "hush_privacy_block_installed_apps";
    private static final String KEY_BLOCK_LOCATION = "hush_privacy_block_location";
    private static final String KEY_BLOCK_CLIPBOARD = "hush_privacy_block_clipboard";
    private static final String KEY_BLOCK_AD_ID = "hush_privacy_block_ad_id";
    private static final String KEY_GHOST_STORY = "hush_privacy_ghost_story_views";
    private static final String KEY_GHOST_PROFILE = "hush_privacy_ghost_profile_views";
    private static final String KEY_GHOST_TYPING = "hush_privacy_ghost_typing";
    private static final String KEY_ALLOW_SCREEN_CAPTURE = "hush_download_allow_screen_capture";
    private static final String KEY_DOWNLOAD_NO_WATERMARK = "hush_download_no_watermark";
    private static final String KEY_VIDEO_QUALITY = "hush_download_video_quality";
    private static final String KEY_VIDEO_CODEC = "hush_download_video_codec";
    private static final String KEY_VIDEO_PREFIX = "hush_download_video_prefix";
    private static final String KEY_PHOTO_PREFIX = "hush_download_photo_prefix";
    private static final String KEY_VIDEO_DATE = "hush_download_video_date";
    private static final String KEY_PHOTO_DATE = "hush_download_photo_date";
    private static final String KEY_VIDEO_PATH = "hush_download_video_path";
    private static final String KEY_PHOTO_PATH = "hush_download_photo_path";
    private static final int FLAG_SECURE = 0x00002000;
    private static volatile boolean shortcutCleanupDone;
    private static volatile ClassLoader targetLoader;
    private static final Set<String> PHOTO_JOB_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> PHOTO_VIDEO_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> COMMENT_WATERMARK_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> PRIVACY_REPORTER_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> STORY_COMPONENT_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> AVATAR_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> READ_RECEIPT_HOOKS = Collections.synchronizedSet(new HashSet<String>());
    private static final ThreadLocal<Boolean> PHOTO_SCAN_ACTIVE = new ThreadLocal<Boolean>();

    private static boolean enabled(String key) {
        try {
            XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREF_FILE);
            p.reload();
            return p.getBoolean(key, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET.equals(lpparam.packageName)) return;
        HushHookStatus.report("module", "LOADED", "HushLSP entry point received TikTok load-package event");
        HushFeedSettingsEntry.install(lpparam.classLoader);
        hookTransitions();
        hookShortcutPublishing();
        hookShortcutCleanup();
        hookContactQueries();
        hookInstalledAppQueries();
        hookLocationAccess();
        hookClipboardAccess();
        targetLoader = lpparam.classLoader;
        hookPrivacyReporterDiscovery(lpparam);
        hookStoryDownloadDiscovery(lpparam);
        hookAdvertisingId();
        hookAllowScreenCapture();
        hookDisableScreenCaptureDetection();
        hookTurnOffHaptics();
        hookReadReceiptDiscovery(lpparam);
        hookDuetAndStitch();
        hookPhotoSaveJobDiscovery(lpparam);
        hookApplicationAttach(lpparam);
        hookNoWatermarkDownload(lpparam);
        hookFeedAdFilter(lpparam);
        hookMediaStoreDestination();
        HushHookStatus.report("core", "REGISTERED", "Core interface, privacy, download and discovery hooks registered where supported");
        XposedBridge.log("HushLSP: HushFeed Interface and Privacy runtime hooks loaded");
    }


    /**
     * Runtime equivalent for Android's Activity screen-capture callback API.
     * HushFeed disables TikTok's registration calls at patch time; here we suppress those
     * registrations in TikTok's process without touching Android's consent or recording APIs.
     */
    /** Runtime counterpart of HushFeed's "Turn off haptics" patch.
     * Suppresses TikTok's direct View and unpatterned Vibrator calls only; notification
     * patterns and keyboard/system haptics are deliberately untouched.
     */
    private static void hookTurnOffHaptics() {
        final String key = "hush_interaction_turn_off_haptics";
        try {
            XposedBridge.hookAllMethods(View.class, "performHapticFeedback", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(key)) return;
                    HushHookStatus.report("turn_off_haptics", "INVOKED", "TikTok called View.performHapticFeedback");
                    param.setResult(Boolean.FALSE);
                }
            });
            XposedBridge.hookAllMethods(android.os.Vibrator.class, "vibrate", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(key) || param.args == null || param.args.length == 0) return;
                    // Preserve patterned vibration used by alerts: vibrate(long[], repeat).
                    if (param.args[0] instanceof long[]) return;
                    HushHookStatus.report("turn_off_haptics", "INVOKED", "TikTok called an unpatterned Vibrator.vibrate overload");
                    param.setResult(null);
                }
            });
            HushHookStatus.report("turn_off_haptics", "REGISTERED",
                    "View haptic feedback and unpatterned Vibrator calls are intercepted in TikTok");
        } catch (Throwable error) {
            HushHookStatus.report("turn_off_haptics", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP Turn off haptics hook failed: " + error);
        }
    }

    private static void hookDisableScreenCaptureDetection() {
        try {
            XposedBridge.hookAllMethods(Activity.class, "registerScreenCaptureCallback", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    HushHookStatus.report("screen_capture", "INVOKED", "Activity screen-capture callback registration API was called");
                    if (enabled(KEY_ALLOW_SCREEN_CAPTURE)) param.setResult(null);
                }
            });
            XposedBridge.hookAllMethods(Activity.class, "unregisterScreenCaptureCallback", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_ALLOW_SCREEN_CAPTURE)) param.setResult(null);
                }
            });
            HushHookStatus.report("screen_capture", "REGISTERED", "Activity capture callback hooks installed");
            XposedBridge.log("HushLSP Downloads: Activity screen-capture detection callbacks suppressed");
        } catch (Throwable t) {
            XposedBridge.log("HushLSP Downloads: Activity capture callback suppression unavailable: " + t);
        }
    }

    /**
     * Runtime equivalent of HushFeed's stable Duet/Stitch permission getters.
     * It only relaxes the creator's friends-only choice; commercial, private, age and
     * other independent restrictions are not changed.
     */
    private static void hookDuetAndStitch() {
        hookCreatorSetting("com.ss.android.ugc.aweme.feed.model.Aweme", "getDuetSetting",
                "hush_download_allow_duet_stitch", false);
        hookCreatorSetting("com.ss.android.ugc.aweme.feed.model.Aweme", "getStitchSetting",
                "hush_download_allow_duet_stitch", false);
        hookCreatorSetting("com.ss.android.ugc.aweme.profile.model.User", "getDuetSetting",
                "hush_download_allow_duet_stitch", true);
        hookCreatorSetting("com.ss.android.ugc.aweme.profile.model.User", "getStitchSetting",
                "hush_download_allow_duet_stitch", true);
        hookCreatorSetting("com.ss.android.ugc.aweme.feed.model.InteractPermission", "getAllowAddingToStory",
                "hush_download_allow_add_to_story", true);
    }

    private static void hookCreatorSetting(String className, String methodName,
                                           String preference, boolean forceAnyone) {
        try {
            XposedHelpers.findAndHookMethod(className, targetLoader, methodName, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!enabled(preference)) return;
                    Object result = param.getResult();
                    if (!(result instanceof Number)) return;
                    int original = ((Number) result).intValue();
                    // TikTok's own enum: 0 anyone, 1 friends-only, other values restricted.
                    if (forceAnyone || original == 1) param.setResult(Integer.valueOf(0));
                }
            });
            HushHookStatus.report("duet_stitch", "MATCHED", className + "->" + methodName);
            XposedBridge.log("HushLSP Downloads: hooked " + className + "->" + methodName);
        } catch (Throwable t) {
            XposedBridge.log("HushLSP Downloads: " + className + "->" + methodName + " unavailable: " + t);
        }
    }

    /**
     * Shared hook registration used by both DexKit fingerprint discovery and the
     * class-loader fallback. The descriptor set prevents double-hooking the same method.
     */
    static void hookPhotoSaveMethod(final Method method) {
        final String key = method.toGenericString();
        if (!PHOTO_JOB_HOOKS.add(key)) return;
        try {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    HushHookStatus.report("photo_save", "INVOKED", "TikTok photo-save method was called");
                    boolean live = Boolean.TRUE.equals(call.args[7]);
                    if (HushPhotoDownload.startPhotoJob(call.args[4], call.args[5], live)) {
                        call.setResult(null);
                    }
                }
            });
            HushHookStatus.report("photo_save", "MATCHED", method.getDeclaringClass().getName() + " photo-save method hooked");
            XposedBridge.log("HushLSP Downloads: hooked TikTok photo-save job " + key);
        } catch (Throwable hookError) {
            PHOTO_JOB_HOOKS.remove(key);
            XposedBridge.log("HushLSP Downloads: photo-save hook failed: " + hookError);
        }
    }

    /** Hook the exact HushFeed avatar long-press method resolved by DexKit fingerprints. */
    static void hookProfileAvatarMethod(final Method method, final java.lang.reflect.Field captureField) {
        final String key = method.toGenericString();
        if (!AVATAR_HOOKS.add(key)) return;
        try {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!enabled("hush_download_save_profile_picture")) return;
                    Object listener = java.lang.reflect.Modifier.isStatic(method.getModifiers())
                            ? (call.args.length > 0 ? call.args[0] : null) : call.thisObject;
                    Object candidate = call.args.length == 0 ? null : call.args[call.args.length - 1];
                    if (!(candidate instanceof View) || listener == null) return;
                    Object captured = null;
                    try {
                        captureField.setAccessible(true);
                        captured = captureField.get(listener);
                    } catch (Throwable captureError) {
                        XposedBridge.log("HushLSP avatar captured-object read failed: " + captureError);
                    }
                    if (captured == null) {
                        HushHookStatus.report("profile_avatar", "NO_MATCH",
                                "The upstream avatar listener's captured object could not be read");
                        return;
                    }
                    HushHookStatus.report("profile_avatar", "INVOKED", "HushFeed avatar long-press handler invoked");
                    if (HushProfilePictureDownload.onLongPress(captured, (View) candidate)) call.setResult(null);
                }
            });
            HushHookStatus.report("profile_avatar", "MATCHED", method.getDeclaringClass().getName() + " avatar long-press method hooked");
            XposedBridge.log("HushLSP: hooked HushFeed avatar gesture " + key);
        } catch (Throwable error) {
            AVATAR_HOOKS.remove(key);
            HushHookStatus.report("profile_avatar", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP: avatar hook failed: " + error);
        }
    }

    /** Runtime counterpart of AdvancedDownloadsPatchKt.interceptPhotoVideoConversion. */
    static void hookPhotoVideoConversionMethod(final Method method) {
        final String key = method.toGenericString();
        if (!PHOTO_VIDEO_HOOKS.add(key)) return;
        try {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (call.args == null || call.args.length != 3) return;
                    HushHookStatus.report("photo_video_conversion", "INVOKED",
                            "TikTok Photo Mode video-choice method was called");
                    if (HushPhotoDownload.startImageAsVideo(call.args[0])) {
                        call.setResult(null);
                    }
                }
            });
            HushHookStatus.report("photo_video_conversion", "MATCHED",
                    method.getDeclaringClass().getName() + " Photo Mode video-choice method hooked");
            XposedBridge.log("HushLSP Downloads: Photo Mode video-choice hook installed " + key);
        } catch (Throwable error) {
            PHOTO_VIDEO_HOOKS.remove(key);
            HushHookStatus.report("photo_video_conversion", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP Downloads: Photo Mode video-choice hook failed: " + error);
        }
    }

    /** Suppresses only the uniquely fingerprinted comment-image logo drawing method. */
    static void hookCommentImageWatermarkMethod(final Method method) {
        final String key = method.toGenericString();
        if (!COMMENT_WATERMARK_HOOKS.add(key)) return;
        try {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!enabled(KEY_DOWNLOAD_NO_WATERMARK)) return;
                    HushHookStatus.report("comment_image_watermark", "INVOKED",
                            "TikTok comment-image [tiktok_logo] drawing method invoked");
                    call.setResult(null);
                }
            });
            HushHookStatus.report("comment_image_watermark", "MATCHED",
                    method.getDeclaringClass().getName() + " comment-image watermark method hooked");
            XposedBridge.log("HushLSP Downloads: comment-image watermark hook installed " + key);
        } catch (Throwable error) {
            COMMENT_WATERMARK_HOOKS.remove(key);
            HushHookStatus.report("comment_image_watermark", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP Downloads: comment-image watermark hook failed: " + error);
        }
    }

    /**
     * Discover TikTok's photo-save job as its obfuscated class is loaded. The signature is the
     * stable upstream fingerprint: static void (owner, String, String, Object, Aweme, Set,
     * Object, boolean, Function1, int). We do not guess an obfuscated class or method name.
     */
    private static void hookPhotoSaveJobDiscovery(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedBridge.hookAllMethods(ClassLoader.class, "loadClass", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object result = param.getResult();
                    if (!(result instanceof Class)) return;
                    Class<?> type = (Class<?>) result;
                    if (type.getClassLoader() != lpparam.classLoader) return;
                    String name = type.getName();
                    if (!(name.startsWith("X.") || name.startsWith("com.ss.")
                            || name.startsWith("com.bytedance."))) return;
                    if (Boolean.TRUE.equals(PHOTO_SCAN_ACTIVE.get())) return;
                    PHOTO_SCAN_ACTIVE.set(Boolean.TRUE);
                    try {
                        for (Method method : type.getDeclaredMethods()) {
                            Class<?>[] p = method.getParameterTypes();
                            if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                                    || method.getReturnType() != void.class || p.length != 10
                                    || p[0] != type || p[1] != String.class || p[2] != String.class
                                    || !"com.ss.android.ugc.aweme.feed.model.Aweme".equals(p[4].getName())
                                    || !Set.class.isAssignableFrom(p[5]) || p[7] != boolean.class
                                    || !"kotlin.jvm.functions.Function1".equals(p[8].getName())
                                    || p[9] != int.class || p[3].isPrimitive() || p[6].isPrimitive()) continue;
                            hookPhotoSaveMethod(method);
                        }
                    } catch (Throwable inspectError) {
                        XposedBridge.log("HushLSP Downloads: could not inspect loaded class " + name + ": " + inspectError);
                    } finally {
                        PHOTO_SCAN_ACTIVE.remove();
                    }
                }
            });
            HushHookStatus.report("photo_discovery", "ARMED", "Watching TikTok class loading for the exact photo-save signature");
            XposedBridge.log("HushLSP Downloads: photo-save job discovery armed");
        } catch (Throwable t) {
            XposedBridge.log("HushLSP Downloads: photo-save discovery unavailable: " + t);
        }
    }


    /**
     * First runtime Feed port: remove clearly marked sponsored Aweme entries at the
     * FeedItemList.getItems boundary, matching HushFeed's late-list safety-net route.
     * This deliberately starts with TikTok's explicit isAd/isSoftAd flags; commerce
     * disclosure, pseudo-ad, preload and non-video card routes are separate follow-ups.
     */
    private static void hookFeedAdFilter(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.ss.android.ugc.aweme.feed.model.FeedItemList",
                    lpparam.classLoader, "getItems", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    final boolean hideAds = enabled("hush_feed_hide_ads");
                    final boolean hideLive = enabled("hush_feed_hide_live");
                    final boolean hideStories = enabled("hush_feed_hide_stories");
                    final boolean hidePhotos = enabled("hush_feed_hide_photos");
                    final boolean hideShop = enabled("hush_feed_hide_shop");
                    final boolean blockKeywords = enabled("hush_feed_block_keywords");
                    final boolean blockSounds = enabled("hush_feed_block_sounds");
                    if (!(hideAds || hideLive || hideStories || hidePhotos || hideShop || blockKeywords || blockSounds)) return;
                    Object value = param.getResult();
                    if (!(value instanceof List)) return;
                    List<?> source = (List<?>) value;
                    if (source.isEmpty()) return;
                    String keywordRules = "";
                    String soundIds = "", soundNames = "";
                    if (blockKeywords) {
                        try {
                            XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREF_FILE);
                            p.reload();
                            keywordRules = p.getString("hush_feed_blocked_caption_words", "");
                        } catch (Throwable ignored) {}
                    }
                    if (blockSounds) {
                        try { XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREF_FILE); p.reload(); soundIds = p.getString("hush_feed_blocked_sound_ids", ""); soundNames = p.getString("hush_feed_blocked_sound_names", ""); } catch (Throwable ignored) {}
                    }
                    java.util.ArrayList<Object> kept = new java.util.ArrayList<Object>(source.size());
                    int removedAds = 0, removedLive = 0, removedStories = 0, removedPhotos = 0, removedShop = 0, removedKeywords = 0, removedSounds = 0;
                    for (Object item : source) {
                        if (item == null) { kept.add(null); continue; }
                        boolean filtered = false;
                        if (hideAds && isFeedAdCandidate(item)) { removedAds++; filtered = true; }
                        else if (hideLive && isFeedLive(item)) { removedLive++; filtered = true; }
                        else if (hideStories && feedBoolean(item, "getIsTikTokStory")) { removedStories++; filtered = true; }
                        else if (hidePhotos && isFeedPhotoPost(item)) { removedPhotos++; filtered = true; }
                        else if (hideShop && isFeedShopItem(item)) { removedShop++; filtered = true; }
                        else if (blockKeywords && matchesBlockedCaption(item, keywordRules)) { removedKeywords++; filtered = true; }
                        else if (blockSounds && matchesBlockedSound(item, soundIds, soundNames)) { removedSounds++; filtered = true; }
                        if (!filtered) kept.add(item);
                    }
                    int removed = removedAds + removedLive + removedStories + removedPhotos + removedShop + removedKeywords + removedSounds;
                    if (removed > 0) {
                        param.setResult(kept);
                        if (removedAds > 0) HushHookStatus.report("feed_hide_ads", "INVOKED", "Removed " + removedAds + " ad/promotion item(s)");
                        if (removedLive > 0) HushHookStatus.report("feed_hide_live", "INVOKED", "Removed " + removedLive + " LIVE item(s)");
                        if (removedStories > 0) HushHookStatus.report("feed_hide_stories", "INVOKED", "Removed " + removedStories + " story item(s)");
                        if (removedPhotos > 0) HushHookStatus.report("feed_hide_photos", "INVOKED", "Removed " + removedPhotos + " photo post(s)");
                        if (removedShop > 0) HushHookStatus.report("feed_hide_shop", "INVOKED", "Removed " + removedShop + " Shop item(s)");
                        if (removedKeywords > 0) HushHookStatus.report("feed_block_keywords", "INVOKED", "Removed " + removedKeywords + " caption keyword match(es)");
                        if (removedSounds > 0) HushHookStatus.report("feed_block_sounds", "INVOKED", "Removed " + removedSounds + " blocked-sound item(s)");
                    }
                }
            });
            HushHookStatus.report("feed_hide_ads", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            HushHookStatus.report("feed_hide_live", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            HushHookStatus.report("feed_hide_stories", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            HushHookStatus.report("feed_hide_photos", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            HushHookStatus.report("feed_hide_shop", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            HushHookStatus.report("feed_block_keywords", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            HushHookStatus.report("feed_block_sounds", "MATCHED", "FeedItemList.getItems() filter boundary hooked");
            XposedBridge.log("HushLSP Feed: explicit ad filter hook installed");
        } catch (Throwable error) {
            HushHookStatus.report("feed_hide_ads", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP Feed: ad filter hook unavailable: " + error);
        }
    }

    /**
     * Runtime-safe subset of HushFeed AdsFilter. Only positive, explicit ad signals remove an
     * item; missing/obfuscated accessors fail open so ordinary videos are never guessed to be ads.
     */
    private static boolean isFeedAdCandidate(Object item) {
        if (item == null) return false;
        if (feedBoolean(item, "isAd") || feedBoolean(item, "isSoftAd")
                || feedBoolean(item, "isWithPromotionalMusic")) return true;
        if (feedObject(item, "getAwemeRawAd", "awemeRawAd") != null) return true;

        Object commerce = feedObject(item, "getCommerceVideoAuthInfo", "commerceVideoAuthInfo");
        if (commerce != null && feedBoolean(commerce, "isPseudoAd")
                && feedObject(commerce, "getPseudoAdData", "pseudoAdData") != null) return true;

        Object insert = feedObject(item, "getCardInsertInfo", "cardInsertInfo");
        Object cardType = insert == null ? null : feedObject(insert, "getCardType", "cardType");
        if (cardType instanceof Number) {
            int type = ((Number) cardType).intValue();
            // Lemon8's full-screen install promotion and TikTok's Lynx insert card.
            if (type == 9) return true;
            if (type == 40 || type == 105 || type == 114) {
                Object impl = feedObject(insert, "getCardImplType", "cardImplType");
                Object awemeType = feedObject(item, "getAwemeType", "awemeType");
                if (impl instanceof Number && ((Number) impl).intValue() == 2
                        && awemeType instanceof Number && ((Number) awemeType).intValue() == 105) return true;
            }
        }
        return false;
    }

    private static boolean matchesBlockedSound(Object item, String ids, String names) {
        Object music = feedObject(item, "getMusic", "music");
        if (music == null) return false;
        Object id = feedObject(music, "getId", "id");
        Object title = feedObject(music, "getTitle", "title");
        String idText = id == null ? "" : String.valueOf(id).trim();
        String titleText = title == null ? "" : String.valueOf(title).toLowerCase(java.util.Locale.ROOT);
        if (!idText.isEmpty() && containsRule(ids, idText, false)) return true;
        return !titleText.isEmpty() && containsRule(names, titleText, true);
    }

    private static boolean containsRule(String stored, String value, boolean substring) {
        if (stored == null || stored.trim().isEmpty()) return false;
        for (String entry : stored.split("[,\\n]")) {
            String rule = entry.trim().toLowerCase(java.util.Locale.ROOT);
            if (rule.isEmpty()) continue;
            if (substring ? value.contains(rule) : value.equals(rule)) return true;
        }
        return false;
    }

    private static boolean matchesBlockedCaption(Object item, String rules) {
        Object caption = feedObject(item, "getDesc", "desc");
        if (!(caption instanceof String)) return false;
        String text = ((String) caption).toLowerCase(java.util.Locale.ROOT);
        if (rules == null || rules.trim().isEmpty()) return false;
        for (String entry : rules.split("[,\\n]")) {
            String phrase = entry.trim().toLowerCase(java.util.Locale.ROOT);
            if (!phrase.isEmpty() && text.contains(phrase)) return true;
        }
        return false;
    }

    private static boolean isFeedLive(Object item) {
        Object liveId = feedObject(item, "getLiveId", "liveId");
        if (liveId instanceof Number && ((Number) liveId).longValue() > 0) return true;
        if (feedBoolean(item, "isLiveReplay")) return true;
        Object liveType = feedObject(item, "getLiveType", "liveType");
        if (liveType instanceof String && !((String) liveType).isEmpty()) return true;
        Object awemeType = feedObject(item, "getAwemeType", "awemeType");
        return awemeType instanceof Number && ((Number) awemeType).intValue() == 101;
    }

    private static boolean isFeedPhotoPost(Object item) {
        Object images = feedObject(item, "getImageInfos", "imageInfos");
        if (images instanceof List && !((List<?>) images).isEmpty()) return true;
        return feedObject(item, "getPhotoModeImageInfo", "photoModeImageInfo") != null
                || feedObject(item, "getPhotoModeTextInfo", "photoModeTextInfo") != null;
    }

    private static boolean isFeedShopItem(Object item) {
        Object shareUrl = feedObject(item, "getShareUrl", "shareUrl");
        if (shareUrl instanceof String && ((String) shareUrl).contains("placeholder_product_id")) return true;
        if (feedBoolean(item, "isLiveHasProduct")) return true;
        return false;
    }

    private static boolean feedBoolean(Object target, String method) {
        try { return Boolean.TRUE.equals(XposedHelpers.callMethod(target, method)); }
        catch (Throwable ignored) { return false; }
    }

    private static Object feedObject(Object target, String getter, String field) {
        if (target == null) return null;
        try { return XposedHelpers.callMethod(target, getter); }
        catch (Throwable ignored) {}
        try { return XposedHelpers.getObjectField(target, field); }
        catch (Throwable ignored) { return null; }
    }

    /** Discover stable, named HushFeed privacy reporter APIs as TikTok loads them. */
    private static void hookPrivacyReporterDiscovery(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedBridge.hookAllMethods(ClassLoader.class, "loadClass", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object result = param.getResult();
                    if (!(result instanceof Class)) return;
                    Class<?> type = (Class<?>) result;
                    if (type.getClassLoader() != lpparam.classLoader) return;
                    String name = type.getName();
                    String key = null;
                    if (name.endsWith(".StoryApi")) key = KEY_GHOST_STORY;
                    else if (name.endsWith(".ProfileViewerApiService")) key = KEY_GHOST_PROFILE;
                    else if (name.endsWith(".TypingStatusSenderTimer")) key = KEY_GHOST_TYPING;
                    if (key == null) return;
                    for (Method method : type.getDeclaredMethods()) {
                        boolean match = (KEY_GHOST_STORY.equals(key)
                                && ("reportStoryViewed".equals(method.getName())
                                || "reportUserInteraction".equals(method.getName())
                                || "reportStoryReveal".equals(method.getName())))
                                || (KEY_GHOST_PROFILE.equals(key) && "reportView".equals(method.getName()))
                                || (KEY_GHOST_TYPING.equals(key) && method.getReturnType() == void.class
                                && method.getParameterTypes().length == 1
                                && method.getParameterTypes()[0] == String.class);
                        if (!match || method.getReturnType() != void.class) continue;
                        final String preference = key;
                        final String hookKey = method.toGenericString();
                        if (!PRIVACY_REPORTER_HOOKS.add(hookKey)) continue;
                        try {
                            XposedBridge.hookMethod(method, new XC_MethodHook() {
                                @Override protected void beforeHookedMethod(MethodHookParam call) {
                                    HushHookStatus.report(KEY_GHOST_STORY.equals(preference) ? "ghost_story" : KEY_GHOST_PROFILE.equals(preference) ? "ghost_profile" : "ghost_typing", "INVOKED", "TikTok privacy reporter method was called");
                                    if (enabled(preference)) call.setResult(null);
                                }
                            });
                            String statusId = KEY_GHOST_STORY.equals(preference) ? "ghost_story" : KEY_GHOST_PROFILE.equals(preference) ? "ghost_profile" : "ghost_typing";
                            HushHookStatus.report(statusId, "MATCHED", method.toGenericString());
                            XposedBridge.log("HushLSP Privacy: hooked " + method.toGenericString());
                        } catch (Throwable error) {
                            PRIVACY_REPORTER_HOOKS.remove(hookKey);
                            XposedBridge.log("HushLSP Privacy: reporter hook failed: " + error);
                        }
                    }
                }
            });
            HushHookStatus.report("privacy_discovery", "ARMED", "Watching TikTok class loading for named privacy reporter APIs");
        } catch (Throwable error) {
            HushHookStatus.report("privacy_discovery", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP Privacy: reporter discovery unavailable: " + error);
        }
    }

    /** Runtime discovery port of HushFeed's "Hide read receipts" request-body guards. */
    private static void hookReadReceiptDiscovery(final XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedBridge.hookAllMethods(ClassLoader.class, "loadClass", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object result = param.getResult();
                    if (!(result instanceof Class)) return;
                    Class<?> type = (Class<?>) result;
                    if (type.getClassLoader() != lpparam.classLoader) return;
                    for (Method method : type.getDeclaredMethods()) {
                        Class<?>[] p = method.getParameterTypes();
                        boolean longSender = method.getReturnType() == long.class && p.length == 4
                                && p[0] == int.class
                                && "com.bytedance.im.core.proto.RequestBody".equals(p[1].getName())
                                && p[3].isArray() && p[3].getComponentType() == Object.class;
                        boolean voidSender = method.getReturnType() == void.class && p.length == 5
                                && p[0] == int.class
                                && "com.bytedance.im.core.proto.RequestBody".equals(p[1].getName())
                                && java.util.Map.class.isAssignableFrom(p[3])
                                && p[4].isArray() && p[4].getComponentType() == Object.class;
                        if (!longSender && !voidSender) continue;
                        final String descriptor = method.toGenericString();
                        if (!READ_RECEIPT_HOOKS.add(descriptor)) continue;
                        try {
                            method.setAccessible(true);
                            XposedBridge.hookMethod(method, new XC_MethodHook() {
                                @Override protected void beforeHookedMethod(MethodHookParam call) {
                                    if (!enabled("hush_privacy_hide_read_receipts") || call.args == null
                                            || call.args.length < 2) return;
                                    Object body = call.args[1];
                                    if (body == null) return;
                                    try {
                                        java.lang.reflect.Field single = body.getClass().getField("mark_conversation_read_body");
                                        java.lang.reflect.Field batch = body.getClass().getField("batch_mark_read_body");
                                        if (single.get(body) == null && batch.get(body) == null) return;
                                        HushHookStatus.report("hide_read_receipts", "INVOKED",
                                                "A TikTok IM request containing a conversation-read marker was held back");
                                        if (longSender) call.setResult(Long.valueOf(0L));
                                        else call.setResult(null);
                                    } catch (Throwable shapeChanged) {
                                        // Unknown request bodies must continue through TikTok unchanged.
                                    }
                                }
                            });
                            HushHookStatus.report("hide_read_receipts", "MATCHED", descriptor);
                        } catch (Throwable error) {
                            READ_RECEIPT_HOOKS.remove(descriptor);
                            XposedBridge.log("HushLSP read receipt hook failed: " + error);
                        }
                    }
                }
            });
            HushHookStatus.report("hide_read_receipts_discovery", "ARMED",
                    "Watching TikTok classes for the two upstream IM request-sender fingerprints");
        } catch (Throwable error) {
            HushHookStatus.report("hide_read_receipts_discovery", "FAILED", String.valueOf(error));
        }
    }

    /** Runtime story saver for the named story play-area component. */
    private static void hookStoryDownloadDiscovery(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedBridge.hookAllMethods(ClassLoader.class, "loadClass", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object result = param.getResult();
                    if (!(result instanceof Class)) return;
                    Class<?> type = (Class<?>) result;
                    if (type.getClassLoader() != lpparam.classLoader
                            || !type.getName().endsWith(".StoryImmersivePlayAreaComponent")
                            || !STORY_COMPONENT_HOOKS.add(type.getName())) return;
                    try {
                        for (Method method : type.getDeclaredMethods()) {
                            Class<?>[] p = method.getParameterTypes();
                            if (method.getReturnType() != void.class) continue;
                            if ("onViewCreated".equals(method.getName()) && p.length == 1 && p[0] == View.class) {
                                XposedBridge.hookMethod(method, new XC_MethodHook() {
                                    @Override protected void afterHookedMethod(MethodHookParam call) {
                                        HushHookStatus.report("story_save", "INVOKED", "Story play-area view created");
                                        HushStoryDownload.attachPlayArea(call.thisObject, (View) call.args[0]);
                                    }
                                });
                            } else if (p.length == 2 && p[0] == int.class
                                    && "com.ss.android.ugc.aweme.feed.model.Aweme".equals(p[1].getName())) {
                                XposedBridge.hookMethod(method, new XC_MethodHook() {
                                    @Override protected void afterHookedMethod(MethodHookParam call) {
                                        HushHookStatus.report("story_save", "INVOKED", "Story model bound to play-area component");
                                        HushStoryDownload.recordStory(call.thisObject,
                                                ((Integer) call.args[0]).intValue(), call.args[1]);
                                    }
                                });
                            }
                        }
                        HushHookStatus.report("story_save", "MATCHED", "Story play-area component found: " + type.getName());
                        XposedBridge.log("HushLSP Downloads: story play-area hooks registered for " + type.getName());
                    } catch (Throwable error) {
                        STORY_COMPONENT_HOOKS.remove(type.getName());
                        XposedBridge.log("HushLSP Downloads: story play-area inspection failed: " + error);
                    }
                }
            });
            HushHookStatus.report("story_discovery", "ARMED", "Watching TikTok class loading for StoryImmersivePlayAreaComponent");
        } catch (Throwable error) {
            HushHookStatus.report("story_discovery", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP Downloads: story discovery unavailable: " + error);
        }
    }

    /**
     * Application.attach is the first reliable point at which TikTok has a Context.
     * Load the optional extension from HushLSP's own APK assets, not TikTok's assets.
     */
    private static void hookApplicationAttach(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(android.app.Application.class, "attach",
                    Context.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    android.app.Application app = (android.app.Application) param.thisObject;
                    if (!TARGET.equals(app.getPackageName())) return;
                    HushHookStatus.flush(app);
                    HushHookStatus.report("app_attach", "INVOKED", "TikTok Application.attach completed");
                    try {
                        Context module = app.createPackageContext("io.hushlsp",
                                Context.CONTEXT_IGNORE_SECURITY);
                        HushPhotoDownload.init(app);
                        HushStoryDownload.init(app);
                        HushProfilePictureDownload.init(app);
                        // DexKit performs fingerprint-based discovery against TikTok's installed APK.
                        HushDexKit.discover(app.getApplicationInfo().sourceDir, lpparam.classLoader);
                        HushRuntimeDex.load(module, lpparam.classLoader, lpparam);
                    } catch (Throwable t) {
                        XposedBridge.log("HushLSP RuntimeDEX: module context unavailable: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP RuntimeDEX: Application.attach hook unavailable: " + t);
        }
    }

    /**
     * Runtime port of HushFeed's DownloadAddress/CleanDownloadAddress behavior.
     * TikTok 48.0.4's Video model exposes getDownloadNoWatermarkAddr(); redirecting
     * getDownloadAddr() to it keeps the installed APK unchanged.
     */
    private static void hookNoWatermarkDownload(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod("com.ss.android.ugc.aweme.feed.model.Video",
                    lpparam.classLoader, "getDownloadAddr", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    String mode = preferenceString(KEY_VIDEO_QUALITY, "auto");
                    if (!"auto".equals(mode)) {
                        Object selected = chooseDownloadGear(param.thisObject, mode,
                                preferenceString(KEY_VIDEO_CODEC, "auto"));
                        if (selected != null) { param.setResult(selected); return; }
                    }
                    if (!enabled(KEY_DOWNLOAD_NO_WATERMARK)) return;
                    try {
                        Object clean = XposedHelpers.callMethod(param.thisObject, "getDownloadNoWatermarkAddr");
                        if (clean != null) param.setResult(clean);
                    } catch (Throwable t) {
                        XposedBridge.log("HushLSP Downloads: clean URL lookup failed: " + t);
                    }
                }
            });
            XposedBridge.log("HushLSP Downloads: clean-address and quality hook installed");
        } catch (Throwable t) {
            XposedBridge.log("HushLSP Downloads: download address hook unavailable: " + t);
        }
    }

    private static Object chooseDownloadGear(Object video, String mode, String codecMode) {
        try {
            if (Boolean.TRUE.equals(XposedHelpers.callMethod(video, "hasDashBitrate"))) return null;
            Object gears = readField(video, "bitRateList");
            if (!(gears instanceof List)) gears = readField(video, "bitRate");
            if (!(gears instanceof List)) return null;
            Object best = null;
            int bestHeight = 0;
            long bestRate = 0;
            int bestCodec = Integer.MAX_VALUE;
            int target = qualityTarget(mode);
            boolean lowest = "lowest".equals(mode);
            for (Object gear : (List<?>) gears) {
                Object addr = property(gear, "getPlayAddr", "playAddr");
                if (!hasHttpUrl(addr)) continue;
                int codec = number(property(gear, "isBytevc1", "isBytevc1"));
                // TikTok codec codes: 0 = H.264, 1 = ByteVC1/HEVC, 2 = ByteVC2.
                // ByteVC2 is intentionally excluded because many Android players cannot decode it.
                if (codec < 0 || codec > 1) continue;
                if ("h264".equals(codecMode) && codec != 0) continue;
                String name = string(property(gear, "getGearName", "gearName"));
                int height = parseHeight(name, addr);
                if (target > 0 && height <= 0) continue;
                long rate = longNumber(property(gear, "getBitRate", "bitRate"));
                boolean better;
                if (best == null) {
                    better = true;
                } else if (height == bestHeight && codec != bestCodec) {
                    // At equal resolution, codec preference takes priority over bitrate.
                    // "hevc" means HEVC first, not HEVC-only; H.264 remains the fallback.
                    better = "hevc".equals(codecMode) ? codec == 1 : codec == 0;
                } else {
                    better = betterQuality(height, rate, bestHeight, bestRate, target, lowest);
                }
                if (better) {
                    best = addr; bestHeight = height; bestRate = rate; bestCodec = codec;
                }
            }
            return best;
        } catch (Throwable t) {
            XposedBridge.log("HushLSP Downloads: quality selection failed safely: " + t);
            return null;
        }
    }

    /**
     * Select a real TikTok video rendition for the native save path. DASH videos are left to
     * TikTok because selecting only the video track could silently drop audio.
     */
    private static int qualityTarget(String mode) {
        try {
            if ("highest".equals(mode) || "lowest".equals(mode)) return 0;
            return Integer.parseInt(mode);
        } catch (Throwable ignored) { return -1; }
    }

    private static boolean betterQuality(int h, long rate, int oldH, long oldRate, int target, boolean lowest) {
        if (target > 0) {
            boolean under = h <= target, oldUnder = oldH <= target;
            if (under != oldUnder) return under;
            if (h != oldH) return under ? h > oldH : h < oldH;
        }
        if (h != oldH) return lowest ? h < oldH : h > oldH;
        return lowest ? rate < oldRate : rate > oldRate;
    }

    private static Object readField(Object object, String name) {
        if (object == null) return null;
        for (Class<?> c = object.getClass(); c != null; c = c.getSuperclass()) {
            try { java.lang.reflect.Field f = c.getDeclaredField(name); f.setAccessible(true); return f.get(object); }
            catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object property(Object object, String getter, String field) {
        if (object == null) return null;
        try { return XposedHelpers.callMethod(object, getter); } catch (Throwable ignored) {}
        return readField(object, field);
    }

    private static int number(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private static long longNumber(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static String string(Object value) { return value instanceof String ? (String) value : null; }

    private static boolean hasHttpUrl(Object model) {
        Object urls = property(model, "getUrlList", "urlList");
        if (!(urls instanceof List)) return false;
        for (Object url : (List<?>) urls) {
            if (url instanceof String && (((String) url).startsWith("https://") || ((String) url).startsWith("http://"))) return true;
        }
        return false;
    }

    private static int parseHeight(String name, Object address) {
        if (name != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![0-9])(2160|1440|1080|960|720|640|576|540|480|432|360|288|240)(?![0-9])").matcher(name);
            if (m.find()) return Integer.parseInt(m.group(1));
        }
        int w = number(property(address, "getWidth", "width"));
        int h = number(property(address, "getHeight", "height"));
        return w > 0 && h > 0 ? Math.min(w, h) : Math.max(w, h);
    }

    /** Route TikTok's MediaStore saves to user-selected folders on Android 10+. */
    private static void hookMediaStoreDestination() {
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            XposedBridge.hookAllMethods(android.content.ContentResolver.class, "insert", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length < 2 || !(param.args[0] instanceof Uri)
                            || !(param.args[1] instanceof android.content.ContentValues)) return;
                    Uri uri = (Uri) param.args[0];
                    if (!"media".equals(uri.getAuthority())) return;
                    String path = uri.getPath();
                    if (path == null) return;
                    String key;
                    if (path.contains("/video/")) key = KEY_VIDEO_PATH;
                    else if (path.contains("/images/")) key = KEY_PHOTO_PATH;
                    else return;
                    String selected = preferenceString(key, "");
                    if (selected.isEmpty()) return;
                    String safe = safeMediaFolder(selected);
                    if (safe == null) return;
                    android.content.ContentValues values =
                            new android.content.ContentValues((android.content.ContentValues) param.args[1]);
                    values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, safe);
                    boolean videoMedia = path.contains("/video/");
                    String prefix = safeFilenamePrefix(preferenceString(videoMedia ? KEY_VIDEO_PREFIX : KEY_PHOTO_PREFIX, ""));
                    boolean dateStamp = enabled(videoMedia ? KEY_VIDEO_DATE : KEY_PHOTO_DATE);
                    String stamp = dateStamp ? new java.text.SimpleDateFormat("yyyyMMdd_", java.util.Locale.US).format(new java.util.Date()) : "";
                    String current = values.getAsString(android.provider.MediaStore.MediaColumns.DISPLAY_NAME);
                    if (current != null && (!prefix.isEmpty() || !stamp.isEmpty())
                            && !current.startsWith(prefix + stamp)) {
                        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, prefix + stamp + current);
                    }
                    param.args[1] = values;
                }
            });
            XposedBridge.log("HushLSP Downloads: MediaStore destination hook installed");
        } catch (Throwable t) {
            XposedBridge.log("HushLSP Downloads: MediaStore destination hook unavailable: " + t);
        }
    }

    private static String safeFilenamePrefix(String input) {
        String value = input.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (value.length() > 32) value = value.substring(0, 32);
        return value;
    }

    private static String preferenceString(String key, String fallback) {
        try {
            XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREF_FILE);
            p.reload();
            return p.getString(key, fallback);
        } catch (Throwable ignored) { return fallback; }
    }

    /** Restrict destinations to safe relative folders under DCIM; reject traversal and absolute paths. */
    private static String safeMediaFolder(String input) {
        if (input == null) return null;
        String value = input.trim().replace('\\', '/');
        // RELATIVE_PATH must be relative. Do not silently turn an absolute path into
        // a different folder; reject it, along with traversal and ambiguous segments.
        if (value.isEmpty() || value.startsWith("/") || value.matches("^[A-Za-z]:.*")
                || value.contains("//") || value.length() > 180) return null;
        String[] segments = value.split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) return null;
        }
        if (!value.startsWith("DCIM/") && !value.equals("DCIM")) value = "DCIM/" + value;
        return value.endsWith("/") ? value : value + "/";
    }

    private static void hookTransitions() {
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "overridePendingTransition",
                    int.class, int.class, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            if (!enabled(KEY_NO_TRANSITIONS)) return;
                            param.args[0] = 0;
                            param.args[1] = 0;
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: screen transition hook unavailable: " + t);
        }

        // Android 14 introduced Activity.overrideActivityTransition. Hook it only when present.
        try {
            for (Method m : Activity.class.getDeclaredMethods()) {
                if (!"overrideActivityTransition".equals(m.getName())) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!enabled(KEY_NO_TRANSITIONS)) return;
                        for (int i = 1; i < param.args.length; i++) {
                            if (param.args[i] instanceof Integer) param.args[i] = 0;
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: Android 14 transition hook unavailable: " + t);
        }
    }

    private static void hookShortcutPublishing() {
        if (Build.VERSION.SDK_INT < 25) return;
        for (String method : new String[]{"setDynamicShortcuts", "addDynamicShortcuts"}) {
            try {
                XposedBridge.hookAllMethods(ShortcutManager.class, method, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!enabled(KEY_HIDE_SHORTCUTS)) return;
                        if (param.args.length > 0 && param.args[0] instanceof List) {
                            param.args[0] = Collections.emptyList();
                        }
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log("HushLSP: shortcut publish hook " + method + " unavailable: " + t);
            }
        }
    }

    private static void hookShortcutCleanup() {
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            XposedBridge.hookAllMethods(Activity.class, "onCreate", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (shortcutCleanupDone || !enabled(KEY_HIDE_SHORTCUTS)) return;
                    Activity activity = (Activity) param.thisObject;
                    if (!TARGET.equals(activity.getPackageName())) return;
                    shortcutCleanupDone = true;
                    try {
                        ShortcutManager manager = (ShortcutManager)
                                activity.getSystemService(Context.SHORTCUT_SERVICE);
                        if (manager != null) manager.removeAllDynamicShortcuts();
                    } catch (Throwable t) {
                        XposedBridge.log("HushLSP: could not clear TikTok dynamic shortcuts: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: shortcut cleanup hook unavailable: " + t);
        }
    }

    private static final String[] CONTACT_COLUMNS = {
        "_id", "_count", "lookup", "display_name", "display_name_alt", "display_name_source",
        "phonetic_name", "phonetic_name_style", "sort_key", "sort_key_alt", "name_raw_contact_id",
        "photo_id", "photo_file_id", "photo_uri", "photo_thumb_uri", "in_visible_group",
        "in_default_directory", "is_user_profile", "has_phone_number",
        "contact_last_updated_timestamp", "times_contacted", "last_time_contacted", "starred",
        "pinned", "custom_ringtone", "send_to_voicemail", "contact_presence",
        "contact_chat_capability", "contact_status", "contact_status_ts",
        "contact_status_res_package", "contact_status_label", "contact_status_icon",
        "contact_id", "raw_contact_id", "aggregation_mode", "deleted", "raw_contact_is_read_only",
        "raw_contact_is_user_profile", "account_name", "account_type", "account_type_and_data_set",
        "data_set", "sourceid", "version", "dirty", "sync1", "sync2", "sync3", "sync4",
        "mimetype", "is_primary", "is_super_primary", "is_read_only", "data_version",
        "data1", "data2", "data3", "data4", "data5", "data6", "data7", "data8", "data9", "data10",
        "data11", "data12", "data13", "data14", "data15",
        "data_sync1", "data_sync2", "data_sync3", "data_sync4", "carrier_presence",
        "preferred_phone_account_component_name", "preferred_phone_account_id",
        "mode", "chat_capability", "status", "status_ts", "status_res_package", "status_label",
        "status_icon", "number", "type", "label", "normalized_number", "data_id",
        "title", "notes", "system_id", "group_visible", "should_sync", "auto_add", "favorites",
        "group_is_read_only", "summ_count", "summ_phones", "_display_name", "_size"
    };

    private static void hookContactQueries() {
        try {
            XposedBridge.hookAllMethods(android.content.ContentResolver.class, "query", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(KEY_BLOCK_CONTACTS) || param.args.length < 2 || !(param.args[0] instanceof Uri)) return;
                    Uri uri = (Uri) param.args[0];
                    if (!ContactsContract.AUTHORITY.equals(uri.getAuthority())) return;
                    String[] projection = param.args[1] instanceof String[] ? (String[]) param.args[1] : CONTACT_COLUMNS;
                    param.setResult(new MatrixCursor(projection.clone()));
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: contact query hook unavailable: " + t);
        }
    }

    private static void hookInstalledAppQueries() {
        try {
            Class<?> pmClass = XposedHelpers.findClassIfExists("android.app.ApplicationPackageManager", null);
            if (pmClass == null) pmClass = PackageManager.class;
            for (String method : new String[]{"getInstalledPackages", "getInstalledApplications"}) {
                XposedBridge.hookAllMethods(pmClass, method, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (enabled(KEY_BLOCK_APPS)) param.setResult(Collections.emptyList());
                    }
                });
            }
            XposedBridge.hookAllMethods(pmClass, "queryIntentActivities", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(KEY_BLOCK_APPS) || param.args.length == 0 || !(param.args[0] instanceof Intent)) return;
                    Intent intent = (Intent) param.args[0];
                    if (Intent.ACTION_MAIN.equals(intent.getAction())
                            && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                            && intent.getPackage() == null && intent.getComponent() == null) {
                        param.setResult(Collections.emptyList());
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: installed-app query hooks unavailable: " + t);
        }
    }

    private static void hookLocationAccess() {
        try {
            XposedBridge.hookAllMethods(LocationManager.class, "getLastKnownLocation", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_BLOCK_LOCATION)) param.setResult(null);
                }
            });
            for (String method : new String[]{"requestSingleUpdate", "requestLocationUpdates"}) {
                XposedBridge.hookAllMethods(LocationManager.class, method, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (enabled(KEY_BLOCK_LOCATION)) param.setResult(null);
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: location hooks unavailable: " + t);
        }
    }


    /** HushFeed Device privacy guard: suppresses all three Android clipboard read APIs. */
    private static void hookClipboardAccess() {
        try {
            XposedBridge.hookAllMethods(ClipboardManager.class, "getPrimaryClip", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_BLOCK_CLIPBOARD)) param.setResult(null);
                }
            });
            XposedBridge.hookAllMethods(ClipboardManager.class, "getText", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_BLOCK_CLIPBOARD)) param.setResult("");
                }
            });
            XposedBridge.hookAllMethods(ClipboardManager.class, "hasPrimaryClip", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_BLOCK_CLIPBOARD)) param.setResult(false);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: clipboard privacy hooks unavailable: " + t);
        }
    }

    /** HushFeed Device privacy guard: returns Google's deleted/opted-out advertising ID. */
    private static void hookAdvertisingId() {
        try {
            Class<?> info = XposedHelpers.findClassIfExists(
                    "com.google.android.gms.ads.identifier.AdvertisingIdClient$Info",
                    HushFeedRuntimeHooks.class.getClassLoader());
            if (info == null) return;
            XposedBridge.hookAllMethods(info, "getId", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_BLOCK_AD_ID)) {
                        param.setResult("00000000-0000-0000-0000-000000000000");
                    }
                }
            });
            XposedBridge.hookAllMethods(info, "isLimitAdTrackingEnabled", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (enabled(KEY_BLOCK_AD_ID)) param.setResult(true);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: advertising ID hooks unavailable: " + t);
        }
    }


    /**
     * HushFeed's Allow screenshots and Circle to Search behavior: prevent TikTok windows
     * from setting FLAG_SECURE. This is scoped to the TikTok process and is opt-in.
     */
    private static void hookAllowScreenCapture() {
        try {
            XposedBridge.hookAllMethods(Window.class, "addFlags", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(KEY_ALLOW_SCREEN_CAPTURE) || param.args.length < 1) return;
                    if (param.args[0] instanceof Integer) {
                        param.args[0] = ((Integer) param.args[0]) & ~FLAG_SECURE;
                    }
                }
            });
            XposedBridge.hookAllMethods(Window.class, "setFlags", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(KEY_ALLOW_SCREEN_CAPTURE) || param.args.length < 2) return;
                    if (param.args[0] instanceof Integer && param.args[1] instanceof Integer) {
                        // Window.setFlags(flags, mask) only changes bits selected by mask.
                        // Clear FLAG_SECURE in flags AND include it in mask so the clear is applied.
                        param.args[0] = ((Integer) param.args[0]) & ~FLAG_SECURE;
                        param.args[1] = ((Integer) param.args[1]) | FLAG_SECURE;
                    }
                }
            });
            XposedBridge.hookAllMethods(Window.class, "setAttributes", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!enabled(KEY_ALLOW_SCREEN_CAPTURE) || param.args.length < 1
                            || !(param.args[0] instanceof WindowManager.LayoutParams)) return;
                    WindowManager.LayoutParams attrs = (WindowManager.LayoutParams) param.args[0];
                    attrs.flags &= ~FLAG_SECURE;
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("HushLSP: allow screen capture hooks unavailable: " + t);
        }
    }

}
