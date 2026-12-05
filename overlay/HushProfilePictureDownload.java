package io.hushlsp;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.View;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XSharedPreferences;

/** Runtime port of HushFeed Advanced downloads: profile-avatar long press. */
public final class HushProfilePictureDownload {
    private static final String PREFS="io.hushlsp_preferences";
    private static final String USER="com.ss.android.ugc.aweme.profile.model.User";
    private static volatile Context app;
    private static final ExecutorService QUEUE=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"HushLSP-AvatarSave");t.setDaemon(true);return t;});
    private HushProfilePictureDownload(){}
    public static void init(Context context){if(context!=null)app=context.getApplicationContext();}

    private static boolean enabled(){
        try{XSharedPreferences p=new XSharedPreferences("io.hushlsp",PREFS);p.reload();return p.getBoolean("hush_download_save_profile_picture",false);}
        catch(Throwable ignored){return false;}
    }

    /** Returns true only when this gesture was positively identified and accepted for saving. */
    public static boolean onLongPress(Object listener, View anchor){
        if(!enabled()||listener==null||anchor==null||anchor.getContext()==null)return false;
        try{
            Object user=findUser(listener);
            if(user==null){HushHookStatus.report("profile_avatar","NO_MATCH","Could not resolve a unique User object from the avatar listener");return false;}
            String[] accessors={"getAvatarLarger","getAvatarMedium","getAvatar300","getAvatar168","getAvatarThumb"};
            String image=null;
            for(String accessor:accessors){
                Object model=callNoArg(user,accessor);
                image=firstUrl(model);
                if(image!=null)break;
            }
            if(image==null){HushHookStatus.report("profile_avatar","NO_MATCH","Profile User had no readable avatar URL");return false;}
            String handle=stringValue(user,"getUniqueId");
            if(handle==null||handle.trim().isEmpty())handle=stringValue(user,"getNickname");
            final String fileBase=safeName(handle==null?"profile":handle);
            final String imageUrl=image;
            final Context context=anchor.getContext().getApplicationContext();
            QUEUE.execute(()->download(context,imageUrl,fileBase));
            HushHookStatus.report("profile_avatar","INVOKED","Profile avatar long-press resolved and queued");
            return true;
        }catch(Throwable error){
            XposedBridge.log("HushLSP avatar save declined: "+error);
            HushHookStatus.report("profile_avatar","FAILED",String.valueOf(error));
            return false;
        }
    }

    private static Object findUser(Object root) throws Exception{
        Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        java.util.ArrayDeque<Object> todo=new java.util.ArrayDeque<>();todo.add(root);
        int depth=0;
        while(!todo.isEmpty()&&depth++<128){
            Object value=todo.removeFirst();if(value==null||!seen.add(value))continue;
            if(USER.equals(value.getClass().getName())||hasUserGetter(value.getClass()))return USER.equals(value.getClass().getName())?value:invokeUserGetter(value);
            if(value instanceof View||value instanceof Class||value instanceof ClassLoader)continue;
            String n=value.getClass().getName();
            if(!(n.startsWith("X.")||n.startsWith("com.ss.")||n.startsWith("com.bytedance.")))continue;
            for(Class<?> type=value.getClass();type!=null&&type!=Object.class;type=type.getSuperclass()){
                for(Field field:type.getDeclaredFields()){
                    if(Modifier.isStatic(field.getModifiers())||field.getType().isPrimitive())continue;
                    try{field.setAccessible(true);Object child=field.get(value);if(child!=null&&!seen.contains(child)&&todo.size()<80)todo.addLast(child);}
                    catch(Throwable ignored){}
                }
            }
        }
        return null;
    }
    private static boolean hasUserGetter(Class<?> type){
        for(Method m:type.getDeclaredMethods())if(m.getParameterTypes().length==0&&!Modifier.isStatic(m.getModifiers())&&USER.equals(m.getReturnType().getName())&&!m.isSynthetic())return true;
        return false;
    }
    private static Object invokeUserGetter(Object owner)throws Exception{
        for(Class<?> type=owner.getClass();type!=null&&type!=Object.class;type=type.getSuperclass()){
            Method found=null;int count=0;
            for(Method m:type.getDeclaredMethods())if(m.getParameterTypes().length==0&&!Modifier.isStatic(m.getModifiers())&&USER.equals(m.getReturnType().getName())&&!m.isSynthetic()){found=m;count++;}
            if(count==0)continue;if(count!=1)return null;found.setAccessible(true);return found.invoke(owner);
        }
        return null;
    }
    private static Object callNoArg(Object target,String name){
        if(target==null)return null;
        for(Class<?> type=target.getClass();type!=null&&type!=Object.class;type=type.getSuperclass())try{
            Method m=type.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(target);
        }catch(Throwable ignored){}
        return null;
    }
    private static String stringValue(Object target,String getter){Object v=callNoArg(target,getter);return v==null?null:String.valueOf(v);}
    private static String firstUrl(Object model){
        if(model==null)return null;
        Object raw=callNoArg(model,"getUrlList");
        if(raw instanceof Iterable)for(Object item:(Iterable<?>)raw)if(item!=null){String s=String.valueOf(item);if(s.startsWith("https://"))return s;}
        Object uri=callNoArg(model,"getUri");if(uri!=null){String s=String.valueOf(uri);if(s.startsWith("https://"))return s;}
        return null;
    }
    private static String safeName(String s){
        String out=s==null?"profile":s.replaceAll("[^A-Za-z0-9._-]","_").replaceAll("_+","_");
        if(out.length()>64)out=out.substring(0,64);return out.isEmpty()?"profile":out;
    }
    private static void download(Context context,String url,String base){
        Uri row=null;boolean complete=false;
        try{
            String ext=url.toLowerCase(java.util.Locale.ROOT).contains(".png")?"png":"jpg";
            String mime="png".equals(ext)?"image/png":"image/jpeg";
            ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.DISPLAY_NAME,base+"_profile."+ext);values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
            if(Build.VERSION.SDK_INT>=29){values.put(MediaStore.MediaColumns.RELATIVE_PATH,"Pictures/TikTok");values.put(MediaStore.MediaColumns.IS_PENDING,1);}
            Uri collection=Build.VERSION.SDK_INT>=29?MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY):MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            row=context.getContentResolver().insert(collection,values);if(row==null)throw new IllegalStateException("MediaStore insert failed");
            HttpURLConnection connection=(HttpURLConnection)new URL(url).openConnection();connection.setConnectTimeout(15000);connection.setReadTimeout(30000);connection.setInstanceFollowRedirects(true);connection.setRequestProperty("User-Agent","TikTok");
            try{
                int code=connection.getResponseCode();if(code<200||code>=300)throw new java.io.IOException("HTTP "+code);
                try(InputStream in=connection.getInputStream();OutputStream out=context.getContentResolver().openOutputStream(row,"w")){
                    if(out==null)throw new java.io.IOException("MediaStore stream unavailable");
                    byte[] buffer=new byte[32768];int n;long total=0;
                    while((n=in.read(buffer))!=-1){total+=n;if(total>50L*1024L*1024L)throw new java.io.IOException("Avatar exceeds 50 MB");out.write(buffer,0,n);}
                    if(total==0)throw new java.io.IOException("Empty avatar");out.flush();
                }
            }finally{connection.disconnect();}
            if(Build.VERSION.SDK_INT>=29){ContentValues publish=new ContentValues();publish.put(MediaStore.MediaColumns.IS_PENDING,0);context.getContentResolver().update(row,publish,null,null);}
            complete=true;HushHookStatus.report("profile_avatar","SAVED","Profile picture saved to Pictures/TikTok");
        }catch(Throwable error){XposedBridge.log("HushLSP profile picture download failed: "+error);HushHookStatus.report("profile_avatar","FAILED",String.valueOf(error));}
        finally{if(!complete&&row!=null)try{context.getContentResolver().delete(row,null,null);}catch(Throwable ignored){}}
    }
}
