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
