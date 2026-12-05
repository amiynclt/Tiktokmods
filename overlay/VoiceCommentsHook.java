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
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction31t;
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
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
            boolean keyInOwnerInitializer = hasString(clinit, KEY)
                    || readsKeyThroughFactory(clinit, classes);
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


    // Mirrors HushFeed's LazyAbGate resolver for R8-merged Kotlin lambda groups.
    private static boolean readsKeyThroughFactory(MethodImplementation impl, Map<String, ClassDef> classes) {
        List<? extends Instruction> insns = new ArrayList<>();
        for (Instruction i : impl.getInstructions()) insns.add(i);
        for (int i=0;i<insns.size();i++) {
            Instruction ins=insns.get(i);
            if (!(ins instanceof ReferenceInstruction)) continue;
            if (!"INVOKE_STATIC".equals(ins.getOpcode().name()) && !"INVOKE_STATIC_RANGE".equals(ins.getOpcode().name())) continue;
            Object ref=((ReferenceInstruction)ins).getReference();
            if (!(ref instanceof MethodReference)) continue;
            MethodReference factory=(MethodReference)ref;
            if (!"get$arr$".equals(factory.getName())) continue;
            Integer number=constantBefore(insns,i,invokeArgumentRegister(ins));
            if(number==null) continue;
            ClassDef group=classes.get(factory.getDefiningClass());
            if(group==null) continue;
            for(com.android.tools.smali.dexlib2.iface.Method entry:group.getMethods()) {
                if(!dispatchesOnIndex(entry)) continue;
                com.android.tools.smali.dexlib2.iface.Method body=dispatchBody(group,entry,number,classes,0);
                if(body!=null && body.getImplementation()!=null && hasString(body.getImplementation(),KEY)) return true;
            }
        }
        return false;
    }

    private static int invokeArgumentRegister(Instruction ins) {
        if(ins instanceof FiveRegisterInstruction) return ((FiveRegisterInstruction)ins).getRegisterC();
        if(ins instanceof RegisterRangeInstruction) return ((RegisterRangeInstruction)ins).getStartRegister();
        return -1;
    }

    private static Integer constantBefore(List<? extends Instruction> insns,int at,int register) {
        if(register<0) return null;
        for(int i=at-1;i>=Math.max(0,at-4);i--) {
            Instruction in=insns.get(i);
            if(in instanceof WideLiteralInstruction && in.getOpcode().name().startsWith("CONST")
                    && in instanceof OneRegisterInstruction && ((OneRegisterInstruction)in).getRegisterA()==register)
                return (int)((WideLiteralInstruction)in).getWideLiteral();
            String op=in.getOpcode().name();
            if(("MOVE".equals(op)||"MOVE_FROM16".equals(op)||"MOVE_16".equals(op)) && in instanceof TwoRegisterInstruction) {
                TwoRegisterInstruction mv=(TwoRegisterInstruction)in;
                if(mv.getRegisterA()==register) {
                    for(int j=i-1;j>=Math.max(0,i-4);j--) {
                        Instruction prior=insns.get(j);
                        if(prior instanceof WideLiteralInstruction && prior.getOpcode().name().startsWith("CONST")
                                && prior instanceof OneRegisterInstruction && ((OneRegisterInstruction)prior).getRegisterA()==mv.getRegisterB())
                            return (int)((WideLiteralInstruction)prior).getWideLiteral();
                    }
                }
            }
        }
        return null;
    }

    private static boolean dispatchesOnIndex(com.android.tools.smali.dexlib2.iface.Method method) {
        if(method.getImplementation()==null) return false;
        List<? extends Instruction> list=new ArrayList<>();
        for(Instruction i:method.getImplementation().getInstructions()) list.add(i);
        if(list.size()<2 || !"IGET".equals(list.get(0).getOpcode().name())) return false;
        Instruction first=list.get(0), second=list.get(1);
        if(!(first instanceof ReferenceInstruction) || !(first instanceof TwoRegisterInstruction) || !(second instanceof OneRegisterInstruction)) return false;
        Object ref=((ReferenceInstruction)first).getReference();
        if(!(ref instanceof FieldReference)) return false;
        FieldReference field=(FieldReference)ref;
        String op=second.getOpcode().name();
        return field.getDefiningClass().equals(method.getDefiningClass()) && "$t".equals(field.getName())
                && "I".equals(field.getType()) && ("PACKED_SWITCH".equals(op)||"SPARSE_SWITCH".equals(op))
                && ((TwoRegisterInstruction)first).getRegisterA()==((OneRegisterInstruction)second).getRegisterA();
    }

    private static com.android.tools.smali.dexlib2.iface.Method dispatchBody(ClassDef group,
            com.android.tools.smali.dexlib2.iface.Method entry,int number,Map<String,ClassDef> classes,int depth) {
        if(depth>=8 || !dispatchesOnIndex(entry) || entry.getImplementation()==null) return null;
        List<? extends Instruction> insns=new ArrayList<>();
        for(Instruction i:entry.getImplementation().getInstructions()) insns.add(i);
        int[] addresses=new int[insns.size()]; int address=0;
        for(int i=0;i<insns.size();i++){addresses[i]=address;address+=insns.get(i).getCodeUnits();}
        Instruction switchIns=insns.get(1);
        if(!(switchIns instanceof Instruction31t)) return null;
        int payloadAddress=addresses[1]+((Instruction31t)switchIns).getCodeOffset();
        int payloadIndex=-1;
        for(int i=0;i<addresses.length;i++) if(addresses[i]==payloadAddress){payloadIndex=i;break;}
        if(payloadIndex<0 || !(insns.get(payloadIndex) instanceof SwitchPayload)) return null;
        SwitchPayload payload=(SwitchPayload)insns.get(payloadIndex);
        Integer targetAddress=null;
        for(com.android.tools.smali.dexlib2.iface.instruction.SwitchElement e:payload.getSwitchElements())
            if(e.getKey()==number){targetAddress=addresses[1]+e.getOffset();break;}
        if(targetAddress==null) return null;
        int target=-1;for(int i=0;i<addresses.length;i++)if(addresses[i]==targetAddress){target=i;break;}
        if(target<0) return null;
        for(int i=target;i<Math.min(insns.size(),target+4);i++) {
            Instruction call=insns.get(i);
            if(!(call instanceof ReferenceInstruction)) continue;
            if(!"INVOKE_STATIC".equals(call.getOpcode().name()) && !"INVOKE_STATIC_RANGE".equals(call.getOpcode().name())) continue;
            Object r=((ReferenceInstruction)call).getReference();if(!(r instanceof MethodReference))continue;
            MethodReference mr=(MethodReference)r;if(!group.getType().equals(mr.getDefiningClass()))continue;
            for(com.android.tools.smali.dexlib2.iface.Method candidate:group.getMethods()) {
                if(candidate.getName().equals(mr.getName()) && candidate.getReturnType().equals(mr.getReturnType())
                        && candidate.getParameterTypes().toString().equals(mr.getParameterTypes().toString())) {
                    if(dispatchesOnIndex(candidate)) return dispatchBody(group,candidate,number,classes,depth+1);
                    return candidate;
                }
            }
        }
        return null;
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
