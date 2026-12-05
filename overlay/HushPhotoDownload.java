package io.hushlsp;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XSharedPreferences;

/**
 * Runtime equivalent for TikTok's photo-save job. It only takes ordinary still-photo jobs;
 * live-photo/video jobs and unrecognized models remain native.
 */
public final class HushPhotoDownload {
    private static volatile Context app;
    private static final ExecutorService QUEUE = Executors.newSingleThreadExecutor();
    private static final String PREFS = "io.hushlsp_preferences";
    private HushPhotoDownload() {}

    public static void init(Context context) {
        if (context != null) app = context.getApplicationContext();
    }

    public static boolean startPhotoJob(Object aweme, Object indices, boolean livePhoto) {
        if (livePhoto || aweme == null || app == null || !enabled("hush_download_original_photos")) return false;
        try {
            Object info = property(aweme, "getPhotoModeImageInfo", "photoModeImageInfo");
            Object raw = property(info, "getImageList", "imageList");
            if (!(raw instanceof List)) return false;
            List<?> images = (List<?>) raw;
            List<Integer> chosen = new ArrayList<>();
            if (indices instanceof Set && !((Set<?>) indices).isEmpty()) {
                for (Object item : (Set<?>) indices) {
                    if (!(item instanceof Number)) return false;
                    int n = ((Number) item).intValue();
                    if (n < 0 || n >= images.size()) return false;
                    if (!chosen.contains(n)) chosen.add(n);
                }
            } else {
                for (int i = 0; i < images.size(); i++) chosen.add(i);
            }
            if (chosen.isEmpty()) return false;
            List<String> urls = new ArrayList<>();
            for (int index : chosen) {
                Object image = images.get(index);
                Object address = property(image, "getDisplayImageNoWatermark", "displayImageNoWatermark");
                String url = firstUrl(address);
                if (url == null) {
                    address = property(image, "getDisplayImage", "displayImage");
                    url = firstUrl(address);
                }
                if (url == null) return false; // leave the entire selection to TikTok
                urls.add(url);
            }
            final String aid = safe(property(aweme, "getAid", "aid"));
            final List<String> work = new ArrayList<>(urls);
            final String prefix = prefString("hush_download_photo_prefix", "");
            final boolean date = enabled("hush_download_photo_date");
            QUEUE.execute(() -> {
                for (int i = 0; i < work.size(); i++) {
                    try { saveOne(work.get(i), aid, chosen.get(i), prefix, date); }
                    catch (Throwable error) { XposedBridge.log("HushLSP original photo save failed: " + error); }
                }
            });
            return true;
        } catch (Throwable error) {
            XposedBridge.log("HushLSP original photo hook declined safely: " + error);
            return false;
        }
    }

    private static void saveOne(String url, String aid, int index, String prefix, boolean date) throws Exception {
        Context context = app;
        if (context == null) return;
        String stamp = date ? new SimpleDateFormat("yyyyMMdd_", Locale.US).format(new Date()) : "";
        String name = clean(prefix) + stamp + "tiktok_" + clean(aid) + "_" + (index + 1) + ".jpg";
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        if (Build.VERSION.SDK_INT >= 29) {
            String path = prefString("hush_download_photo_path", "DCIM/TikTok");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, safePath(path));
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        }
        Uri collection = Build.VERSION.SDK_INT >= 29
                ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Uri row = context.getContentResolver().insert(collection, values);
        if (row == null) throw new IllegalStateException("MediaStore refused image row");
        boolean complete = false;
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            try {
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
                try (InputStream in = connection.getInputStream();
                     OutputStream out = context.getContentResolver().openOutputStream(row, "w")) {
                    if (out == null) throw new java.io.IOException("MediaStore output stream unavailable");
                    byte[] buffer = new byte[32768];
                    int count;
                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    out.flush();
                }
            } finally { connection.disconnect(); }
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues publish = new ContentValues();
                publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
                context.getContentResolver().update(row, publish, null, null);
            }
            complete = true;
        } finally {
            if (!complete) context.getContentResolver().delete(row, null, null);
        }
    }

    private static Object property(Object object, String getter, String field) {
        if (object == null) return null;
        try { return object.getClass().getMethod(getter).invoke(object); } catch (Throwable ignored) {}
        for (Class<?> c = object.getClass(); c != null; c = c.getSuperclass()) {
            try { java.lang.reflect.Field f = c.getDeclaredField(field); f.setAccessible(true); return f.get(object); }
            catch (Throwable ignored) {}
        }
        return null;
    }
    private static String firstUrl(Object model) {
        Object list = property(model, "getUrlList", "urlList");
        if (!(list instanceof List)) return null;
        for (Object value : (List<?>) list) {
            if (value instanceof String) {
                String s = (String) value;
                if (s.startsWith("https://") || s.startsWith("http://")) return s;
            }
        }
        return null;
    }
    private static boolean enabled(String key) {
        try { XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREFS); p.reload(); return p.getBoolean(key, false); }
        catch (Throwable ignored) { return false; }
    }
    private static String prefString(String key, String fallback) {
        try { XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREFS); p.reload(); return p.getString(key, fallback); }
        catch (Throwable ignored) { return fallback; }
    }
    private static String safe(Object value) { return value == null ? "post" : clean(String.valueOf(value)); }
    private static String clean(String value) {
        if (value == null) return "";
        String s = value.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        return s.length() > 48 ? s.substring(0, 48) : s;
    }
    private static String safePath(String value) {
        if (value == null || value.trim().isEmpty() || value.startsWith("/") || value.contains("..") || value.contains("//"))
            return "DCIM/TikTok/";
        String path = value.trim().replace('\\', '/');
        if (!path.startsWith("DCIM/") && !path.equals("DCIM")) path = "DCIM/" + path;
        return path.endsWith("/") ? path : path + "/";
    }
}
