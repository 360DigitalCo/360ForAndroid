package com.search360.app;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Search result viewer. Shows the page the way the website's Web Viewer does: the anonymous viewer function
 * returns HTML whose CSS, scripts, images and fonts are already routed back through the proxy, so a WebView
 * renders it with its styling and scripts intact. Text view (the old reader) is one tap away and is also the
 * fallback when the page can't be rendered.
 *
 * This is the only WebView in the app. It runs with no file access, no mixed content and one tiny JS bridge
 * that can only ask for another page to be loaded through the same viewer.
 */
final class ReaderScreen extends Screen {
    private static final String VIEWER = Api.SB + "/functions/v1/web-viewer";

    private final String startUrl, ttl;
    private FrameLayout holder;
    private WebView wv;
    private TextReaderScreen text;
    private View spinner;
    private boolean textMode;
    private String current;
    private final List<String> history = new ArrayList<>();
    private int loadToken;

    ReaderScreen(String url, String title) { this.startUrl = url; this.current = url; this.ttl = title == null ? "" : title; }

    @Override String title() { return Rows.hostOf(current); }

    @Override View[] actions() {
        return new View[]{
            Ui.iconButton(a, "doc", v -> toggleMode()),
            Ui.iconButton(a, "refresh", v -> { if (!textMode) loadPage(current, false); }),
            Ui.iconButton(a, "external", v -> a.openExternal(current)),
        };
    }

    @Override View build() {
        holder = new FrameLayout(c);
        textMode = "text".equals(Store.get("reader_mode", "page"));
        if (textMode) showText(); else showPage();
        return holder;
    }

    private void toggleMode() {
        textMode = !textMode;
        Store.put("reader_mode", textMode ? "text" : "page");
        teardown();
        if (textMode) showText(); else showPage();
        toast(textMode ? "Text view" : "Full page view");
    }

    private void teardown() {
        if (wv != null) { wv.stopLoading(); holder.removeView(wv); wv.destroy(); wv = null; }
        if (text != null) { text.onDestroy(); text = null; }
        holder.removeAllViews();
        spinner = null;
    }

