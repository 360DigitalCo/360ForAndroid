package com.search360.app;

import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * URL Shortener with the website's three tabs: Create (custom alias and title), QR Studio (styled codes made on the
 * phone) and My Links (the administrator link manager).
 */
final class ShortenerScreen extends Screen {
    private LinearLayout createPanel, qrPanel, managePanel;
    private TextView[] tabs;
    private String shortUrl = "";

    // create
    private EditText urlIn, aliasIn, titleIn;
    private TextView shortBtn, shortStatus, shortError;
    private LinearLayout resultCard;
    private TextView resultLink;

    // QR studio
    private final QrGeo.Style st = new QrGeo.Style();
    private EditText qrData, qrCaption, presetName;
    private ImageView preview;
    private TextView qrStatus, captionPreview, marginLabel;
    private Bitmap logoBmp;
    private int correctionBeforeLogo = Qr.M, exportSize = 1024;
    private boolean loadingFields;
    private final List<Runnable> syncs = new ArrayList<>();
    private final java.util.Map<String, EditText> colorFields = new java.util.HashMap<>();
    private LinearLayout presetRow;
    private SeekBar marginBar;
    private LinearLayout gradientRow;

    // my links
    private LinearLayout linkList;
    private TextView managerStatus, loadMore;
    private final List<JSONObject> links = new ArrayList<>();
    private String nextToken = "";
    private boolean linksLoaded, linksLoading;

    @Override String title() { return "URL Shortener"; }

    @Override View build() {
        LinearLayout l = col();
        LinearLayout tabRow = Ui.hbox(c);
        String[] names = {"Create", "QR Studio", "My Links"};
        tabs = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            tabs[i] = Ui.chip(c, names[i], i == 0);
            tabs[i].setOnClickListener(v -> setTab(idx));
            tabRow.addView(tabs[i]);
        }
        l.addView(tabRow, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
        createPanel = Ui.vbox(c); qrPanel = Ui.vbox(c); managePanel = Ui.vbox(c);
        l.addView(createPanel); l.addView(qrPanel); l.addView(managePanel);
        buildCreate(); buildQr(); buildManage();
        setTab(0);
        return scroll(l);
    }

    private void setTab(int i) {
        for (int k = 0; k < 3; k++) {
            boolean on = k == i;
            tabs[k].setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
            tabs[k].setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
        }
        createPanel.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        qrPanel.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        managePanel.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        if (i == 1) renderQr();
        if (i == 2 && !linksLoaded) loadLinks(false);
    }

