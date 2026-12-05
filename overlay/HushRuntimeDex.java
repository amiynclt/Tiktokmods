package io.hushlsp;

import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import dalvik.system.InMemoryDexClassLoader;
import de.robv.android.xposed.XposedBridge;

/**
 * Loads an optional extension DEX into TikTok's process without changing the installed APK.
 *
 * Contract: assets/hush-runtime.dex must contain io.hushlsp.runtime.EntryPoint with
 * public static void install(ClassLoader targetLoader, Object loadPackageParam).
 * The extension is loaded only inside the supported TikTok process. It may register
 * additional LSPosed hooks through the Xposed API available from the parent loader.
 */
public final class HushRuntimeDex {
    private static final String ASSET = "hush-runtime.dex";
    private static final String ENTRY = "io.hushlsp.runtime.EntryPoint";
    private static volatile boolean attempted;

    private HushRuntimeDex() {}

    public static synchronized void load(android.content.Context context,
                                          ClassLoader targetLoader,
                                          Object loadPackageParam) {
        if (attempted) return;
        attempted = true;
        if (Build.VERSION.SDK_INT < 26) {
            XposedBridge.log("HushLSP RuntimeDEX: Android 8.0+ required for in-memory DEX");
            return;
        }
        try (InputStream in = context.getAssets().open(ASSET);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) != -1) out.write(chunk, 0, n);
            byte[] dex = out.toByteArray();
            if (dex.length < 112 || dex[0] != 'd' || dex[1] != 'e'
                    || dex[2] != 'x' || dex[3] != '\n') {
                throw new IllegalStateException("Extension asset is not a valid DEX file");
            }
            InMemoryDexClassLoader extensionLoader =
                    new InMemoryDexClassLoader(ByteBuffer.wrap(dex), targetLoader);
            Class<?> entry = Class.forName(ENTRY, true, extensionLoader);
            Method install = entry.getDeclaredMethod("install", ClassLoader.class, Object.class);
            install.invoke(null, targetLoader, loadPackageParam);
            XposedBridge.log("HushLSP RuntimeDEX: extension installed (" + dex.length + " bytes)");
        } catch (java.io.FileNotFoundException missing) {
            XposedBridge.log("HushLSP RuntimeDEX: no extension payload packaged yet; base hooks remain active");
        } catch (Throwable error) {
            XposedBridge.log("HushLSP RuntimeDEX: extension failed safely: " + error);
        }
    }
}
