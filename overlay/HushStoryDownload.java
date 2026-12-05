package io.hushlsp;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Toast;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Minimal runtime story saver for video stories; original TikTok APK remains untouched. */
public final class HushStoryDownload {
    private static final String PREFS = "io.hushlsp_preferences";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Map<Object, Object> STORIES = Collections.synchronizedMap(new WeakHashMap<Object, Object>());
    private static final Map<View, WeakReference<Object>> OWNERS = Collections.synchronizedMap(new WeakHashMap<View, WeakReference<Object>>());
    private static volatile Context app;
    private HushStoryDownload() {}

    public static void init(Context context) { app = context.getApplicationContext(); }

    private static boolean enabled() {
        try { XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREFS); p.reload(); return p.getBoolean("hush_download_save_story", false); }
        catch (Throwable ignored) { return false; }
    }

    public static void recordStory(Object component, int position, Object aweme) {
        if (component != null && aweme != null) STORIES.put(component, aweme);
    }

    public static void attachPlayArea(Object component, View view) {
        if (component == null || view == null) return;
        if (!enabled()) return;
        OWNERS.put(view, new WeakReference<Object>(component));
        view.setOnLongClickListener(anchor -> {
            if (!enabled()) return false;
            Object model = STORIES.get(component);
            if (model == null) { Toast.makeText(anchor.getContext(), "Reopen the story and try again", Toast.LENGTH_SHORT).show(); return true; }
            save(model, anchor.getContext());
            return true;
        });
    }

    public static void save(Object aweme, Context context) {
        if (aweme == null || context == null) return;
        final String id = string(invoke(aweme, "getAid"));
        Object video = invoke(aweme, "getVideo");
        List<String> urls = urls(invoke(video, "getDownloadNoWatermarkAddr"));
        if (urls.isEmpty()) urls = urls(invoke(video, "getPlayAddr"));
        if (urls.isEmpty()) urls = urls(invoke(video, "getDownloadAddr"));
        if (urls.isEmpty()) { Toast.makeText(context, "This story has no downloadable video address", Toast.LENGTH_LONG).show(); return; }
        final String source = urls.get(0);
        final String creator = string(invoke(invoke(aweme, "getAuthor"), "getUniqueId"));
        final String file = clean(creator.isEmpty() ? "story" : creator) + "_" + clean(id.isEmpty() ? String.valueOf(System.currentTimeMillis()) : id) + "_story.mp4";
        final Context target = context.getApplicationContext();
        WORK.execute(() -> {
            Uri row = null; boolean complete = false; HttpURLConnection connection = null;
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, file);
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
                connection.setConnectTimeout(15000); connection.setReadTimeout(45000);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0");
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw new java.io.IOException("HTTP " + status);
                try (InputStream in = connection.getInputStream();
                     OutputStream out = target.getContentResolver().openOutputStream(row, "w")) {
                    if (out == null) throw new java.io.IOException("No output stream");
                    byte[] buffer = new byte[32768]; int n; long total = 0;
                    while ((n = in.read(buffer)) != -1) {
                        total += n; if (total > 500L * 1024L * 1024L) throw new java.io.IOException("Story exceeds 500 MB limit");
                        out.write(buffer, 0, n);
                    }
                    if (total == 0) throw new java.io.IOException("Empty story response");
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues publish = new ContentValues(); publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    target.getContentResolver().update(row, publish, null, null);
                }
                complete = true;
                Toast.makeText(target, "Story saved to DCIM/TikTok", Toast.LENGTH_LONG).show();
            } catch (Throwable error) {
                XposedBridge.log("HushLSP story save failed: " + error);
                Toast.makeText(target, "Story could not be saved", Toast.LENGTH_LONG).show();
            } finally {
                if (connection != null) connection.disconnect();
                if (!complete && row != null) try { target.getContentResolver().delete(row, null, null); } catch (Throwable ignored) {}
            }
        });
    }

    private static Object invoke(Object target, String name) {
        if (target == null) return null;
        try { Method m = target.getClass().getMethod(name); m.setAccessible(true); return m.invoke(target); }
        catch (Throwable ignored) { return null; }
    }
    private static List<String> urls(Object model) {
        List<String> out = new ArrayList<>();
        Object raw = invoke(model, "getUrlList");
        if (raw instanceof Iterable) for (Object item : (Iterable<?>) raw)
            if (item instanceof String && (((String)item).startsWith("https://") || ((String)item).startsWith("http://"))) out.add((String)item);
        return out;
    }
    private static String string(Object o) { return o == null ? "" : String.valueOf(o); }
    private static String clean(String s) { return s.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_+|_+$", ""); }
}