    private static void restyle(TextView t, boolean on) {
        t.setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
        t.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
    }
    private TextView fieldLabel(String s) {
        TextView t = Ui.text(c, s, 12, Ui.MUT, true);
        t.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 10, 0, 4));
        return t;
    }

    /* ─────────── Create ─────────── */
    private void buildCreate() {
        createPanel.addView(fieldLabel("Destination URL"));
        urlIn = Ui.input(c, "https://example.com/page");
        urlIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        createPanel.addView(urlIn);
        createPanel.addView(fieldLabel("Custom alias (optional)"));
        aliasIn = Ui.input(c, "summer-launch");
        aliasIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        aliasIn.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        createPanel.addView(aliasIn);
        createPanel.addView(fieldLabel("Link title (optional)"));
        titleIn = Ui.input(c, "Summer launch");
        titleIn.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        createPanel.addView(titleIn);
        shortBtn = Ui.button(c, "Shorten URL", 0);
        shortBtn.setOnClickListener(v -> create());
        createPanel.addView(shortBtn, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 14, 0, 6));
        shortStatus = Ui.text(c, "", 12.5f, Ui.MUT, false);
        createPanel.addView(shortStatus);
        shortError = Ui.text(c, "", 13, Ui.BAD, true);
        shortError.setVisibility(View.GONE);
        createPanel.addView(shortError, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 4));

        resultCard = Ui.card(c);
        resultLink = Ui.text(c, "", 16, Ui.ACC, true);
        resultLink.setTextIsSelectable(true);
        resultCard.addView(resultLink);
        resultCard.addView(Ui.text(c, "Your short link is ready.", 12.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 8));
        TextView copy = Ui.button(c, "Copy link", 1), open = Ui.button(c, "Open link", 1), qr = Ui.button(c, "Customize QR code", 1);
        copy.setOnClickListener(v -> { if (!shortUrl.isEmpty()) { TranslatorScreen.copyText(c, shortUrl); toast("Copied"); } });
        open.setOnClickListener(v -> { if (!shortUrl.isEmpty()) a.openExternal(shortUrl); });
        qr.setOnClickListener(v -> setTab(1));
        resultCard.addView(copy); resultCard.addView(open); resultCard.addView(qr);
        resultCard.setVisibility(View.GONE);
        createPanel.addView(resultCard);
    }

    private void setError(String m) {
        shortError.setText(m == null ? "" : m);
        shortError.setVisibility(m == null || m.isEmpty() ? View.GONE : View.VISIBLE);
    }
    private static boolean validUrl(String u) {
        try {
            java.net.URI x = new java.net.URI(u);
            String s = x.getScheme();
            return s != null && (s.equalsIgnoreCase("http") || s.equalsIgnoreCase("https")) && x.getHost() != null && !x.getHost().isEmpty() && x.getUserInfo() == null;
        } catch (Exception e) { return false; }
    }

    private void create() {
        setError(null); resultCard.setVisibility(View.GONE); shortStatus.setText("");
        String u = urlIn.getText().toString().trim();
        if (!u.isEmpty() && !u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u = "https://" + u;
        final String alias = aliasIn.getText().toString().trim(), ttl = titleIn.getText().toString().trim();
        if (!validUrl(u)) { setError("Enter a valid HTTP or HTTPS destination."); return; }
        if (!alias.isEmpty() && !alias.matches("^[a-zA-Z0-9_-]{3,40}$")) { setError("Aliases must be 3–40 letters, numbers, hyphens or underscores."); return; }
        final String url = u;
        a.hideKeyboard();
        shortBtn.setEnabled(false); shortBtn.setText("Creating link...");
        shortStatus.setText("Contacting Short.io");
        async(() -> Api.fn("smooth-endpoint", "POST", null, new JSONObject().put("url", url).put("alias", alias).put("title", ttl)), (j, e) -> {
            shortBtn.setEnabled(true); shortBtn.setText("Shorten URL");
            if (e != null) { setError(msg(e)); shortStatus.setText(""); return; }
            String out = branded(j);
            if (out == null) { setError(J.s(j, "error", "Short.io created the request but did not return a branded URL. Check My Links before retrying.")); shortStatus.setText(""); return; }
            shortUrl = out;
            resultLink.setText(out);
            resultCard.setVisibility(View.VISIBLE);
            qrData.setText(out);
            shortStatus.setText("Link created");
            linksLoaded = false;
        });
    }

    /** Same rules as the website: only link.360-search.com / url.360-search.com URLs count; fall back to the path. */
    private static String branded(JSONObject data) {
        JSONObject r = data;
        try {
            JSONObject inner = data.optJSONObject("data") != null ? data.optJSONObject("data") : data.optJSONObject("result");
            if (inner != null) { r = new JSONObject(data.toString()); java.util.Iterator<String> it = inner.keys(); while (it.hasNext()) { String k = it.next(); r.put(k, inner.get(k)); } }
        } catch (Exception ignored) { }
        String[] cands = {J.s(r, "secureShortURL"), J.s(r, "shortURL"), J.s(r, "shortUrl"), J.s(r, "url")};
        for (String cnd : cands) {
            if (cnd == null || cnd.trim().isEmpty()) continue;
            try {
                java.net.URI x = new java.net.URI(cnd.trim());
                String h = x.getHost() == null ? "" : x.getHost().toLowerCase(Locale.US);
                if ((x.getScheme().equals("https") || x.getScheme().equals("http")) && (h.equals("link.360-search.com") || h.equals("url.360-search.com"))) return x.toString();
            } catch (Exception ignored) { }
        }
        String path = J.s(r, "path").trim();
        if (path.isEmpty()) path = J.s(r, "alias").trim();
        while (path.startsWith("/")) path = path.substring(1);
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (path.isEmpty()) return null;
        return "https://link.360-search.com/" + Http.enc(path);
    }

    /* ─────────── QR Studio ─────────── */
    private static final String[][] DOT_STYLES = {{"square", "Square"}, {"rounded", "Rounded"}, {"extra-rounded", "Extra rounded"}, {"dots", "Dots"}, {"classy", "Classy"}, {"classy-rounded", "Classy rounded"}};
    private static final String[][] FINDER_STYLES = {{"square", "Square"}, {"extra-rounded", "Rounded square"}, {"dot", "Circle"}};
    private static final String[][] FINDER_DOT_STYLES = {{"square", "Square"}, {"dot", "Circle"}};
    private static final String[][] CORRECTION = {{"L", "Low"}, {"M", "Medium"}, {"Q", "Quartile"}, {"H", "High"}};
    private static final String[][] SIZES = {{"512", "512 × 512"}, {"1024", "1024 × 1024"}, {"2048", "2048 × 2048"}};
    private static final int[] SWATCHES = {0xFF111111, 0xFF172033, 0xFF2563EB, 0xFF059669, 0xFFEA580C, 0xFFDB2777, 0xFF7C3AED, 0xFFFFFFFF};

    private static final String[][] BUILTIN = {
        // name, dot, bg, finder, finderDot, dotStyle, finderStyle, finderDotStyle, gradient, gradientColor, correction, margin
        {"360 Blue", "172033", "ffffff", "2563eb", "172033", "rounded", "extra-rounded", "dot", "0", "38bdf8", "M", "16"},
        {"Mono", "111111", "ffffff", "111111", "111111", "square", "square", "square", "0", "777777", "M", "16"},
        {"Midnight", "e2e8f0", "0f172a", "38bdf8", "e2e8f0", "dots", "extra-rounded", "dot", "1", "818cf8", "Q", "20"},
        {"Mint", "064e3b", "ecfdf5", "059669", "064e3b", "classy-rounded", "extra-rounded", "dot", "0", "34d399", "Q", "16"},
        {"Sunset", "7c2d12", "fff7ed", "ea580c", "7c2d12", "extra-rounded", "extra-rounded", "dot", "1", "db2777", "Q", "20"}};

    private void buildQr() {
        // preview
        preview = new ImageView(c);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrPanel.addView(preview, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 0));
        captionPreview = Ui.text(c, "", 14, Ui.TXT, true);
        captionPreview.setGravity(Gravity.CENTER);
        qrPanel.addView(captionPreview, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 4, 0, 4));
        qrStatus = Ui.text(c, "Enter a URL to generate a QR code.", 12.5f, Ui.MUT, false);
        qrStatus.setGravity(Gravity.CENTER);
        qrPanel.addView(qrStatus, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));

        LinearLayout acts = Ui.hbox(c);
        TextView png = Ui.chip(c, "Save PNG", true), svg = Ui.chip(c, "Save SVG", false), share = Ui.chip(c, "Share image", false);
        png.setOnClickListener(v -> export("png", false));
        svg.setOnClickListener(v -> export("svg", false));
        share.setOnClickListener(v -> export("png", true));
        acts.addView(png); acts.addView(svg); acts.addView(share);
        HorizontalScrollView ah = new HorizontalScrollView(c);
        ah.setHorizontalScrollBarEnabled(false); ah.addView(acts);
        qrPanel.addView(ah, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));

        // content
        qrPanel.addView(fieldLabel("QR content"));
        qrData = Ui.input(c, "https://example.com");
        qrData.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        qrPanel.addView(qrData);
        qrPanel.addView(fieldLabel("Caption"));
        qrCaption = Ui.input(c, "SCAN ME");
        qrCaption.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(50)});
        qrPanel.addView(qrCaption);
        qrPanel.addView(toggle("Show caption on export", true, on -> { st.captionOn = on; renderQr(); }));

        qrPanel.addView(Ui.label(c, "Colors"));
        qrPanel.addView(colorRow("Dots", "dot", "Foreground"));
        qrPanel.addView(colorRow("Background", "bg", "Quiet zone"));
        qrPanel.addView(colorRow("Finder frames", "finder", "Outer corners"));
        qrPanel.addView(colorRow("Finder centers", "finderDot", "Inner corners"));
        qrPanel.addView(toggle("Use a color gradient for the dots", false, on -> { st.gradient = on; gradientRow.setVisibility(on ? View.VISIBLE : View.GONE); renderQr(); }));
        gradientRow = colorRow("Gradient end color", "gradEnd", "");
        gradientRow.setVisibility(View.GONE);
        qrPanel.addView(gradientRow);

        qrPanel.addView(Ui.label(c, "Shapes"));
        qrPanel.addView(choice("Dot style", DOT_STYLES, "dotStyle"));
        qrPanel.addView(choice("Finder frame", FINDER_STYLES, "finderStyle"));
        qrPanel.addView(choice("Finder center", FINDER_DOT_STYLES, "finderDotStyle"));
        qrPanel.addView(choice("Error correction", CORRECTION, "correction"));
        marginLabel = Ui.text(c, "Quiet zone: 16 px", 12, Ui.MUT, true);
        qrPanel.addView(marginLabel, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 12, 0, 2));
        marginBar = new SeekBar(c);
        marginBar.setMax(12);
        marginBar.setProgress(4);
        marginBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (loadingFields) return; st.margin = p * 4; marginLabel.setText("Quiet zone: " + st.margin + " px"); renderQr(); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        qrPanel.addView(marginBar);
        qrPanel.addView(choice("Export resolution", SIZES, "size"));

        qrPanel.addView(Ui.label(c, "Logo"));
        qrPanel.addView(Ui.text(c, "PNG, JPG or WebP up to 512 KB. A logo switches error correction to High.", 12, Ui.MUT, false));
        LinearLayout lr = Ui.hbox(c);
        TextView pick = Ui.chip(c, "Choose logo", false), clear = Ui.chip(c, "Remove logo", false);
        pick.setOnClickListener(v -> pickLogo());
        clear.setOnClickListener(v -> clearLogo());
        lr.addView(pick); lr.addView(clear);
        qrPanel.addView(lr, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));

        qrPanel.addView(Ui.label(c, "Presets"));
        presetRow = Ui.hbox(c);
        HorizontalScrollView ph = new HorizontalScrollView(c);
        ph.setHorizontalScrollBarEnabled(false); ph.addView(presetRow);
        qrPanel.addView(ph, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        presetName = Ui.input(c, "Name this style");
        presetName.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        qrPanel.addView(presetName);
        TextView save = Ui.button(c, "Save preset", 1);
        save.setOnClickListener(v -> savePreset());
        qrPanel.addView(save);
        qrPanel.addView(Ui.text(c, "Codes are generated on your phone. Presets are saved on this device.", 11.5f, Ui.MUT, false));

        TextWatcher tw = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) { if (!loadingFields) renderQr(); }
            public void afterTextChanged(Editable s) { }
        };
        qrData.addTextChangedListener(tw); qrCaption.addTextChangedListener(tw);
        applyBuiltin(BUILTIN[0]);
        drawPresets();
    }

    private interface BoolCb { void on(boolean v); }
    private View toggle(String label, boolean initial, final BoolCb cb) {
        LinearLayout row = Ui.hbox(c);
        row.setPadding(0, Ui.dp(8), 0, Ui.dp(2));
        row.addView(Ui.text(c, label, 13, Ui.TXT, false), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        final boolean[] state = {initial};
        final TextView t = Ui.chip(c, initial ? "On" : "Off", initial);
        t.setOnClickListener(v -> { state[0] = !state[0]; t.setText(state[0] ? "On" : "Off"); restyle(t, state[0]); cb.on(state[0]); });
        syncs.add(() -> { });
        row.addView(t);
        return row;
    }

    private LinearLayout colorRow(String label, final String key, String sub) {
        LinearLayout box = Ui.vbox(c);
        LinearLayout top = Ui.hbox(c);
        top.setPadding(0, Ui.dp(8), 0, Ui.dp(2));
        LinearLayout lt = Ui.vbox(c);
        lt.addView(Ui.text(c, label, 13, Ui.TXT, true));
        if (!sub.isEmpty()) lt.addView(Ui.text(c, sub, 11, Ui.MUT, false));
        top.addView(lt, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        final View sw = new View(c);
        final EditText hex = Ui.input(c, "rrggbb");
        hex.setSingleLine(true);
        hex.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
        top.addView(sw, Ui.lp(Ui.dp(28), Ui.dp(28), 0, 0, 8, 0));
        top.addView(hex, new LinearLayout.LayoutParams(Ui.dp(110), Ui.WRAP));
        box.addView(top);
        LinearLayout sws = Ui.hbox(c);
        for (final int col : SWATCHES) {
            View v = new View(c);
            v.setBackground(Ui.shape(col, 14, Ui.LINE));
            v.setOnClickListener(x -> hex.setText(QrGeo.hex(col).substring(1)));
            sws.addView(v, Ui.lp(Ui.dp(26), Ui.dp(26), 0, 0, 8, 0));
        }
        box.addView(sws, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 0));
        colorFields.put(key, hex);
        hex.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) {
                String t = s.toString().trim().replace("#", "");
                if (!t.matches("[0-9a-fA-F]{6}")) return;
                int col = 0xFF000000 | Integer.parseInt(t, 16);
                sw.setBackground(Ui.shape(col, 14, Ui.LINE));
                switch (key) { case "dot": st.dot = col; break; case "bg": st.bg = col; break; case "finder": st.finder = col; break; case "finderDot": st.finderDot = col; break; default: st.gradEnd = col; }
                if (!loadingFields) renderQr();
            }
            public void afterTextChanged(Editable s) { }
        });
        return box;
    }

    /** A labelled row of option chips bound to one setting. */
    private View choice(String label, final String[][] opts, final String key) {
        LinearLayout box = Ui.vbox(c);
        box.addView(fieldLabel(label));
        final LinearLayout row = Ui.hbox(c);
        final TextView[] chips = new TextView[opts.length];
        final Runnable sync = () -> {
            String cur = current(key);
            for (int i = 0; i < opts.length; i++) restyle(chips[i], opts[i][0].equals(cur));
            boolean locked = key.equals("correction") && st.hasLogo;
            for (TextView t : chips) t.setAlpha(locked ? .5f : 1f);
        };
        for (int i = 0; i < opts.length; i++) {
            final String val = opts[i][0];
            chips[i] = Ui.chip(c, opts[i][1], false);
            chips[i].setOnClickListener(v -> {
                if (key.equals("correction") && st.hasLogo) return;
                setOption(key, val); sync.run(); renderQr();
            });
            row.addView(chips[i]);
        }
        syncs.add(sync);
        sync.run();
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(row);
        box.addView(hs);
        return box;
    }
    private String current(String key) {
        switch (key) {
            case "dotStyle": return st.dotStyle;
            case "finderStyle": return st.finderStyle;
            case "finderDotStyle": return st.finderDotStyle;
            case "correction": return CORRECTION[st.correction][0];
            default: return String.valueOf(exportSize);
        }
    }
    private void setOption(String key, String val) {
        switch (key) {
            case "dotStyle": st.dotStyle = val; break;
            case "finderStyle": st.finderStyle = val; break;
            case "finderDotStyle": st.finderDotStyle = val; break;
            case "correction": for (int i = 0; i < 4; i++) if (CORRECTION[i][0].equals(val)) st.correction = i; break;
            default: exportSize = Integer.parseInt(val);
        }
    }

    private void applyBuiltin(String[] p) {
        loadingFields = true;
        colorFields.get("dot").setText(p[1]); colorFields.get("bg").setText(p[2]);
        colorFields.get("finder").setText(p[3]); colorFields.get("finderDot").setText(p[4]);
        st.dotStyle = p[5]; st.finderStyle = p[6]; st.finderDotStyle = p[7];
        st.gradient = p[8].equals("1"); colorFields.get("gradEnd").setText(p[9]);
        setOption("correction", p[10]);
        st.margin = Integer.parseInt(p[11]);
        applyLoaded();
    }
    private void applyLoaded() {
        if (logoBmp != null) { correctionBeforeLogo = st.correction; st.correction = Qr.H; }
        marginBar.setProgress(st.margin / 4);
        marginLabel.setText("Quiet zone: " + st.margin + " px");
        gradientRow.setVisibility(st.gradient ? View.VISIBLE : View.GONE);
        loadingFields = false;
        // the gradient toggle chip is the sibling just above gradientRow
        View prev = qrPanel.getChildAt(qrPanel.indexOfChild(gradientRow) - 1);
        if (prev instanceof LinearLayout && ((LinearLayout) prev).getChildCount() > 1) {
            View t = ((LinearLayout) prev).getChildAt(1);
            if (t instanceof TextView) { ((TextView) t).setText(st.gradient ? "On" : "Off"); restyle((TextView) t, st.gradient); }
        }
        for (Runnable r : syncs) r.run();
        renderQr();
    }

    private JSONArray savedPresets() {
        try { return new JSONArray(Store.get("qr_presets", "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    private void drawPresets() {
        presetRow.removeAllViews();
        for (final String[] b : BUILTIN) {
            TextView ch = Ui.chip(c, b[0], false);
            ch.setOnClickListener(v -> applyBuiltin(b));
            presetRow.addView(ch);
        }
        final JSONArray saved = savedPresets();
        for (int i = 0; i < saved.length(); i++) {
            final JSONObject o = saved.optJSONObject(i);
            if (o == null || o.optJSONObject("settings") == null) continue;
            TextView ch = Ui.chip(c, "★ " + o.optString("name"), false);
            final int idx = i;
            ch.setOnClickListener(v -> {
                JSONObject s = o.optJSONObject("settings");
                applyBuiltin(new String[]{o.optString("name"), s.optString("dot", "172033"), s.optString("bg", "ffffff"), s.optString("finder", "2563eb"), s.optString("finderDot", "172033"),
                    s.optString("dotStyle", "rounded"), s.optString("finderStyle", "extra-rounded"), s.optString("finderDotStyle", "dot"), s.optBoolean("gradient") ? "1" : "0",
                    s.optString("gradientColor", "38bdf8"), s.optString("correction", "M"), String.valueOf(s.optInt("margin", 16))});
            });
            ch.setOnLongClickListener(v -> {
                new Popup.Builder(a).setTitle("Delete preset?").setMessage(o.optString("name"))
                    .setPositiveButton("Delete", (d, w) -> {
                        JSONArray n = new JSONArray();
                        JSONArray cur = savedPresets();
                        for (int k = 0; k < cur.length(); k++) if (k != idx) n.put(cur.opt(k));
                        Store.put("qr_presets", n.toString()); drawPresets();
                    }).setNegativeButton("Cancel", null).show();
                return true;
            });
            presetRow.addView(ch);
        }
    }
    private void savePreset() {
        String name = presetName.getText().toString().trim();
        if (name.isEmpty()) { qrStatus.setText("Enter a name for this preset."); return; }
        try {
            JSONObject s = new JSONObject();
            s.put("dot", QrGeo.hex(st.dot).substring(1)).put("bg", QrGeo.hex(st.bg).substring(1)).put("finder", QrGeo.hex(st.finder).substring(1)).put("finderDot", QrGeo.hex(st.finderDot).substring(1));
            s.put("dotStyle", st.dotStyle).put("finderStyle", st.finderStyle).put("finderDotStyle", st.finderDotStyle).put("gradient", st.gradient);
            s.put("gradientColor", QrGeo.hex(st.gradEnd).substring(1)).put("correction", CORRECTION[logoBmp != null ? correctionBeforeLogo : st.correction][0]).put("margin", st.margin);
            JSONArray old = savedPresets(), n = new JSONArray();
            n.put(new JSONObject().put("name", name.length() > 32 ? name.substring(0, 32) : name).put("settings", s));
            for (int i = 0; i < old.length() && n.length() < 20; i++) if (!name.equals(old.optJSONObject(i).optString("name"))) n.put(old.get(i));
            Store.put("qr_presets", n.toString());
            presetName.setText(""); drawPresets(); qrStatus.setText("Preset saved on this device.");
        } catch (Exception e) { qrStatus.setText("Could not save the preset."); }
    }

    private void pickLogo() {
        a.pickFile("image/*", uri -> async(() -> {
            String mime = c.getContentResolver().getType(uri);
            if (mime == null || !(mime.equals("image/png") || mime.equals("image/jpeg") || mime.equals("image/webp"))) throw new Exception("Choose a PNG, JPG or WebP image.");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); if (bo.size() > 512 * 1024) throw new Exception("The logo must be 512 KB or smaller."); }
            }
            byte[] bytes = bo.toByteArray();
            Bitmap bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bm == null) throw new Exception("Could not read the selected logo.");
            return new Object[]{bm, "data:" + mime + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)};
        }, (res, e) -> {
            if (e != null) { qrStatus.setText(msg(e)); return; }
            if (logoBmp == null) correctionBeforeLogo = st.correction;
            logoBmp = (Bitmap) res[0];
            st.hasLogo = true; st.logoDataUrl = (String) res[1]; st.correction = Qr.H;
            for (Runnable r : syncs) r.run();
            renderQr();
        }));
    }
    private void clearLogo() {
        if (logoBmp == null) return;
        logoBmp = null; st.hasLogo = false; st.logoDataUrl = "";
        st.correction = correctionBeforeLogo;
        for (Runnable r : syncs) r.run();
        renderQr();
    }

    private void renderQr() {
        if (qrData == null) return;
        st.caption = qrCaption.getText().toString();
        captionPreview.setText(st.captionOn ? st.caption.trim() : "");
        String data = qrData.getText().toString().trim();
        if (data.isEmpty()) { preview.setImageDrawable(null); qrStatus.setText("Enter a URL or text to generate a QR code."); return; }
        try {
            preview.setImageBitmap(bitmap(data, Math.min(Ui.dp(340), 900), false));
            qrStatus.setText("Live preview · generated on your phone");
        } catch (Exception e) { preview.setImageDrawable(null); qrStatus.setText(e.getMessage() == null ? "The QR code could not be generated." : e.getMessage()); }
    }

    private Bitmap bitmap(String data, int px, boolean withCaption) {
        QrGeo.Style s = st.copy();
        Qr q = Qr.encode(data, s.hasLogo ? Qr.H : s.correction);
        double aspect = logoBmp == null ? 1 : (double) logoBmp.getWidth() / logoBmp.getHeight();
        QrGeo.Layout L = QrGeo.layout(q, s, px, aspect);
        String cap = withCaption && s.captionOn ? s.caption.trim() : "";
        int band = cap.isEmpty() ? 0 : QrGeo.BAND;
        Bitmap bm = Bitmap.createBitmap(px, px + band, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        cv.drawColor(s.bg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        if (s.gradient) p.setShader(new LinearGradient((float) L.margin, 0, (float) (L.margin + L.inner), 0, s.dot, s.gradEnd, Shader.TileMode.CLAMP));
        else p.setColor(s.dot);
        cv.drawPath(path(L.dots, false), p);
        p.setShader(null);
        p.setColor(s.finder);
        cv.drawPath(path(L.rings, true), p);
        p.setColor(s.finderDot);
        cv.drawPath(path(L.centers, false), p);
        if (s.hasLogo && logoBmp != null && L.logoW > 0) {
            Paint lp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            cv.drawBitmap(logoBmp, null, new RectF((float) L.logoX, (float) L.logoY, (float) (L.logoX + L.logoW), (float) (L.logoY + L.logoW / aspect)), lp);
        }
        if (!cap.isEmpty()) {
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(s.dot); tp.setFakeBoldText(true); tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(Math.max(16, Math.round(px / 34f)));
            tp.setLetterSpacing(0.06f);
            float y = px + band / 2f - (tp.ascent() + tp.descent()) / 2f;
            cv.drawText(cap, px / 2f, y, tp);
        }
        return bm;
    }
    private static Path path(List<double[]> shapes, boolean evenOdd) {
        Path p = new Path();
        if (evenOdd) p.setFillType(Path.FillType.EVEN_ODD);
        for (double[] s : shapes) {
            if (s[0] == 1) p.addCircle((float) s[1], (float) s[2], (float) s[3], Path.Direction.CW);
            else p.addRoundRect(new RectF((float) s[1], (float) s[2], (float) (s[1] + s[3]), (float) (s[2] + s[4])),
                new float[]{(float) s[5], (float) s[5], (float) s[6], (float) s[6], (float) s[7], (float) s[7], (float) s[8], (float) s[8]}, Path.Direction.CW);
        }
        return p;
    }

    private void export(final String ext, final boolean share) {
        final String data = qrData.getText().toString().trim();
        if (data.isEmpty()) { toast("Enter content for the QR code first."); return; }
        st.caption = qrCaption.getText().toString();
        final int size = exportSize;
        final double aspect = logoBmp == null ? 1 : (double) logoBmp.getWidth() / logoBmp.getHeight();
        final QrGeo.Style snap = st.copy();
        async(() -> {
            byte[] bytes;
            String mime;
            if (ext.equals("svg")) {
                Qr q = Qr.encode(data, snap.hasLogo ? Qr.H : snap.correction);
                bytes = QrGeo.svg(q, snap, size, aspect).getBytes("UTF-8"); mime = "image/svg+xml";
            } else {
                Bitmap bm = bitmap(data, size, true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.PNG, 100, bo);
                bytes = bo.toByteArray(); mime = "image/png";
            }
            return saveDownload("360-qr-" + System.currentTimeMillis() + "." + ext, mime, bytes);
        }, (res, e) -> {
            if (e != null || res == null) { toast(e == null ? "Could not save the file." : msg(e)); return; }
            toast(res instanceof Uri ? "Saved to Downloads" : "Saved: " + res);
            if (share && res instanceof Uri) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/png"); i.putExtra(Intent.EXTRA_STREAM, (Uri) res); i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(Intent.createChooser(i, "Share QR code"));
            } else if (share) {
                Intent i = new Intent(Intent.ACTION_SEND); i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT, data);
                a.startActivity(Intent.createChooser(i, "Share link"));
            }
        });
    }
    /** Android 10+ saves to Downloads without any permission; older phones get the app's own downloads folder. */
    private Object saveDownload(String name, String mime, byte[] bytes) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) throw new Exception("Could not create the file.");
            try (OutputStream o = c.getContentResolver().openOutputStream(u)) { o.write(bytes); }
            return u;
        }
        java.io.File dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) throw new Exception("No storage available.");
        java.io.File f = new java.io.File(dir, name);
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(bytes); }
        return f.getAbsolutePath();
    }

    /* ─────────── My Links (administrators) ─────────── */
    private void buildManage() {
        managePanel.addView(Ui.text(c, "Links created through Short.io for the 360 short domains. This tab needs an administrator account.", 12.5f, Ui.MUT, false));
        LinearLayout r = Ui.hbox(c);
        TextView rf = Ui.chip(c, "Refresh links", false);
        rf.setOnClickListener(v -> loadLinks(false));
        r.addView(rf);
        managePanel.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 6));
        managerStatus = Ui.text(c, "Sign in with an administrator account to load links.", 12.5f, Ui.MUT, false);
        managePanel.addView(managerStatus);
        linkList = Ui.vbox(c);
        managePanel.addView(linkList, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        loadMore = Ui.chip(c, "Load more", false);
        loadMore.setVisibility(View.GONE);
        loadMore.setOnClickListener(v -> loadLinks(true));
        managePanel.addView(loadMore);
    }
    @Override void onAuth() { linksLoaded = false; if (managePanel != null && managePanel.getVisibility() == View.VISIBLE) loadLinks(false); }

    private static JSONObject jo(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) { }
        return o;
    }
    private void status(String m, boolean err) { managerStatus.setText(m); managerStatus.setTextColor(err ? Ui.BAD : Ui.MUT); }

    private void loadLinks(final boolean append) {
        if (linksLoading) return;
        if (!Auth.signedIn()) { status("Sign in with an active 360 administrator account to manage links.", true); return; }
        linksLoading = true;
        status("Loading Short.io links…", false);
        final String token = append ? nextToken : "";
        async(() -> Api.fn("shortio-manager", "POST", null, new JSONObject().put("action", "list").put("pageToken", token)), (j, e) -> {
            linksLoading = false;
            if (e != null) { status(msg(e), true); return; }
            if (!append) links.clear();
            JSONArray arr = j.optJSONArray("links");
            for (int i = 0; arr != null && i < arr.length(); i++) if (arr.optJSONObject(i) != null) links.add(arr.optJSONObject(i));
            nextToken = j.isNull("nextPageToken") ? "" : J.s(j, "nextPageToken");
            linksLoaded = true;
            drawLinks();
            status((j.optInt("count", links.size())) + " links found across your 360 short domains", false);
        });
    }

    private void drawLinks() {
        linkList.removeAllViews();
        for (final JSONObject lk : links) {
            LinearLayout cd = Ui.card(c);
            final boolean archived = lk.optBoolean("archived");
            cd.setAlpha(archived ? .65f : 1f);
            LinearLayout top = Ui.hbox(c);
            LinearLayout lt = Ui.vbox(c);
            lt.addView(Ui.text(c, J.s(lk, "title").isEmpty() ? (J.s(lk, "path").isEmpty() ? "Untitled link" : J.s(lk, "path")) : J.s(lk, "title"), 15, Ui.TXT, true));
            TextView u = Ui.text(c, J.s(lk, "url"), 13, Ui.ACC, false);
            u.setOnClickListener(v -> a.openExternal(J.s(lk, "url")));
            lt.addView(u);
            top.addView(lt, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            top.addView(Ui.text(c, archived ? "Archived" : "Active", 11, Ui.MUT, true));
            cd.addView(top);
            cd.addView(Ui.text(c, J.s(lk, "destination"), 12, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
            String created = J.s(lk, "createdAt");
            if (created.length() >= 10) cd.addView(Ui.text(c, created.substring(0, 10), 11, Ui.MUT, false));
            LinearLayout acts = Ui.hbox(c);
            TextView qr = Ui.chip(c, "QR code", false), ed = Ui.chip(c, "Edit", false), ar = Ui.chip(c, archived ? "Restore" : "Archive", false);
            qr.setOnClickListener(v -> { qrData.setText(J.s(lk, "url")); setTab(1); });
            ed.setOnClickListener(v -> editLink(lk));
            ar.setOnClickListener(v -> new Popup.Builder(a).setTitle((archived ? "Restore" : "Archive") + " this link?").setMessage(J.s(lk, "url"))
                .setPositiveButton(archived ? "Restore" : "Archive", (d, w) -> update(jo("archived", !archived), lk, archived ? "Link restored." : "Link archived."))
                .setNegativeButton("Cancel", null).show());
            acts.addView(qr); acts.addView(ed); acts.addView(ar);
            cd.addView(acts, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
            linkList.addView(cd);
        }
        loadMore.setVisibility(nextToken.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void editLink(final JSONObject lk) {
        LinearLayout box = Ui.vbox(c);
        box.addView(fieldLabel("Link title"));
        final EditText t = Ui.input(c, "Link title"); t.setText(J.s(lk, "title")); box.addView(t);
        box.addView(fieldLabel("Short slug"));
        final EditText p = Ui.input(c, "Short slug"); p.setText(J.s(lk, "path")); box.addView(p);
        box.addView(fieldLabel("Destination URL"));
        final EditText d = Ui.input(c, "https://"); d.setText(J.s(lk, "destination")); d.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI); box.addView(d);
        new Popup.Builder(a).setTitle("Edit link").setView(box)
            .setPositiveButton("Save", (dlg, w) -> {
                String dest = d.getText().toString().trim();
                if (!validUrl(dest)) { status("Destination must be a valid HTTP or HTTPS URL.", true); return; }
                update(jo("title", t.getText().toString().trim(), "path", p.getText().toString().trim(), "destination", dest), lk, "Link updated.");
            }).setNegativeButton("Cancel", null).show();
    }

    private void update(final JSONObject fields, final JSONObject lk, final String done) {
        status("Saving…", false);
        async(() -> {
            JSONObject body = new JSONObject().put("action", "update").put("linkId", J.s(lk, "id"));
            java.util.Iterator<String> it = fields.keys();
            while (it.hasNext()) { String k = it.next(); body.put(k, fields.get(k)); }
            return Api.fn("shortio-manager", "POST", null, body);
        }, (j, e) -> {
            if (e != null) { status(msg(e), true); return; }
            status(done, false);
            loadLinks(false);
        });
    }
}
