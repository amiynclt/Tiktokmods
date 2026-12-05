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


    /** NexAlloy-style runtime fingerprint port of HushFeed's two avatar long-press handlers. */
    private static void discoverAvatarHandlers(DexKitBridge bridge, ClassLoader loader) {
        try {
            MethodMatcher own = MethodMatcher.create().returnType("void").paramCount(1, 2)
                    .usingStrings("long_press", "long_hold_head", "photo", "video");
            MethodMatcher other = MethodMatcher.create().returnType("void").paramCount(1, 2)
                    .usingStrings("long_press", "long_hold_head")
                    .not(MethodMatcher.create().usingStrings("photo"));
            java.util.List<?> ownRows = bridge.findMethod(FindMethod.create().matcher(own));
            java.util.List<?> otherRows = bridge.findMethod(FindMethod.create().matcher(other));
            java.util.Set<String> hooked = new java.util.HashSet<>();
            int accepted = 0;
            for (java.util.List<?> rows : java.util.Arrays.asList(ownRows, otherRows)) {
                for (Object data : rows) {
                    Method method = (Method) data.getClass().getMethod("getMethodInstance", ClassLoader.class)
                            .invoke(data, loader);
                    if (!isAvatarLongPressSignature(method)) continue;
                    String key = method.toGenericString();
                    if (!hooked.add(key)) continue;
                    HushFeedRuntimeHooks.hookProfileAvatarMethod(method);
                    accepted++;
                }
            }
            XposedBridge.log("HushLSP DexKit: HushFeed avatar long-press fingerprint matches=" + accepted);
            HushHookStatus.report("profile_avatar_discovery", accepted == 0 ? "NO_MATCH" : "MATCHED",
                    "HushFeed avatar gesture fingerprints resolved " + accepted + " method(s)");
        } catch (Throwable error) {
            XposedBridge.log("HushLSP DexKit: avatar fingerprint discovery failed: " + error);
            HushHookStatus.report("profile_avatar_discovery", "FAILED", String.valueOf(error));
        }
    }

    private static boolean isAvatarLongPressSignature(Method method) {
        if (method.getReturnType() != void.class) return false;
        Class<?>[] p = method.getParameterTypes();
        if (Modifier.isStatic(method.getModifiers())) {
            return p.length == 2 && android.view.View.class.isAssignableFrom(p[1]);
        }
        return p.length == 1 && android.view.View.class.isAssignableFrom(p[0]);
    }
\n    private static boolean isPhotoSaveSignature(Method method) {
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
