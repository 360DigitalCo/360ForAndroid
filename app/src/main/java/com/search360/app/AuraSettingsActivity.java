package com.search360.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Opened from the gear next to 360 in the assistant settings. */
public class AuraSettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(Color.rgb(15, 15, 22));
        l.setPadding((int) (24 * d), (int) (48 * d), (int) (24 * d), (int) (24 * d));
        TextView t = new TextView(this);
        t.setText("AURA assistant");
        t.setTextColor(Color.WHITE); t.setTextSize(24); t.setTypeface(null, android.graphics.Typeface.BOLD);
        l.addView(t);
        TextView p = new TextView(this);
        p.setText("Hold the button you set for your assistant (on most Samsung phones, hold Home or swipe from a bottom corner) and AURA opens over your screen.\n\nTo let AURA see what is on screen for \"Scan this\", turn on \"Use text from screen\" and \"Use screenshot\" in the Digital assistant app settings. Without it, AURA opens the camera instead.\n\nSamsung's Side button stays mapped to Bixby until you change it under Settings > Advanced features > Side button.");
        p.setTextColor(Color.rgb(203, 213, 225)); p.setTextSize(15); p.setLineSpacing(0, 1.2f);
        l.addView(p);
        Button go = new Button(this);
        go.setText("Open assistant settings");
        go.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)); }
            catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); } catch (Exception e2) { /* nothing to open */ } }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = (int) (20 * d); lp.gravity = Gravity.START;
        l.addView(go, lp);
        setContentView(l);
    }
}
