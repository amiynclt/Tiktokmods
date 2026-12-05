package io.hushlsp

import de.robv.android.xposed.XposedBridge
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Modifier
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * DexKit-backed runtime fingerprint discovery for TikTok 48.0.4.
 * Reads the installed APK and resolves a reflected method for LSPosed hooking.
 */
object HushDexKit {
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "HushLSP-DexKit").apply { isDaemon = true }
    }
    private val started = AtomicBoolean(false)

    @JvmStatic
    fun discover(apkPath: String, targetLoader: ClassLoader) {
        if (!started.compareAndSet(false, true)) return
        executor.execute {
            var bridge: DexKitBridge? = null
            try {
                System.loadLibrary("dexkit")
                bridge = DexKitBridge.create(apkPath)
                val candidates = bridge.findMethod {
                    matcher {
                        modifiers = Modifier.STATIC
                        returnType = "void"
                        paramCount = 10
                        invokeMethods {
                            add {
                                declaredClass("com.ss.android.ugc.aweme.feed.model.Aweme")
                                name("getAid")
                            }
                        }
                    }
                }.filter { method ->
                    val params = method.paramTypes.map { it.descriptor }
                    val owner = method.declaredClass?.descriptor
                    params.size == 10 &&
                        owner != null &&
                        params[0] == owner &&
                        params[1] == "Ljava/lang/String;" &&
                        params[2] == "Ljava/lang/String;" &&
                        params[4] == "Lcom/ss/android/ugc/aweme/feed/model/Aweme;" &&
                        params[5] == "Ljava/util/Set;" &&
                        params[7] == "Z" &&
                        params[8] == "Lkotlin/jvm/functions/Function1;" &&
                        params[9] == "I" &&
                        isReference(params[3]) &&
                        isReference(params[6])
                }

                XposedBridge.log("HushLSP DexKit: photo-save fingerprint candidates=${candidates.size}")
                if (candidates.size == 1) {
                    val reflected = candidates.single().getMethodInstance(targetLoader)
                    HushFeedRuntimeHooks.hookPhotoSaveMethod(reflected)
                    XposedBridge.log("HushLSP DexKit: photo-save fingerprint resolved and registered")
                } else if (candidates.size > 1) {
                    candidates.take(8).forEach {
                        XposedBridge.log("HushLSP DexKit: ambiguous candidate ${it.descriptor}")
                    }
                    XposedBridge.log("HushLSP DexKit: refusing ambiguous photo-save hook; class-loader fingerprint fallback remains active")
                } else {
                    XposedBridge.log("HushLSP DexKit: no exact photo-save fingerprint match; class-loader fallback remains active")
                }
            } catch (t: Throwable) {
                XposedBridge.log("HushLSP DexKit: discovery failed; class-loader fallback remains active: $t")
            } finally {
                try {
                    bridge?.close()
                } catch (t: Throwable) {
                    XposedBridge.log("HushLSP DexKit: bridge close failed: $t")
                }
            }
        }
    }

    private fun isReference(descriptor: String): Boolean =
        descriptor.startsWith("L") || descriptor.startsWith("[")
}
