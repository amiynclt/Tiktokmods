package io.hushlsp;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewParent;
import android.widget.Toast;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runtime story-save port.
 *
 * The important part of HushFeed's story binding contract is that the outer play-area can bind
 * neighbouring stories before the visible child receives its long press. Resolve the story from
 * TikTok's own LongPressMonitorAbility -> VideoItemParams chain first; use the play-area binding
 * only as a conservative fallback.
 */
public final class HushStoryDownload {
    private static final String PREFS = "io.hushlsp_preferences";
    private static final String MONITOR_ABILITY =
            "com.ss.android.ugc.aweme.feed.collection.sub.ability.LongPressMonitorAbility";
    private static final String CELL_PARAMS = "com.ss.android.ugc.aweme.feed.model.VideoItemParams";
    private static final int PARAMS_DEPTH = 2;

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Map<Object,Object> STORIES = new WeakHashMap<Object,Object>();
    private static final Map<View, java.lang.ref.WeakReference<Object>> OWNERS =
            Collections.synchronizedMap(new WeakHashMap<View, java.lang.ref.WeakReference<Object>>());
    private static final Map<View,Boolean> TAKEN =
            Collections.synchronizedMap(new WeakHashMap<View,Boolean>());
    // Keep TikTok's own long-click callback so disabling this feature restores it.
    private static final Map<View, View.OnLongClickListener> ORIGINAL_LISTENERS =
            Collections.synchronizedMap(new WeakHashMap<View, View.OnLongClickListener>());
    private static volatile Context app;

    private HushStoryDownload() {}
    public static void init(Context c) { if (c != null) app = c.getApplicationContext(); }

