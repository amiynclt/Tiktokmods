package io.hushlsp;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.iface.MultiDexContainer;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Runtime equivalent of HushFeed's Enable voice comments patch.
 *
 * It resolves TikTok's lazy AB gate by the stable key "audio_comment_publish", rather than
 * hard-coding an obfuscated class name. It hooks only when exactly one structurally matching
 * ()Z getter is found. If resolution is ambiguous or fails, it leaves TikTok unchanged.
 */
public final class VoiceCommentsHook implements IXposedHookLoadPackage {
    private static final String TAG = "HushLSP-VoiceComments";
    private static final String PACKAGE = "com.zhiliaoapp.musically";
    private static final String KEY = "audio_comment_publish";
    private static final String PREF_KEY = "enable_voice_comments";
    private static final String PREF_FILE = "io.hushlsp_preferences";
    private static volatile XSharedPreferences preferences;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!PACKAGE.equals(lp.packageName)) return;
        try {
            Application app = (Application) XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("android.app.ActivityThread", lp.classLoader),
                    "currentApplication");
            if (app == null) {
                log("Application not ready; voice-comment hook skipped safely");
                return;
            }
            PackageInfo pi = app.getPackageManager().getPackageInfo(PACKAGE, 0);
            if (pi.versionName == null || !pi.versionName.startsWith("48.0.4")) {
                log("Unsupported TikTok version " + pi.versionName + "; expected 48.0.4.x");
                return;
            }
            preferences = new XSharedPreferences("io.hushlsp", PREF_FILE);
            preferences.makeWorldReadable();
            Method target = resolveGate(new File(lp.appInfo.sourceDir), lp.classLoader);
            if (target == null) {
                log("Could not uniquely resolve audio_comment_publish lazy gate; no hook installed");
                return;
            }
            XposedBridge.hookMethod(target, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        XSharedPreferences p = preferences;
                        if (p == null) return;
                        p.reload();
                        if (p.getBoolean(PREF_KEY, false)) param.setResult(Boolean.TRUE);
                    } catch (Throwable t) {
                        log("Preference read failed; preserving TikTok's original gate: " + t);
                    }
                }
            });
            log("Hook installed: " + target.getDeclaringClass().getName() + "#" + target.getName());
        } catch (Throwable t) {
            log("Voice-comment setup failed safely: " + Log.getStackTraceString(t));
        }
    }

    private static Method resolveGate(File apk, ClassLoader loader) throws Exception {
        MultiDexContainer container = DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        Map<String, ClassDef> classes = new HashMap<>();
        for (Object entryName : container.getDexEntryNames()) {
            MultiDexContainer.DexEntry entry = container.getEntry((String) entryName);
            if (entry == null) continue;
            DexFile dex = entry.getDexFile();
            for (ClassDef c : dex.getClasses()) classes.put(c.getType(), c);
        }

        Set<String> candidates = new HashSet<>();
        for (ClassDef owner : classes.values()) {
            MethodImplementation clinit = null;
            for (com.android.tools.smali.dexlib2.iface.Method m : owner.getMethods()) {
                if ("<clinit>".equals(m.getName())) { clinit = m.getImplementation(); break; }
            }
            if (clinit == null) continue;
            boolean keyInOwnerInitializer = hasString(clinit, KEY);
            if (keyInOwnerInitializer) candidates.add(owner.getType());

            // Kotlin lambda class created by this class initializer; the key may live in its
            // generated no-argument invoke body rather than in <clinit> itself.
            for (Instruction ins : clinit.getInstructions()) {
                if (!(ins instanceof ReferenceInstruction)) continue;
                if (!"NEW_INSTANCE".equals(ins.getOpcode().name())) continue;
                Object ref = ((ReferenceInstruction) ins).getReference();
                if (!(ref instanceof TypeReference)) continue;
                ClassDef lambda = classes.get(((TypeReference) ref).getType());
                if (lambda == null) continue;
                for (com.android.tools.smali.dexlib2.iface.Method lm : lambda.getMethods()) {
                    if (!"<init>".equals(lm.getName()) && lm.getParameterTypes().isEmpty()
                            && lm.getImplementation() != null && hasString(lm.getImplementation(), KEY)) {
                        candidates.add(lambda.getType());
                        break;
                    }
                }
            }
        }

        List<Method> matches = new ArrayList<>();
        for (String descriptor : candidates) {
            ClassDef c = classes.get(descriptor);
            if (c == null) continue;
            Class<?> runtimeClass;
            try { runtimeClass = Class.forName(descriptor.substring(1, descriptor.length()-1).replace('/', '.'), false, loader); }
            catch (Throwable ignored) { continue; }
            for (com.android.tools.smali.dexlib2.iface.Method dm : c.getMethods()) {
                if (!dm.getParameterTypes().isEmpty() || !"Z".equals(dm.getReturnType())
                        || dm.getImplementation() == null || !isLazyAbRead(dm.getImplementation())) continue;
                for (Method rm : runtimeClass.getDeclaredMethods()) {
                    if (rm.getName().equals(dm.getName()) && rm.getParameterTypes().length == 0
                            && rm.getReturnType() == boolean.class) {
                        rm.setAccessible(true);
                        matches.add(rm);
                    }
                }
            }
        }
        if (matches.size() != 1) {
            log("Gate resolver found " + matches.size() + " candidate methods from " + candidates.size() + " candidate classes");
            return null;
        }
        return matches.get(0);
    }

    private static boolean hasString(MethodImplementation impl, String wanted) {
        for (Instruction ins : impl.getInstructions()) {
            if (ins instanceof ReferenceInstruction) {
                Object ref = ((ReferenceInstruction) ins).getReference();
                if (ref instanceof StringReference && wanted.equals(((StringReference) ref).getString())) return true;
            }
        }
        return false;
    }

    private static boolean isLazyAbRead(MethodImplementation impl) {
        boolean readsLazyValue = false, unwrapsNumber = false;
        for (Instruction ins : impl.getInstructions()) {
            if (!(ins instanceof ReferenceInstruction)) continue;
            Object ref = ((ReferenceInstruction) ins).getReference();
            if (!(ref instanceof MethodReference)) continue;
            MethodReference mr = (MethodReference) ref;
            if ("getValue".equals(mr.getName()) && "Ljava/lang/Object;".equals(mr.getReturnType())
                    && mr.getParameterTypes().isEmpty()) readsLazyValue = true;
            if ("Ljava/lang/Number;".equals(mr.getDefiningClass()) && "intValue".equals(mr.getName())
                    && "I".equals(mr.getReturnType())) unwrapsNumber = true;
        }
        return readsLazyValue && unwrapsNumber;
    }

    private static void log(String message) {
        XposedBridge.log(TAG + ": " + message);
    }
}
