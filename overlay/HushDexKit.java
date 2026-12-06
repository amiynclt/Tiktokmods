package io.hushlsp;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XposedBridge;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.enums.MatchType;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.query.matchers.MethodsMatcher;

/** Java-source DexKit fingerprint discovery for TikTok's photo-save job. */
public final class HushDexKit {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "HushLSP-DexKit");
        thread.setDaemon(true);
        return thread;
    });
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private HushDexKit() {}

    public static void discover(String apkPath, ClassLoader targetLoader) {
        if (!STARTED.compareAndSet(false, true)) return;
        EXECUTOR.execute(() -> {
            DexKitBridge bridge = null;
            try {
                System.loadLibrary("dexkit");
                bridge = DexKitBridge.create(apkPath);
                MethodMatcher aidCall = MethodMatcher.create()
                        .declaredClass("com.ss.android.ugc.aweme.feed.model.Aweme")
                        .name("getAid");
                MethodsMatcher invokedMethods = MethodsMatcher.create()
                        .add(aidCall).matchType(MatchType.Contains);
                MethodMatcher photoJob = MethodMatcher.create()
                        .modifiers(Modifier.STATIC).returnType("void")
                        .paramCount(10).invokeMethods(invokedMethods);
                List<?> candidates = bridge.findMethod(FindMethod.create().matcher(photoJob));
                Method resolved = null;
                int matches = 0;
                for (Object data : candidates) {
                    Method method = (Method) data.getClass()
                            .getMethod("getMethodInstance", ClassLoader.class)
                            .invoke(data, targetLoader);
                    if (!isPhotoSaveSignature(method)) continue;
                    resolved = method;
                    matches++;
                }
                discoverAvatarHandlers(bridge, targetLoader);
                discoverPhotoVideoConversion(bridge, targetLoader);
                discoverCommentImageWatermark(bridge, targetLoader);
                XposedBridge.log("HushLSP DexKit: photo-save fingerprint candidates=" + matches);
                if (matches == 1 && resolved != null) {
                    HushFeedRuntimeHooks.hookPhotoSaveMethod(resolved);
                    XposedBridge.log("HushLSP DexKit: photo-save fingerprint resolved and registered");
                } else if (matches > 1) {
                    XposedBridge.log("HushLSP DexKit: ambiguous photo-save candidates; refusing DexKit hook");
                } else {
                    XposedBridge.log("HushLSP DexKit: no exact photo-save match; class-loader fallback remains active");
                }
            } catch (Throwable error) {
                XposedBridge.log("HushLSP DexKit: discovery failed; class-loader fallback remains active: " + error);
            } finally {
                if (bridge != null) try { bridge.close(); }
                catch (Throwable error) { XposedBridge.log("HushLSP DexKit: close failed: " + error); }
            }
        });
    }


    /**
     * Runtime counterpart of the three upstream avatar fingerprints:
     * one own-profile handler (long_press + long_hold_head + photo + video),
     * one other-profile handler (long_press + long_hold_head, without photo),
     * both on the same synthetic listener class with exactly one captured object field.
     */
    private static void discoverAvatarHandlers(DexKitBridge bridge, ClassLoader loader) {
        try {
            MethodMatcher own = MethodMatcher.create().returnType("void").paramCount(1, 2)
                    .usingStrings("long_press", "long_hold_head", "photo", "video");
            MethodMatcher other = MethodMatcher.create().returnType("void").paramCount(1, 2)
                    .usingStrings("long_press", "long_hold_head")
                    .not(MethodMatcher.create().usingStrings("photo"));
            java.util.List<?> ownRows = bridge.findMethod(FindMethod.create().matcher(own));
            java.util.List<?> otherRows = bridge.findMethod(FindMethod.create().matcher(other));

            java.util.Map<String, java.util.List<Method>> ownByClass =
                    new java.util.HashMap<String, java.util.List<Method>>();
            java.util.Map<String, java.util.List<Method>> otherByClass =
                    new java.util.HashMap<String, java.util.List<Method>>();
            for (Object data : ownRows) {
                Method method = (Method) data.getClass().getMethod("getMethodInstance", ClassLoader.class)
                        .invoke(data, loader);
                if (!isAvatarLongPressSignature(method)) continue;
                ownByClass.computeIfAbsent(method.getDeclaringClass().getName(),
                        k -> new java.util.ArrayList<Method>()).add(method);
            }
            for (Object data : otherRows) {
                Method method = (Method) data.getClass().getMethod("getMethodInstance", ClassLoader.class)
                        .invoke(data, loader);
                if (!isAvatarLongPressSignature(method)) continue;
                otherByClass.computeIfAbsent(method.getDeclaringClass().getName(),
                        k -> new java.util.ArrayList<Method>()).add(method);
            }

            java.util.List<String> acceptedClasses = new java.util.ArrayList<String>();
            for (String owner : ownByClass.keySet()) {
                java.util.List<Method> ownMethods = ownByClass.get(owner);
                java.util.List<Method> otherMethods = otherByClass.get(owner);
                if (ownMethods == null || ownMethods.size() != 1
                        || otherMethods == null || otherMethods.size() != 1) continue;
                Class<?> listenerClass = ownMethods.get(0).getDeclaringClass();
                java.lang.reflect.Field capture = uniqueCapturedObjectField(listenerClass);
                if (capture == null) continue;
                HushFeedRuntimeHooks.hookProfileAvatarMethod(ownMethods.get(0), capture);
                HushFeedRuntimeHooks.hookProfileAvatarMethod(otherMethods.get(0), capture);
                acceptedClasses.add(owner);
            }

            XposedBridge.log("HushLSP DexKit: upstream avatar listener classes resolved="
                    + acceptedClasses.size());
            HushHookStatus.report("profile_avatar_discovery",
                    acceptedClasses.size() == 1 ? "MATCHED" : "NO_MATCH",
                    "Expected one listener class with one own-profile and one other-profile handler; found "
                            + acceptedClasses.size());
        } catch (Throwable error) {
            XposedBridge.log("HushLSP DexKit: avatar fingerprint discovery failed: " + error);
            HushHookStatus.report("profile_avatar_discovery", "FAILED", String.valueOf(error));
        }
    }

    /** Runtime fingerprint port of HushFeed's PhotoVideoConversionFingerprint. */
    private static void discoverPhotoVideoConversion(DexKitBridge bridge, ClassLoader loader) {
        try {
            MethodMatcher fingerprint = MethodMatcher.create()
                    .modifiers(Modifier.STATIC).returnType("void").paramCount(3)
                    .usingStrings("photo_mode_save_image_as_video",
                            "photo_mode_save_live_photo_as_video",
                            "saveImageAsVideo start aid=");
            java.util.List<?> rows = bridge.findMethod(FindMethod.create().matcher(fingerprint));
            java.util.List<Method> matches = new java.util.ArrayList<Method>();
            for (Object data : rows) {
                Method method = (Method) data.getClass()
                        .getMethod("getMethodInstance", ClassLoader.class).invoke(data, loader);
                Class<?>[] p = method.getParameterTypes();
                if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class
                        || p.length != 3
                        || !"com.ss.android.ugc.aweme.feed.model.Aweme".equals(p[0].getName())
                        || p[1] != String.class
                        || !"kotlin.jvm.functions.Function1".equals(p[2].getName())) continue;
                matches.add(method);
            }
            if (matches.size() == 1) {
                HushFeedRuntimeHooks.hookPhotoVideoConversionMethod(matches.get(0));
                HushHookStatus.report("photo_video_conversion_discovery", "MATCHED",
                        "Resolved the exact upstream Photo Mode video-choice fingerprint");
            } else {
                HushHookStatus.report("photo_video_conversion_discovery",
                        matches.isEmpty() ? "NO_MATCH" : "AMBIGUOUS",
                        "Expected one Photo Mode conversion method; found " + matches.size());
            }
            XposedBridge.log("HushLSP DexKit: Photo Mode conversion fingerprint matches=" + matches.size());
        } catch (Throwable error) {
            XposedBridge.log("HushLSP DexKit: Photo Mode conversion discovery failed: " + error);
            HushHookStatus.report("photo_video_conversion_discovery", "FAILED", String.valueOf(error));
        }
    }

    /**
     * Runtime fingerprint for HushFeed's CommentImageWatermarkFingerprint.
     * The upstream method is identified by the [tiktok_logo] marker and its Canvas bitmap draw.
     * Ambiguous matches are refused rather than risking ordinary comment-image rendering.
     */
    private static void discoverCommentImageWatermark(DexKitBridge bridge, ClassLoader loader) {
        try {
            MethodMatcher drawBitmap = MethodMatcher.create()
                    .declaredClass("android.graphics.Canvas").name("drawBitmap");
            MethodsMatcher drawsBitmap = MethodsMatcher.create()
                    .add(drawBitmap).matchType(MatchType.Contains);
            MethodMatcher fingerprint = MethodMatcher.create()
                    .returnType("void").paramCount(1)
                    .usingStrings("[tiktok_logo]")
                    .invokeMethods(drawsBitmap);
            java.util.List<?> rows = bridge.findMethod(FindMethod.create().matcher(fingerprint));
            java.util.List<Method> matches = new java.util.ArrayList<Method>();
            for (Object data : rows) {
                Method method = (Method) data.getClass()
                        .getMethod("getMethodInstance", ClassLoader.class).invoke(data, loader);
                Class<?>[] p = method.getParameterTypes();
                if (method.getReturnType() != void.class || p.length != 1
                        || !android.graphics.Bitmap.class.isAssignableFrom(p[0])) continue;
                matches.add(method);
            }
            if (matches.size() == 1) {
                HushFeedRuntimeHooks.hookCommentImageWatermarkMethod(matches.get(0));
                HushHookStatus.report("comment_image_watermark_discovery", "MATCHED",
                        "Resolved the unique [tiktok_logo] Canvas bitmap-draw method");
            } else {
                HushHookStatus.report("comment_image_watermark_discovery",
                        matches.isEmpty() ? "NO_MATCH" : "AMBIGUOUS",
                        "Expected one comment-image watermark method; found " + matches.size());
            }
            XposedBridge.log("HushLSP DexKit: comment-image watermark fingerprint matches=" + matches.size());
        } catch (Throwable error) {
            XposedBridge.log("HushLSP DexKit: comment-image watermark discovery failed: " + error);
            HushHookStatus.report("comment_image_watermark_discovery", "FAILED", String.valueOf(error));
        }
    }

    /** Mirrors AdvancedDownloadsPatchKt.avatarCaptureField(): exactly one instance object field. */
    private static java.lang.reflect.Field uniqueCapturedObjectField(Class<?> type) {
        java.lang.reflect.Field found = null;
        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || field.getType().isPrimitive()
                    || field.getType().isArray()) continue;
            if (found != null) return null;
            found = field;
        }
        return found;
    }

    private static boolean isAvatarLongPressSignature(Method method) {
        if (method.getReturnType() != void.class) return false;
        Class<?>[] p = method.getParameterTypes();
        if (Modifier.isStatic(method.getModifiers())) {
            return p.length == 2 && android.view.View.class.isAssignableFrom(p[1]);
        }
        return p.length == 1 && android.view.View.class.isAssignableFrom(p[0]);
    }

    private static boolean isPhotoSaveSignature(Method method) {
        Class<?>[] p = method.getParameterTypes();
        return Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class
                && p.length == 10 && p[0] == method.getDeclaringClass()
                && p[1] == String.class && p[2] == String.class
                && "com.ss.android.ugc.aweme.feed.model.Aweme".equals(p[4].getName())
                && java.util.Set.class.isAssignableFrom(p[5])
                && p[7] == boolean.class
                && "kotlin.jvm.functions.Function1".equals(p[8].getName())
                && p[9] == int.class && !p[3].isPrimitive() && !p[6].isPrimitive();
    }
}
