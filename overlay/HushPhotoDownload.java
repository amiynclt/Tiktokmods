package io.hushlsp;

import android.content.ContentValues;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.widget.Toast;
import org.json.JSONObject;
import org.json.JSONArray;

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
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XSharedPreferences;

/**
 * Runtime equivalent for TikTok's photo-save job. It only takes ordinary still-photo jobs;
 * live-photo/video jobs and unrecognized models remain native.
 */
public final class HushPhotoDownload {
    private static volatile Context app;
    private static final ThreadPoolExecutor QUEUE = new ThreadPoolExecutor(3, 3, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
    private static final String PREFS = "io.hushlsp_preferences";
    private HushPhotoDownload() {}

    public static void init(Context context) {
        if (context != null) app = context.getApplicationContext();
    }

    public static boolean startPhotoJob(Object aweme, Object indices, boolean livePhoto) {
        return startPhotoJob(aweme, indices, livePhoto, false);
    }

    /** Story saves own the gesture, so their photo save must not depend on the photo-post toggle. */
    public static boolean saveStoryPhotos(Object aweme) {
        return startPhotoJob(aweme, null, false, true);
    }

    /**
     * HushFeed's separate Photo Mode "Download video" interception. When the slideshow-video
     * option is not implemented/enabled, upstream falls back to saving the original photos.
     * Live Photo selections stay with TikTok so their video component is never discarded.
     */
    public static boolean startImageAsVideo(Object aweme) {
        if (aweme == null || !enabled("hush_download_original_photos")) return false;
        Object info = property(aweme, "getPhotoModeImageInfo", "photoModeImageInfo");
        Object raw = property(info, "getImageList", "imageList");
        if (!(raw instanceof List)) return false;
        if (anyChosenIsLive((List<?>) raw, null)) return false;
        return startPhotoJob(aweme, null, false, true);
    }

    private static boolean startPhotoJob(Object aweme, Object indices, boolean livePhoto, boolean force) {
        if (aweme == null || app == null
                || (!force && !enabled("hush_download_original_photos"))) return false;
        if (enabled("hush_download_unmetered_only") && !isUnmetered(app)) return false;
        if (Build.VERSION.SDK_INT < 29 && app.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        configureConcurrency();
        try {
            Object info = property(aweme, "getPhotoModeImageInfo", "photoModeImageInfo");
            Object raw = property(info, "getImageList", "imageList");
            if (!(raw instanceof List)) return false;
            List<?> images = (List<?>) raw;
            Set<?> selected = indices instanceof Set ? (Set<?>) indices : null;
            // TikTok sets this flag for its photo picker even when every selected item is a still.
            // Preserve native handling only when one of the actually selected items has a live video.
            if (livePhoto && anyChosenIsLive(images, selected)) return false;
            List<Integer> chosen = new ArrayList<>();
            for (int i = 0; i < images.size(); i++) {
                if (selected == null || containsIndex(selected, i)) chosen.add(i);
            }
            if (chosen.isEmpty()) return false;
            List<List<String>> urls = new ArrayList<>();
            for (int index : chosen) {
                Object image = images.get(index);
                List<String> candidates = allUrls(property(image, "getDisplayImageNoWatermark", "displayImageNoWatermark"));
                List<String> shown = allUrls(property(image, "getDisplayImage", "displayImage"));
                for (String candidate : shown) if (!candidates.contains(candidate)) candidates.add(candidate);
                orderPhotoUrls(candidates);
                if (candidates.isEmpty()) return false; // leave the entire selection to TikTok
                urls.add(candidates);
            }
            final String aid = safe(property(aweme, "getAid", "aid"));
            Object author = property(aweme, "getAuthor", "author");
            Object handle = property(author, "getUniqueId", "uniqueId");
            final String creator = safe(handle != null ? handle : property(author, "getNickname", "nickname"));
            Object created = property(aweme, "getCreateTime", "createTime");
            final long createdAtSeconds = created instanceof Number ? ((Number) created).longValue() : 0L;
            final boolean includeDate = enabled("hush_download_photo_date");
            final boolean exportDetailsJson = enabled("hush_download_details_json");
            final boolean exportDetailsText = enabled("hush_download_details");
            final String detailsJson = exportDetailsJson || exportDetailsText
                    ? buildDetailsJson(aweme, aid, creator, createdAtSeconds, images.size()) : null;
            final String photoPath = prefString("hush_download_photo_path", "DCIM/TikTok");
            final List<List<String>> work = new ArrayList<>(urls);
            final List<Integer> positions = new ArrayList<>(chosen);
            final String prefix = prefString("hush_download_photo_prefix", "");
            final String template = prefString("hush_download_photo_filename_template",
                    "{creator}_{video_id}_{index}");
            QUEUE.execute(() -> {
                int savedCount = 0;
                int failedCount = 0;
                for (int i = 0; i < work.size(); i++) {
                    boolean saved = false;
                    for (String candidate : work.get(i)) {
                        for (int attempt = 0; attempt < 2 && !saved; attempt++) {
                            try {
                                saveOne(candidate, aid, creator, positions.get(i), prefix, template, includeDate, createdAtSeconds);
                                saved = true;
                            } catch (Throwable error) {
                                XposedBridge.log("HushLSP photo source attempt " + (attempt + 1) + " failed: " + error);
                                if (attempt == 0) {
                                    try { Thread.sleep(500L); } catch (InterruptedException interrupted) {
                                        Thread.currentThread().interrupt(); break;
                                    }
                                }
                            }
                        }
                        if (saved) break;
                    }
                    if (saved) savedCount++;
                    else {
                        failedCount++;
                        XposedBridge.log("HushLSP: no available source for selected photo " + (positions.get(i) + 1));
                    }
                }
                if (savedCount > 0 && detailsJson != null) {
                    if (exportDetailsJson) try { saveDetailsJson(detailsJson, creator, aid, createdAtSeconds, photoPath); }
                    catch (Throwable error) { XposedBridge.log("HushLSP photo details JSON save failed: " + error); }
                    if (exportDetailsText) try { saveDetailsText(detailsJson, creator, aid, createdAtSeconds, photoPath); }
                    catch (Throwable error) { XposedBridge.log("HushLSP photo details text save failed: " + error); }
                }
                final int completed = savedCount;
                final int failed = failedCount;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    String message = completed == 0
                            ? "TikTok photos could not be saved"
                            : failed == 0 ? "Saved " + completed + " original photo(s) to " + photoPath
                            : "Saved " + completed + " photo(s); " + failed + " failed";
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show();
                });
                HushHookStatus.report("photo_save",
                        completed == 0 ? "FAILED" : failed == 0 ? "SAVED" : "PARTIAL",
                        "Original photo job finished: saved=" + completed + ", failed=" + failed);
            });
            return true;
        } catch (Throwable error) {
            XposedBridge.log("HushLSP original photo hook declined safely: " + error);
            return false;
        }
    }

