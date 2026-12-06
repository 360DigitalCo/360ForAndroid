package com.search360.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * Full-screen landscape host for one bundled game. The page comes from the APK (no file access is granted); it is
 * given an https base URL so the game's CDN script and localStorage behave as they do on the website. Navigation
 * away from the game is blocked.
 */
public final class GameActivity extends Activity {
    private WebView wv;
    private TheftPad pad;
    private long lastBack;

    /** In TheftCity, Back pauses the game (Escape); pressing it again within 1.5 s leaves. */
    @Override public void onBackPressed() {
        long now = android.os.SystemClock.uptimeMillis();
        if (pad != null && pad.isStarted() && now - lastBack > 1500) {
            lastBack = now;
            pad.js("TCTN.tap('Escape')");
            android.widget.Toast.makeText(this, "Press Back again to leave", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        super.onBackPressed();
    }

    static String readAsset(android.content.Context c, String name) throws Exception {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setRequestedOrientation("any".equals(getIntent().getStringExtra("orient")) ? ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        String slug = getIntent().getStringExtra("slug");
        if (slug == null || !slug.matches("[a-z0-9]+")) { finish(); return; }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF050814);
        wv = new WebView(this);
        wv.setBackgroundColor(0xFF050814);
        WebSettings st = wv.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setAllowFileAccess(false);
        st.setAllowContentAccess(false);
        st.setMediaPlaybackRequiresUserGesture(false);
        st.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        st.setSupportZoom(false);
        wv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        wv.setWebChromeClient(new WebChromeClient());
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        root.addView(wv, new FrameLayout.LayoutParams(-1, -1));
        if ("theftcity".equals(slug)) {
            pad = new TheftPad(this, wv);
            root.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        }
        setContentView(root);
        try {
            wv.loadDataWithBaseURL("https://games.360-search.com/", readAsset(this, "games/" + slug + ".html"), "text/html", "UTF-8", null);
        } catch (Exception e) {
            TextView t = new TextView(this);
            t.setText("Couldn't open this game.");
            t.setTextColor(0xFFFFFFFF);
            root.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        }
        immersive();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive(); }
    @Override protected void onPause() { if (wv != null) wv.onPause(); super.onPause(); }
    @Override protected void onResume() { super.onResume(); if (wv != null) wv.onResume(); }
    @Override protected void onDestroy() { if (wv != null) { wv.stopLoading(); wv.destroy(); wv = null; } super.onDestroy(); }
}