    private static boolean enabled() {
        try {
            XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREFS);
            p.reload();
            return p.getBoolean("hush_download_save_story", false);
        } catch (Throwable ignored) { return false; }
    }

    public static void recordStory(Object component, int position, Object aweme) {
        if (component == null || aweme == null) return;
        synchronized (STORIES) { STORIES.put(component, aweme); }
    }

    public static void attachPlayArea(Object component, View view) {
        if (component == null || view == null) return;
        try {
            if (!enabled()) {
                if (TAKEN.remove(view) != null) {
                    View.OnLongClickListener original = ORIGINAL_LISTENERS.remove(view);
                    view.setOnLongClickListener(original);
                }
                OWNERS.remove(view);
                return;
            }
            OWNERS.put(view, new java.lang.ref.WeakReference<Object>(component));
            if (Boolean.TRUE.equals(TAKEN.get(view))) return;
            ORIGINAL_LISTENERS.put(view, getExistingLongClickListener(view));
            TAKEN.put(view, Boolean.TRUE);
            view.setOnLongClickListener(anchor -> {
                if (!enabled()) return callOriginal(anchor);
                Object model = heldStory(anchor);
                if (model == null) model = storyFor(anchor);
                if (model == null) {
                    Toast.makeText(anchor.getContext(),
                            "Could not identify this story. Let TikTok handle the hold.",
                            Toast.LENGTH_SHORT).show();
                    return callOriginal(anchor);
                }
                save(model, anchor.getContext());
                return true;
            });
            HushHookStatus.report("story_save", "ARMED",
                    "HushFeed story long-press listener attached with native story-owner lookup");
        } catch (Throwable error) {
            XposedBridge.log("HushLSP story listener attach failed: " + error);
            HushHookStatus.report("story_save", "FAILED", String.valueOf(error));
        }
    }

    private static View.OnLongClickListener getExistingLongClickListener(View view) {
        try {
            Method method = View.class.getDeclaredMethod("getListenerInfo");
            method.setAccessible(true);
            Object info = method.invoke(view);
            if (info == null) return null;
            Field field = info.getClass().getDeclaredField("mOnLongClickListener");
            field.setAccessible(true);
            Object listener = field.get(info);
            return listener instanceof View.OnLongClickListener
                    ? (View.OnLongClickListener) listener : null;
        } catch (Throwable error) {
            XposedBridge.log("HushLSP could not read TikTok's original story long-click listener: " + error);
            return null;
        }
    }

    private static boolean callOriginal(View view) {
        View.OnLongClickListener original = ORIGINAL_LISTENERS.get(view);
        if (original == null) return false;
        try { return original.onLongClick(view); }
        catch (Throwable error) {
            XposedBridge.log("HushLSP original story long-click callback failed: " + error);
            return false;
        }
    }

    /** Resolve the item the pressed story cell is actually showing, not the last page prebound. */
    private static Object heldStory(View view) {
        Object monitor = null;
        for (Object value : fieldValues(view)) {
            if (implementsNamed(value.getClass(), MONITOR_ABILITY)) {
                monitor = value;
                break;
            }
        }
        if (monitor == null) return null;
        Object params = boundParams(monitor);
        return params == null ? null : invoke(params, "getAweme");
    }

    private static Object boundParams(Object monitor) {
        Set<Object> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<Object,Boolean>());
        seen.add(monitor);
        List<Object> level = Collections.singletonList(monitor);
        for (int depth = 0; depth < PARAMS_DEPTH && !level.isEmpty(); depth++) {
            List<Object> next = new ArrayList<Object>();
            Object found = null;
            Object story = null;
            for (Object holder : level) {
                for (Object value : fieldValues(holder)) {
                    if (!seen.add(value)) continue;
                    if (CELL_PARAMS.equals(value.getClass().getName())) {
                        Object aweme = invoke(value, "getAweme");
                        if (found != null && aweme != story) return null;
                        found = value;
                        story = aweme;
                    } else if (isTikTokObject(value)) {
                        next.add(value);
                    }
                }
            }
            if (found != null) return found;
            level = next;
        }
        return null;
    }

    private static List<Object> fieldValues(Object target) {
        List<Object> values = new ArrayList<Object>();
        if (target == null) return values;
        for (Class<?> type = target.getClass(); type != null && !platformClass(type); type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(target);
                    if (value != null) values.add(value);
                } catch (Throwable ignored) {}
            }
        }
        return values;
    }

    private static boolean implementsNamed(Class<?> type, String wanted) {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            for (Class<?> iface : at.getInterfaces()) if (wanted.equals(iface.getName())) return true;
        }
        return false;
    }

    private static boolean isTikTokObject(Object value) {
        if (value == null || value instanceof View || value.getClass().isArray()) return false;
        String name = value.getClass().getName();
        return name.startsWith("X.") || name.startsWith("com.ss.") || name.startsWith("com.bytedance.");
    }

    private static boolean platformClass(Class<?> type) {
        String name = type.getName();
        return name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("java.") || name.startsWith("kotlin.");
    }

    private static Object storyFor(View view) {
        Object component = null;
        for (View at = view; at != null; ) {
            java.lang.ref.WeakReference<Object> owner = OWNERS.get(at);
            if (owner != null && owner.get() != null) { component = owner.get(); break; }
            ViewParent parent = at.getParent();
            at = parent instanceof View ? (View) parent : null;
        }
        if (component == null) return null;
        synchronized (STORIES) { return STORIES.get(component); }
    }

    public static void save(Object aweme, Context context) {
        if (aweme == null || context == null) return;
        // HushFeed treats a story photo post as a photo save, not as a missing-video error.
        if (invoke(aweme, "getPhotoModeImageInfo") != null) {
            if (HushPhotoDownload.saveStoryPhotos(aweme)) return;
            Toast.makeText(context, "This story's photos could not be queued for saving",
                    Toast.LENGTH_LONG).show();
            HushHookStatus.report("story_save", "FAILED", "Story photo save could not be queued");
            return;
        }
        Object video = invoke(aweme, "getVideo");
        List<String> addresses = new ArrayList<String>();
        addUrls(addresses, invoke(video, "getDownloadNoWatermarkAddr"));
        addUrls(addresses, invoke(video, "getPlayAddr"));
        addUrls(addresses, invoke(video, "getDownloadAddr"));
        if (addresses.isEmpty()) {
            Toast.makeText(context, "This story has no downloadable video address", Toast.LENGTH_LONG).show();
            return;
        }
        String id = value(invoke(aweme, "getAid"));
        String creator = value(invoke(invoke(aweme, "getAuthor"), "getUniqueId"));
        String name = clean(creator.isEmpty() ? "story" : creator) + "_"
                + clean(id.isEmpty() ? Long.toString(System.currentTimeMillis()) : id) + "_story.mp4";
        final Context target = context.getApplicationContext();
        final List<String> sources = new ArrayList<String>(addresses);
        WORK.execute(() -> saveFromSources(target, name, sources));
    }

    private static void saveFromSources(Context target, String name, List<String> sources) {
        for (String source : sources) {
            Uri row = null;
            HttpURLConnection connection = null;
            boolean complete = false;
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
                if (Build.VERSION.SDK_INT >= 29) {
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/TikTok/");
                    values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                }
                Uri collection = Build.VERSION.SDK_INT >= 29
                        ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                row = target.getContentResolver().insert(collection, values);
                if (row == null) throw new IllegalStateException("MediaStore refused story file");
                connection = (HttpURLConnection) new URL(source).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(45000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0");
                connection.setRequestProperty("Accept", "*/*");
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw new java.io.IOException("HTTP " + status);
                try (InputStream in = connection.getInputStream();
                     OutputStream out = target.getContentResolver().openOutputStream(row, "w")) {
                    if (out == null) throw new java.io.IOException("No output stream");
                    byte[] buffer = new byte[32768];
                    int n;
                    long total = 0;
                    while ((n = in.read(buffer)) != -1) {
                        total += n;
                        if (total > 500L * 1024L * 1024L) throw new java.io.IOException("Story exceeds 500 MB");
                        out.write(buffer, 0, n);
                    }
                    if (total == 0) throw new java.io.IOException("Empty story response");
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues publish = new ContentValues();
                    publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    target.getContentResolver().update(row, publish, null, null);
                }
                complete = true;
                Toast.makeText(target, "Story saved to DCIM/TikTok", Toast.LENGTH_LONG).show();
                HushHookStatus.report("story_save", "SAVED", "Story media written to DCIM/TikTok");
                return;
            } catch (Throwable error) {
                XposedBridge.log("HushLSP story source failed: " + error);
            } finally {
                if (connection != null) connection.disconnect();
                if (!complete && row != null) {
                    try { target.getContentResolver().delete(row, null, null); }
                    catch (Throwable ignored) {}
                }
            }
        }
        Toast.makeText(target, "Story could not be saved. TikTok did not provide a usable source.", Toast.LENGTH_LONG).show();
        HushHookStatus.report("story_save", "FAILED", "All available TikTok story video sources failed");
    }

    private static void addUrls(List<String> out, Object model) {
        Object raw = invoke(model, "getUrlList");
        if (raw instanceof Iterable) {
            for (Object item : (Iterable<?>) raw) {
                if (!(item instanceof String)) continue;
                String url = (String) item;
                if ((url.startsWith("https://") || url.startsWith("http://")) && !out.contains(url)) out.add(url);
            }
        }
    }

    private static Object invoke(Object object, String name) {
        if (object == null) return null;
        try {
            Method method = object.getClass().getMethod(name);
            method.setAccessible(true);
            return method.invoke(object);
        } catch (Throwable ignored) { return null; }
    }

    private static String value(Object object) { return object == null ? "" : String.valueOf(object); }
    private static String clean(String value) {
        return value.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_+|_+$", "");
    }
}
