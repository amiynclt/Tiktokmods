package io.hushlsp;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Adds the HushFeed entry at the top of TikTok's Settings and privacy screen.
 *
 * TikTok 48.0.4 builds this page with SettingsComposeRvmpFragment. HushFeed's upstream patch
 * inserts its row into the sorted Compose row list at bytecode level. An LSPosed runtime hook
 * cannot rewrite that method's local list, so this runtime port wraps the fragment's returned
 * Compose view and places a matching, tappable first row immediately above it. It deliberately
 * does not add a global/floating button to other TikTok screens.
 */
public final class HushFeedSettingsEntry {
    private static final String FRAGMENT =
            "com.ss.android.ugc.aweme.setting.ui.rvmpcompose.SettingsComposeRvmpFragment";
    private static final String TAG = "io.hushlsp.settings.first_row";
    private static volatile boolean installed;

    private HushFeedSettingsEntry() {}

    public static void install(ClassLoader loader) {
        if (installed) return;
        try {
            Class<?> fragment = XposedHelpers.findClassIfExists(FRAGMENT, loader);
            if (fragment == null) {
                HushHookStatus.report("settings_entry", "MISSING",
                        "TikTok 48.0.4 SettingsComposeRvmpFragment was not found");
                return;
            }
            int hooked = 0;
            for (Method method : fragment.getDeclaredMethods()) {
                if (!"onCreateView".equals(method.getName())
                        || !View.class.isAssignableFrom(method.getReturnType())) continue;
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object result = param.getResult();
                            if (!(result instanceof View)) return;
                            View content = (View) result;
                            if (content.getTag() != null && TAG.equals(content.getTag())) return;
                            Context context = content.getContext();
                            LinearLayout wrapper = new LinearLayout(context);
                            wrapper.setOrientation(LinearLayout.VERTICAL);
                            wrapper.setTag(TAG);
                            wrapper.setBackgroundColor(resolveColor(context,
                                    android.R.attr.colorBackground, Color.WHITE));

                            LinearLayout row = new LinearLayout(context);
                            row.setOrientation(LinearLayout.HORIZONTAL);
                            row.setGravity(Gravity.CENTER_VERTICAL);
                            int horizontal = dp(context, 20);
                            row.setPadding(horizontal, 0, horizontal, 0);
                            row.setMinimumHeight(dp(context, 58));
                            int selectable = selectableBackground(context);
                            if (selectable != 0) row.setBackgroundResource(selectable);
                            row.setClickable(true);
                            row.setFocusable(true);

                            TextView title = new TextView(context);
                            title.setText("HushFeed");
                            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                            title.setTextColor(resolveColor(context,
                                    android.R.attr.textColorPrimary, Color.BLACK));
                            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                            row.addView(title, new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                            TextView chevron = new TextView(context);
                            chevron.setText("\u203A");
                            chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
                            chevron.setTextColor(resolveColor(context,
                                    android.R.attr.textColorSecondary, Color.GRAY));
                            row.addView(chevron, new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT));

                            row.setOnClickListener(v -> {
                                try {
                                    Intent open = new Intent();
                                    open.setClassName("io.hushlsp",
                                            "io.hushlsp.HushFeedCatalogActivity");
                                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    context.startActivity(open);
                                    HushHookStatus.report("settings_entry", "INVOKED",
                                            "HushFeed first row on TikTok Settings and privacy was tapped");
                                } catch (Throwable error) {
                                    HushHookStatus.report("settings_entry", "FAILED",
                                            "Could not open HushLSP settings: " + error);
                                    XposedBridge.log("HushLSP settings row launch failed: " + error);
                                }
                            });

                            wrapper.addView(row, new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 58)));
                            wrapper.addView(content, new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                            param.setResult(wrapper);
                            HushHookStatus.report("settings_entry", "INVOKED",
                                    "Inserted HushFeed row above TikTok SettingsComposeRvmpFragment content");
                        } catch (Throwable error) {
                            HushHookStatus.report("settings_entry", "FAILED",
                                    "Could not wrap Settings and privacy view: " + error);
                            XposedBridge.log("HushLSP settings page row injection failed: " + error);
                        }
                    }
                });
                hooked++;
            }
            if (hooked == 0) {
                HushHookStatus.report("settings_entry", "MISSING",
                        "SettingsComposeRvmpFragment has no View-returning onCreateView method");
                return;
            }
            installed = true;
            HushHookStatus.report("settings_entry", "MATCHED",
                    "Hooked " + hooked + " SettingsComposeRvmpFragment onCreateView method(s)");
        } catch (Throwable error) {
            HushHookStatus.report("settings_entry", "FAILED", String.valueOf(error));
            XposedBridge.log("HushLSP native settings entry hook failed: " + error);
        }
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static int selectableBackground(Context context) {
        TypedValue value = new TypedValue();
        return context.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, value, true)
                ? value.resourceId : 0;
    }

    private static int resolveColor(Context context, int attribute, int fallback) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(attribute, value, true)) return fallback;
        if (value.resourceId != 0) {
            try { return context.getResources().getColor(value.resourceId); }
            catch (Throwable ignored) {}
        }
        return value.data;
    }
}
