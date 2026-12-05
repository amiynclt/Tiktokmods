package io.hushlsp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/** Reports runtime hook lifecycle from TikTok's process to the HushLSP settings app. */
public final class HushHookStatus {
    public static final String ACTION = "io.hushlsp.ACTION_HOOK_STATUS";
    public static final String PREFS = "hush_hook_status";
    private static final Map<String, String[]> PENDING = new ConcurrentHashMap<>();
    private static volatile Context app;

    private HushHookStatus() {}

    public static void report(String id, String state, String detail) {
        if (id == null || state == null) return;
        PENDING.put(id, new String[]{state, detail == null ? "" : detail,
                Long.toString(System.currentTimeMillis())});
        Context context = app;
        if (context != null) send(context, id, state, detail);
    }

    public static void flush(Context context) {
        if (context == null) return;
        app = context.getApplicationContext();
        for (Map.Entry<String, String[]> entry : PENDING.entrySet()) {
            String[] v = entry.getValue();
            send(app, entry.getKey(), v[0], v[1]);
        }
    }

    private static void send(Context context, String id, String state, String detail) {
        try {
            Intent i = new Intent(ACTION);
            i.setClassName("io.hushlsp", "io.hushlsp.HushHookStatus$HookStatusReceiver");
            i.putExtra("id", id);
            i.putExtra("state", state);
            i.putExtra("detail", detail == null ? "" : detail);
            i.putExtra("time", System.currentTimeMillis());
            context.sendBroadcast(i);
        } catch (Throwable ignored) {}
    }

    public static final class HookStatusReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION.equals(intent.getAction())) return;
            String id = intent.getStringExtra("id");
            String state = intent.getStringExtra("state");
            if (id == null || state == null || id.length() > 80 || state.length() > 24) return;
            SharedPreferences.Editor e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
            e.putString(id + ".state", state);
            e.putString(id + ".detail", intent.getStringExtra("detail"));
            e.putLong(id + ".time", intent.getLongExtra("time", System.currentTimeMillis()));
            e.apply();
        }
    }
}