    private static void configureConcurrency() {
        int count = 3;
        try {
            XSharedPreferences p = new XSharedPreferences("io.hushlsp", PREFS);
            p.reload();
            count = Math.max(1, Math.min(5, p.getInt("hush_download_saves_at_once", 3)));
        } catch (Throwable ignored) {}
        try {
            int current = QUEUE.getCorePoolSize();
            if (count > current) { QUEUE.setMaximumPoolSize(count); QUEUE.setCorePoolSize(count); }
            else if (count < current) { QUEUE.setCorePoolSize(count); QUEUE.setMaximumPoolSize(count); }
        } catch (Throwable t) { XposedBridge.log("HushLSP photo queue setting ignored: " + t); }
    }

    private static boolean isUnmetered(Context context) {
        if (Build.VERSION.SDK_INT < 23) return false;
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        } catch (Throwable t) {
            XposedBridge.log("HushLSP could not verify unmetered network: " + t);
            return false;
        }
    }
    private static void saveOne(String url, String aid, String creator, int index, String prefix,
                                String template, boolean includeDate, long createdAtSeconds) throws Exception {
        Context context = app;
        if (context == null) throw new IllegalStateException("TikTok application context is unavailable");
        long dateMillis = createdAtSeconds > 0L ? createdAtSeconds * 1000L : System.currentTimeMillis();
        String date = includeDate ? new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(dateMillis)) : "";
        String ext = extension(url);
        String pattern = template == null || template.trim().isEmpty()
                ? "{creator}_{date}_{video_id}_{index}" : template.trim();
        String base = pattern.replace("{creator}", clean(creator))
                .replace("{date}", date).replace("{video_id}", clean(aid))
                .replace("{index}", String.valueOf(index + 1));
        base = clean(base);
        if (base.isEmpty()) base = "tiktok_" + clean(aid) + "_" + (index + 1);
        String name = clean(prefix) + base + "." + ext;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime(ext));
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
                long length = connection.getContentLengthLong();
                if (length > 100L * 1024L * 1024L) throw new java.io.IOException("Image exceeds 100 MB safety limit");
                try (InputStream in = connection.getInputStream();
                     OutputStream out = context.getContentResolver().openOutputStream(row, "w")) {
                    if (out == null) throw new java.io.IOException("MediaStore output stream unavailable");
                    byte[] buffer = new byte[32768];
                    int count;
                    long total = 0;
                    while ((count = in.read(buffer)) != -1) {
                        total += count;
                        if (total > 100L * 1024L * 1024L) throw new java.io.IOException("Image exceeds 100 MB safety limit");
                        out.write(buffer, 0, count);
                    }
                    if (total == 0) throw new java.io.IOException("Empty image response");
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

    private static String buildDetailsJson(Object aweme, String aid, String creator, long createdAtSeconds, int imageCount) {
        try {
            JSONObject json = new JSONObject();
            json.put("platform", "TikTok");
            json.put("post_id", aid);
            json.put("creator", creator);
            Object author = property(aweme, "getAuthor", "author");
            json.put("username", safe(property(author, "getUniqueId", "uniqueId")));
            String caption = safe(property(aweme, "getDesc", "desc"));
            json.put("caption", caption);
            if (enabled("hush_download_tags")) {
                java.util.regex.Matcher tags = java.util.regex.Pattern.compile("(?<!\\w)#([\\p{L}\\p{N}_]+)").matcher(caption);
                JSONArray tagList = new JSONArray();
                while (tags.find()) tagList.put(tags.group(1));
                json.put("hashtags", tagList);
            }
            json.put("created_at", createdAtSeconds);
            json.put("image_count", imageCount);
            Object stats = property(aweme, "getStatistics", "statistics");
            if (stats != null) {
                JSONObject counts = new JSONObject();
                putNumber(counts, "likes", property(stats, "getDiggCount", "diggCount"));
                putNumber(counts, "comments", property(stats, "getCommentCount", "commentCount"));
                putNumber(counts, "shares", property(stats, "getShareCount", "shareCount"));
                putNumber(counts, "plays", property(stats, "getPlayCount", "playCount"));
                json.put("statistics", counts);
            }
            Object music = property(aweme, "getMusic", "music");
            if (music != null) {
                JSONObject sound = new JSONObject();
                sound.put("title", safe(property(music, "getTitle", "title")));
                sound.put("author", safe(property(music, "getAuthorName", "authorName")));
                json.put("sound", sound);
            }
            return json.toString(2);
        } catch (Throwable error) {
            XposedBridge.log("HushLSP could not prepare photo details JSON: " + error);
            return null;
        }
    }

    private static void putNumber(JSONObject target, String key, Object value) throws Exception {
        if (value instanceof Number) target.put(key, ((Number) value).longValue());
    }

    private static void saveDetailsText(String json, String creator, String aid, long createdAtSeconds, String folder) throws Exception {
        if (json == null || app == null || Build.VERSION.SDK_INT < 29) return;
        JSONObject data = new JSONObject(json);
        StringBuilder text = new StringBuilder();
        text.append("TikTok photo post details\n")
                .append("Post ID: ").append(data.optString("post_id")).append('\n')
                .append("Creator: ").append(data.optString("creator")).append('\n')
                .append("Username: ").append(data.optString("username")).append('\n')
                .append("Created at (Unix seconds): ").append(data.optLong("created_at")).append('\n')
                .append("Images: ").append(data.optInt("image_count")).append('\n')
                .append("Caption: ").append(data.optString("caption")).append('\n');
        JSONObject stats = data.optJSONObject("statistics");
        if (stats != null) text.append("Statistics: ").append(stats.toString()).append('\n');
        JSONObject sound = data.optJSONObject("sound");
        if (sound != null) text.append("Sound: ").append(sound.optString("title")).append(" — ").append(sound.optString("author")).append('\n');
        JSONArray tags = data.optJSONArray("hashtags");
        if (tags != null && tags.length() > 0) {
            text.append("Hashtags: ");
            for (int i = 0; i < tags.length(); i++) { if (i > 0) text.append(", "); text.append('#').append(tags.optString(i)); }
            text.append('\n');
        }
        String date = createdAtSeconds > 0L
                ? new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(createdAtSeconds * 1000L)) : "unknown_date";
        String name = clean(creator) + "_" + date + "_" + clean(aid) + "_details.txt";
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, safePath(folder));
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri row = app.getContentResolver().insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (row == null) throw new IllegalStateException("MediaStore refused details text row");
        boolean complete = false;
        try {
            try (OutputStream out = app.getContentResolver().openOutputStream(row, "w")) {
                if (out == null) throw new java.io.IOException("Details text output stream unavailable");
                out.write(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            ContentValues publish = new ContentValues();
            publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
            app.getContentResolver().update(row, publish, null, null);
            complete = true;
        } finally {
            if (!complete) app.getContentResolver().delete(row, null, null);
        }
    }

    private static void saveDetailsJson(String json, String creator, String aid, long createdAtSeconds, String folder) throws Exception {
        if (json == null || app == null || Build.VERSION.SDK_INT < 29) return;
        String date = createdAtSeconds > 0L
                ? new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(createdAtSeconds * 1000L)) : "unknown_date";
        String name = clean(creator) + "_" + date + "_" + clean(aid) + "_details.json";
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, safePath(folder));
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri row = app.getContentResolver().insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (row == null) throw new IllegalStateException("MediaStore refused details JSON row");
        boolean complete = false;
        try {
            try (OutputStream out = app.getContentResolver().openOutputStream(row, "w")) {
                if (out == null) throw new java.io.IOException("JSON output stream unavailable");
                out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            ContentValues publish = new ContentValues();
            publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
            app.getContentResolver().update(row, publish, null, null);
            complete = true;
        } finally {
            if (!complete) app.getContentResolver().delete(row, null, null);
        }
    }

    /**
     * TikTok's photo-job boolean is not a blanket "video" marker: it is also true for the
     * picker when saving ordinary stills. Only leave the complete native job alone when one
     * of the selected photos actually carries a live-photo video. An unreadable item is treated
     * conservatively so a live video is never swallowed by the still-image downloader.
     */
    private static boolean anyChosenIsLive(List<?> images, Set<?> selected) {
        if (images == null) return true;
        for (int i = 0; i < images.size(); i++) {
            if (selected != null && !containsIndex(selected, i)) continue;
            Object live = property(images.get(i), "getLivePhotoStruct", "livePhotoStruct");
            if (live != null && property(live, "getVideoModel", "videoModel") != null) return true;
        }
        return false;
    }

    private static boolean containsIndex(Set<?> values, int index) {
        for (Object value : values) if (value instanceof Number && ((Number) value).intValue() == index) return true;
        return false;
    }
    private static List<String> allUrls(Object model) {
        List<String> result = new ArrayList<>();
        Object raw = property(model, "getUrlList", "urlList");
        if (raw instanceof List) for (Object item : (List<?>) raw) {
            if (item instanceof String) {
                String url = (String) item;
                if ((url.startsWith("https://") || url.startsWith("http://")) && !result.contains(url)) result.add(url);
            }
        }
        return result;
    }
    private static void orderPhotoUrls(List<String> urls) {
        List<String> ordered = new ArrayList<>();
        for (String url : urls) if (urlPath(url).endsWith(".jpg") || urlPath(url).endsWith(".jpeg")) ordered.add(url);
        for (String url : urls) if (!isHeif(url) && !ordered.contains(url)) ordered.add(url);
        for (String url : urls) if (isHeif(url) && !ordered.contains(url)) ordered.add(url);
        urls.clear(); urls.addAll(ordered);
    }
    private static boolean isHeif(String url) {
        String path = urlPath(url);
        return path.endsWith(".heic") || path.endsWith(".heif") || path.endsWith(".avif");
    }
    private static String urlPath(String url) {
        int end = url.length(), q = url.indexOf('?'), h = url.indexOf('#');
        if (q >= 0 && q < end) end = q;
        if (h >= 0 && h < end) end = h;
        return url.substring(0, end).toLowerCase(Locale.ROOT);
    }
    private static String extension(String url) {
        String path = urlPath(url);
        for (String ext : new String[]{".jpeg", ".jpg", ".png", ".webp", ".heic", ".heif", ".avif"}) {
            if (path.endsWith(ext)) return ext.substring(1);
        }
        return "jpg";
    }
    private static String mime(String ext) {
        if ("png".equals(ext)) return "image/png";
        if ("webp".equals(ext)) return "image/webp";
        if ("heic".equals(ext) || "heif".equals(ext)) return "image/heif";
        if ("avif".equals(ext)) return "image/avif";
        return "image/jpeg";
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
