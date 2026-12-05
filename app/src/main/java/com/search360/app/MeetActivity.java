package com.search360.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

/**
 * 360 Meet. Meet is a WebRTC app (apps/360Meet.html + assets/js/meet.js) that signals over Supabase Realtime, so
 * the app hosts the website's own page rather than re-implementing WebRTC: same rooms, same participants.
 * The page gets camera and microphone only for 360-search.com, and the signed-in session is handed over
 * (access token only; the web page can't refresh it, so it ends when that token does).
 */
final class MeetActivity extends Activity {
    private static final String HOST = "360-search.com";
    private static final String MEET = "https://" + HOST + "/apps/360Meet.html";
    private static final String STORAGE_KEY = "sb-wiswfpfsjiowtrdyqpxy-auth-token";
    private WebView wv;
    private PermissionRequest pending;
    private String target;
    private boolean seeded;

    static Intent intent(android.content.Context c, String code) {
        Intent i = new Intent(c, MeetActivity.class);
        if (code != null && !code.isEmpty()) i.putExtra("code", code);
        return i;
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        String code = getIntent().getStringExtra("code");
        target = MEET + (code != null && code.matches("[A-Za-z0-9\\-]{3,32}") ? "?room=" + code.toUpperCase(java.util.Locale.US) : "");
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B0F1A);
        wv = new WebView(this);
        wv.setBackgroundColor(0xFF0B0F1A);
        WebSettings st = wv.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setAllowFileAccess(false);
        st.setAllowContentAccess(false);
        st.setMediaPlaybackRequiresUserGesture(false);
        st.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String h = u.getHost() == null ? "" : u.getHost();
                if ("https".equals(u.getScheme()) && (h.equals(HOST) || h.equals("www." + HOST))) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (!seeded && url != null && url.contains("robots.txt")) { seeded = true; seed(); }
            }
        });
        wv.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(() -> {
                    Uri o = req.getOrigin();
                    if (o == null || !"https".equals(o.getScheme()) || !(HOST.equals(o.getHost()) || ("www." + HOST).equals(o.getHost()))) { req.deny(); return; }
                    pending = req;
                    askOs();
                });
            }
        });
        root.addView(wv, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        // The session has to be in the page's localStorage before its scripts run, so seed it on a same-origin
        // document first and then open Meet.
        if (Auth.signedIn()) {
            Http.async(() -> { Auth.refreshIfNeeded(); return Boolean.TRUE; }, (r, e) -> { if (wv != null) wv.loadUrl("https://" + HOST + "/robots.txt"); });
        } else wv.loadUrl(target);
    }

    private void seed() {
        try {
            if (!Auth.signedIn()) { wv.loadUrl(target); return; }
            JSONObject user = new JSONObject().put("id", Auth.userId).put("email", Auth.email == null ? "" : Auth.email)
                .put("aud", "authenticated").put("role", "authenticated");
            JSONObject s = new JSONObject().put("access_token", Auth.access).put("refresh_token", "app-managed").put("token_type", "bearer")
                .put("expires_at", Auth.expiresAt).put("expires_in", Math.max(60, Auth.expiresAt - System.currentTimeMillis() / 1000)).put("user", user);
            String js = "try{localStorage.setItem(" + JSONObject.quote(STORAGE_KEY) + "," + JSONObject.quote(s.toString()) + ");}catch(e){}";
            wv.evaluateJavascript(js, v -> wv.loadUrl(target));
        } catch (Exception e) { wv.loadUrl(target); }
    }

    private void askOs() {
        if (Build.VERSION.SDK_INT < 23) { grant(); return; }
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (cam && mic) grant(); else requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 31);
    }

    /** Hands the page only what it asked for and the OS allowed. */
    private void grant() {
        PermissionRequest r = pending; pending = null;
        if (r == null) return;
        java.util.List<String> ok = new java.util.ArrayList<>();
        for (String res : r.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) && (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)) ok.add(res);
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) && (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)) ok.add(res);
        }
        if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 31) grant();
    }

    @Override public void onBackPressed() {
        if (wv != null && wv.canGoBack()) wv.goBack(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (wv != null) { wv.stopLoading(); wv.loadUrl("about:blank"); wv.destroy(); wv = null; }   // releases the camera and mic
        super.onDestroy();
    }
}
