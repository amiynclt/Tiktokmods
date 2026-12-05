package io.hushlsp;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;

public final class VoiceCommentsSettingsActivity extends Activity {
    private static final String FILE = "io.hushlsp_preferences";
    private static final String KEY = "enable_voice_comments";
    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(12,16,26));
        getWindow().setNavigationBarColor(Color.rgb(12,16,26));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22),dp(26),dp(22),dp(20));
        root.setBackgroundColor(Color.rgb(12,16,26));
        TextView title = new TextView(this); title.setText("Voice comments");
        title.setTextColor(Color.WHITE); title.setTextSize(23); title.setTypeface(null,1);
        root.addView(title);
        TextView desc = new TextView(this);
        desc.setText("Enable TikTok's voice-comment recording and publishing entry points. TikTok still handles microphone access and recording.");
        desc.setTextColor(Color.LTGRAY); desc.setTextSize(14); desc.setPadding(0,dp(10),0,dp(20));
        root.addView(desc);
        Switch toggle = new Switch(this); toggle.setText("Enable voice comments");
        toggle.setTextColor(Color.WHITE); toggle.setTextSize(16);
        SharedPreferences prefs = getSharedPreferences(FILE, Context.MODE_PRIVATE);
        toggle.setChecked(prefs.getBoolean(KEY,false));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(KEY,checked).commit();
            File f = new File(getApplicationInfo().dataDir + "/shared_prefs/" + FILE + ".xml");
            f.setReadable(true,false);
        });
        root.addView(toggle);
        TextView note = new TextView(this);
        note.setText("Requires TikTok 48.0.4. After changing this setting, force-stop TikTok and reopen it. If the runtime gate cannot be uniquely identified, TikTok is left unchanged.");
        note.setTextColor(Color.rgb(165,177,198)); note.setTextSize(12); note.setPadding(0,dp(18),0,0);
        root.addView(note);
        setContentView(root);
    }
}