    /* ── text view ──────────────────────────────────────────── */
    private void showText() {
        text = new TextReaderScreen(current, ttl);
        text.attach(a);
        holder.addView(text.build(), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
    }

    /* ── full page view ─────────────────────────────────────── */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void showPage() {
        try {
            wv = new WebView(c);
        } catch (Throwable t) {          // no WebView provider installed
            textMode = true; showText(); return;
        }
        WebSettings st = wv.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setAllowFileAccess(false);
        st.setAllowContentAccess(false);
        st.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        st.setSupportMultipleWindows(false);
        st.setJavaScriptCanOpenWindowsAutomatically(false);
        st.setUseWideViewPort(true);
        st.setLoadWithOverviewMode(true);
        st.setBuiltInZoomControls(true);
        st.setDisplayZoomControls(false);
        st.setSupportZoom(true);
        wv.setBackgroundColor(0xFFFFFFFF);
        wv.addJavascriptInterface(new Bridge(), "__wb");
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return intercept(r.getUrl().toString()); }
            @Override public void onPageStarted(WebView v, String u, Bitmap f) { }
            @Override public void onPageFinished(WebView v, String u) { if (spinner != null) spinner.setVisibility(View.GONE); }
        });
        wv.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onJsAlert(WebView v, String u, String m, final JsResult r) {
                new AlertDialog.Builder(a).setMessage(m).setPositiveButton("OK", (d, i) -> r.confirm()).setOnCancelListener(d -> r.confirm()).show();
                return true;
            }
            @Override public boolean onJsConfirm(WebView v, String u, String m, final JsResult r) {
                new AlertDialog.Builder(a).setMessage(m).setPositiveButton("OK", (d, i) -> r.confirm())
                    .setNegativeButton("Cancel", (d, i) -> r.cancel()).setOnCancelListener(d -> r.cancel()).show();
                return true;
            }
        });
        holder.addView(wv, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        spinner = Ui.loading(c);
        holder.addView(spinner, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        loadPage(current, false);
    }

    /** Links inside the page go back through the viewer; nothing but http(s) is followed. */
    private boolean intercept(String u) {
        String target = unwrap(u);
        if (target == null) return true;      // blocked scheme
        loadPage(target, true);
        return true;
    }

    private static final Pattern URLQ = Pattern.compile("[?&]url=([^&]+)");

    /** Turns a viewer URL back into the site URL it points at; returns null for anything that is not http(s). */
    static String unwrap(String u) {
        if (u == null) return null;
        String low = u.toLowerCase(java.util.Locale.US);
        if (!low.startsWith("http://") && !low.startsWith("https://")) return null;
        if (u.startsWith(VIEWER)) {
            Matcher m = URLQ.matcher(u);
            if (m.find()) {
                try { return java.net.URLDecoder.decode(m.group(1), "UTF-8"); } catch (Exception ignored) { }
            }
        }
        return u;
    }

    private void loadPage(final String url, boolean push) {
        if (wv == null) return;
        if (push && current != null && !current.equals(url)) history.add(current);
        current = url;
        final int token = ++loadToken;
        if (spinner != null) spinner.setVisibility(View.VISIBLE);
        async(() -> {
            Http.Resp r = Http.request("GET", VIEWER + "?url=" + Http.enc(url), Api.headers(false), null);
            if (r.code >= 400) throw new Exception("The viewer couldn't load this page (" + r.code + ").");
            return r.body;
        }, (html, e) -> {
            if (token != loadToken || wv == null) return;        // a newer load superseded this one
            if (e != null || html == null || html.trim().length() < 60) {
                if (spinner != null) spinner.setVisibility(View.GONE);
                failed(e != null ? msg(e) : "The page came back empty.");
                return;
            }
            wv.loadDataWithBaseURL(VIEWER + "?url=" + Http.enc(url), withShim(html), "text/html", "UTF-8", null);
        });
    }

    private void failed(String why) {
        teardown();
        LinearLayout l = Ui.vbox(c);
        l.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
        l.addView(Ui.state(c, "alert", "Can't show this page", why));
        TextView tx = Ui.button(c, "Try text view", 1);
        tx.setOnClickListener(v -> { textMode = true; teardown(); showText(); });
        l.addView(tx);
        l.addView(Ui.spacer(c, 8));
        TextView b = Ui.button(c, "Open in browser", 0);
        b.setOnClickListener(v -> a.openExternal(current));
        l.addView(b);
        holder.addView(l);
    }

    /**
     * The viewer's injected script talks to window.parent (the website's iframe host). Here the page is top level,
     * so parent is the window itself and its messages come back as ordinary message events: forward them.
     */
    private static final String SHIM = "<script>(function(){window.addEventListener('message',function(e){var d=e.data;"
        + "if(d&&typeof d==='object'&&typeof d.type==='string'&&d.type.indexOf('360-')===0){try{__wb.post(JSON.stringify(d));}catch(_){}}},true);})();</script>";

    static String withShim(String html) {
        Matcher m = Pattern.compile("(?is)<head\\b[^>]*>").matcher(html);
        if (m.find()) return html.substring(0, m.end()) + SHIM + html.substring(m.end());
        Matcher d = Pattern.compile("(?is)^\\s*<!doctype[^>]*>").matcher(html);
        if (d.find()) return html.substring(0, d.end()) + SHIM + html.substring(d.end());
        return SHIM + html;
    }

    private final class Bridge {
        @JavascriptInterface public void post(final String json) {
            Http.MAIN.post(() -> {
                if (!alive || wv == null) return;
                try {
                    JSONObject o = new JSONObject(json);
                    String type = o.optString("type");
                    if ("360-navigate".equals(type)) {
                        String u = o.optString("url", "");
                        String t = unwrap(resolve(u));
                        if (t != null) loadPage(t, true);
                    } else if ("360-meta".equals(type)) {
                        String u = unwrap(resolve(o.optString("url", "")));
                        if (u != null) current = u;      // in-page route change: just track the address
                    } else if ("360-alert".equals(type)) {
                        new AlertDialog.Builder(a).setMessage(o.optString("msg")).setPositiveButton("OK", null).show();
                    }
                } catch (Exception ignored) { }
            });
        }
    }

    private String resolve(String u) {
        if (u == null || u.isEmpty()) return null;
        try { return new URI(current).resolve(u.replace(" ", "%20")).toString(); } catch (Exception e) { return u; }
    }

    @Override boolean onBack() {
        if (textMode || wv == null) return false;
        if (!history.isEmpty()) { loadPage(history.remove(history.size() - 1), false); return true; }
        return false;
    }

    @Override void onDestroy() {
        if (wv != null) { wv.stopLoading(); wv.removeJavascriptInterface("__wb"); wv.destroy(); wv = null; }
        if (text != null) text.onDestroy();
        super.onDestroy();
    }
}
