package com.search360.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/* ═════════════════════════ News ═════════════════════════ */
final class NewsScreen extends Screen {
    private static final String[][] TOPICS = {
        {"Top", "top news today"}, {"World", "world news today"}, {"Tech", "technology news today"},
        {"Business", "business news today"}, {"Science", "science news today"}, {"Sports", "sports news today"}, {"Health", "health news today"},
    };
    private LinearLayout list;
    private int topic = 0;
    @Override String title() { return "News"; }

    @Override View build() {
        LinearLayout l = col();
        final LinearLayout chips = Ui.hbox(c);
        for (int i = 0; i < TOPICS.length; i++) {
            final int idx = i;
            TextView ch = Ui.chip(c, TOPICS[i][0], i == topic);
            ch.setOnClickListener(v -> {
                topic = idx;
                for (int k = 0; k < chips.getChildCount(); k++) {
                    TextView t = (TextView) chips.getChildAt(k);
                    boolean on = k == idx;
                    t.setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
                    t.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
                }
                load();
            });
            chips.addView(ch);
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(chips);
        l.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
        list = Ui.vbox(c);
        l.addView(list);
        load();
        return scroll(l);
    }

    private void load() {
        list.removeAllViews(); list.addView(Ui.loading(c));
        final String q = TOPICS[topic][1];
        async(() -> Api.fn("search", "POST", null, new JSONObject().put("q", q).put("tab", "news")), (j, e) -> {
            list.removeAllViews();
            if (e != null) { list.addView(Ui.state(c, "alert", "Couldn't load news", msg(e))); return; }
            JSONArray arr = j.optJSONArray("news");
            if (arr == null || arr.length() == 0) { list.addView(Ui.state(c, "news", "No stories right now", "Try another topic.")); return; }
            for (int i = 0; i < arr.length(); i++) list.addView(row(arr.optJSONObject(i)));
        });
    }

    private View row(final JSONObject o) {
        LinearLayout r = Ui.hbox(c);
        r.setGravity(Gravity.TOP);
        r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
        r.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 9));
        LinearLayout b = Ui.vbox(c);
        b.addView(Ui.text(c, J.s(o, "title"), 15, Ui.TXT, true));
        String meta = J.s(o, "source") + (J.s(o, "age").isEmpty() ? "" : "  \u2022  " + J.s(o, "age"));
        b.addView(Ui.text(c, meta, 12, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
        String d = J.s(o, "desc");
        if (!d.isEmpty()) { TextView t = Ui.text(c, d, 13, Ui.MUT, false); t.setMaxLines(3); t.setEllipsize(android.text.TextUtils.TruncateAt.END); b.addView(t, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0)); }
        r.addView(b, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        String th = J.s(o, "thumb");
        if (!th.isEmpty()) {
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.shape(Ui.LINE, 10, 0));
            iv.setClipToOutline(true);
            r.addView(iv, Ui.lp(Ui.dp(84), Ui.dp(84), 12, 0, 0, 0));
            Img.load(th, iv);
        }
        r.setOnClickListener(v -> a.push(new ReaderScreen(J.s(o, "url"), J.s(o, "title"))));
        return r;
    }
}

/* ═════════════════════════ Stocks ═════════════════════════ */
final class LineChartView extends View {
    double[][] series = new double[0][];
    int[] colors = new int[0];
    String[] xLabels = new String[0];
    boolean bars;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), txt = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint();
    private int touch = -1;

    LineChartView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE); line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        grid.setColor(Ui.LINE); grid.setStrokeWidth(Ui.dp(1));
        txt.setColor(Ui.MUT); txt.setTextSize(Ui.dp(10.5f));
    }
    void set(double[][] s, int[] col, String[] x) { series = s; colors = col; xLabels = x; touch = -1; invalidate(); }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        if (series.length == 0 || series[0].length < 2) {
            txt.setTextAlign(Paint.Align.CENTER);
            cv.drawText("No chart data", getWidth() / 2f, getHeight() / 2f, txt);
            return;
        }
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (double[] s : series) for (double v : s) if (!Double.isNaN(v)) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
        if (lo == Double.MAX_VALUE) return;
        if (hi - lo < 1e-9) { hi += 1; lo -= 1; }
        double pad = (hi - lo) * 0.06; lo -= pad; hi += pad;
        float l = Ui.dp(6), r = Ui.dp(44), t = Ui.dp(8), b = Ui.dp(22);
        float w = getWidth() - l - r, h = getHeight() - t - b;
        txt.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i <= 3; i++) {
            float y = t + h * i / 3f;
            cv.drawLine(l, y, l + w, y, grid);
            cv.drawText(fmt(hi - (hi - lo) * i / 3.0), l + w + Ui.dp(4), y + Ui.dp(4), txt);
        }
        int n = series[0].length;
        for (int si = 0; si < series.length; si++) {
            double[] s = series[si];
            Path p = new Path(); boolean started = false; float lastX = 0, firstX = 0;
            for (int i = 0; i < s.length; i++) {
                if (Double.isNaN(s[i])) continue;
                float x = l + w * i / (float) (n - 1), y = t + (float) (h * (hi - s[i]) / (hi - lo));
                if (!started) { p.moveTo(x, y); firstX = x; started = true; } else p.lineTo(x, y);
                lastX = x;
            }
            if (!started) continue;
            if (si == 0 && bars) {
                float bw = Math.max(Ui.dp(3), w / n * 0.55f);
                fill.setShader(null); fill.setColor((colors[0] & 0x00FFFFFF) | 0x88000000);
                for (int i = 0; i < s.length; i++) {
                    if (Double.isNaN(s[i])) continue;
                    float x = l + w * i / (float) (n - 1), y = t + (float) (h * (hi - s[i]) / (hi - lo));
                    cv.drawRect(x - bw / 2, y, x + bw / 2, t + h, fill);
                }
                continue;
            }
            if (si == 0) {
                Path f = new Path(p);
                f.lineTo(lastX, t + h); f.lineTo(firstX, t + h); f.close();
                fill.setShader(new LinearGradient(0, t, 0, t + h, (colors[0] & 0x00FFFFFF) | 0x44000000, (colors[0] & 0x00FFFFFF), Shader.TileMode.CLAMP));
                cv.drawPath(f, fill);
            }
            line.setColor(colors[si]); line.setStrokeWidth(Ui.dp(si == 0 ? 2f : 1.4f));
            cv.drawPath(p, line);
        }
        txt.setTextAlign(Paint.Align.LEFT);
        if (xLabels.length >= 3) {
            cv.drawText(xLabels[0], l, getHeight() - Ui.dp(5), txt);
            txt.setTextAlign(Paint.Align.CENTER);
            cv.drawText(xLabels[1], l + w / 2, getHeight() - Ui.dp(5), txt);
            txt.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(xLabels[2], l + w, getHeight() - Ui.dp(5), txt);
        }
        if (touch >= 0 && touch < n && !Double.isNaN(series[0][touch])) {
            float x = l + w * touch / (float) (n - 1), y = t + (float) (h * (hi - series[0][touch]) / (hi - lo));
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG); g.setColor(Ui.MUT); g.setStrokeWidth(Ui.dp(1));
            cv.drawLine(x, t, x, t + h, g);
            g.setColor(colors[0]); cv.drawCircle(x, y, Ui.dp(4), g);
            txt.setColor(Ui.TXT); txt.setTextAlign(x > getWidth() / 2f ? Paint.Align.RIGHT : Paint.Align.LEFT);
            cv.drawText(fmt(series[0][touch]), x + (x > getWidth() / 2f ? -Ui.dp(8) : Ui.dp(8)), t + Ui.dp(12), txt);
            txt.setColor(Ui.MUT);
        }
    }
    static String fmt(double v) { return Math.abs(v) >= 1000 ? String.format(Locale.US, "%.0f", v) : String.format(Locale.US, "%.2f", v); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (series.length == 0 || series[0].length < 2) return false;
        getParent().requestDisallowInterceptTouchEvent(true);
        float l = Ui.dp(6), w = getWidth() - l - Ui.dp(44);
        touch = Math.max(0, Math.min(series[0].length - 1, Math.round((e.getX() - l) / w * (series[0].length - 1))));
        if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) touch = -1;
        invalidate();
        return true;
    }
}

final class StocksScreen extends Screen {
    private static final String[] WATCH = {"AAPL", "MSFT", "GOOGL", "AMZN", "NVDA", "TSLA", "META", "SPY"};
    private static final String[] RANGES = {"1d", "5d", "1mo", "6mo", "1y", "5y", "max"};
    private String symbol, range;
    private LinearLayout out, sugg, chipRow;
    private int req = 0;
    private final java.util.LinkedHashMap<String, String> saved = new java.util.LinkedHashMap<>();
    private String company = "", lastSym = "";
    private double lastPrice = Double.NaN;
    private TextView updated, saveBtn;
    private final Handler tick = new Handler(Looper.getMainLooper());
    private final Runnable auto = new Runnable() { @Override public void run() { if (alive) { load(true); tick.postDelayed(this, 60000); } } };
    @Override String title() { return "Stocks"; }
    @Override void onDestroy() { tick.removeCallbacks(auto); super.onDestroy(); }
    @Override void onAuth() { loadSaved(); }

    @Override View build() {
        symbol = Store.get("st_sym", "AAPL"); range = Store.get("st_rng", "6mo");
        LinearLayout l = col();
        final EditText q = Ui.input(c, "Search a company or ticker");
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        sugg = Ui.vbox(c);
        q.setOnEditorActionListener((v, id, e) -> { String s = q.getText().toString().trim(); if (!s.isEmpty()) lookup(s); return true; });
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] pending = new Runnable[1];
        q.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a1, int b, int c1) { }
            public void onTextChanged(CharSequence s, int a1, int b, int c1) { }
            public void afterTextChanged(android.text.Editable s) {
                if (pending[0] != null) h.removeCallbacks(pending[0]);
                final String t = s.toString().trim();
                if (t.length() < 2) { sugg.removeAllViews(); return; }
                pending[0] = () -> suggest(t);
                h.postDelayed(pending[0], 300);
            }
        });
        l.addView(q);
        l.addView(sugg);
        chipRow = Ui.hbox(c);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(chipRow);
        l.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));
        drawChips();
        LinearLayout bar = Ui.hbox(c);
        updated = Ui.text(c, "", 12, Ui.MUT, false);
        bar.addView(updated, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView rf = Ui.chip(c, "Refresh", false);
        rf.setOnClickListener(v -> load(true));
        bar.addView(rf);
        l.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));
        out = Ui.vbox(c);
        l.addView(out);
        loadSaved();
        load(false);
        tick.postDelayed(auto, 60000);       // the website refreshes the quote every minute while the page is open
        return scroll(l);
    }

    private void drawChips() {
        chipRow.removeAllViews();
        for (final String w : WATCH) { TextView ch = Ui.chip(c, w, w.equals(symbol)); ch.setOnClickListener(v -> { symbol = w; load(false); }); chipRow.addView(ch); }
        for (final String w : saved.keySet()) {
            if (java.util.Arrays.asList(WATCH).contains(w)) continue;
            TextView ch = Ui.chip(c, "\u2605 " + w, w.equals(symbol));
            ch.setOnClickListener(v -> { symbol = w; load(false); });
            chipRow.addView(ch);
        }
    }

    // saved stocks live in the same Supabase table as the website (stock_bookmarks), so they follow the account
    private void loadSaved() {
        if (!Auth.signedIn()) { saved.clear(); if (chipRow != null) drawChips(); return; }
        async(() -> Api.rest("GET", "stock_bookmarks?select=symbol,company_name&user_id=eq." + Http.enc(Auth.userId) + "&order=created_at.asc", null, true), (rows, e) -> {
            if (e != null || rows == null) return;
            saved.clear();
            for (int i = 0; i < rows.length(); i++) { JSONObject o = rows.optJSONObject(i); if (o != null) saved.put(J.s(o, "symbol"), J.s(o, "company_name", J.s(o, "symbol"))); }
            drawChips(); styleSave();
        });
    }
    private void styleSave() {
        if (saveBtn == null) return;
        boolean on = saved.containsKey(symbol);
        saveBtn.setText(on ? "\u2605 Saved" : "\u2606 Save stock");
        saveBtn.setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
        saveBtn.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
    }
    private void toggleSave() {
        if (!Auth.signedIn()) { toast("Sign in to save stocks."); a.push(new AccountScreen()); return; }
        final String sym = symbol, name = company.isEmpty() ? symbol : company;
        final boolean was = saved.containsKey(sym);
        if (saveBtn != null) saveBtn.setEnabled(false);
        async(() -> {
            if (was) Api.rest("DELETE", "stock_bookmarks?user_id=eq." + Http.enc(Auth.userId) + "&symbol=eq." + Http.enc(sym), null, false);
            else {
                try { Api.rest("POST", "stock_bookmarks", new JSONObject().put("user_id", Auth.userId).put("symbol", sym).put("company_name", name), false); }
                catch (Api.ApiError ex) { if (ex.code != 409) throw ex; }      // already saved elsewhere
            }
            return Boolean.TRUE;
        }, (ok, e) -> {
            if (saveBtn != null) saveBtn.setEnabled(true);
            if (e != null) { toast("Could not save"); return; }
            if (was) saved.remove(sym); else saved.put(sym, name);
            drawChips(); styleSave();
        });
    }

    private void lookup(String s) {
        if (s.matches("^[A-Za-z.\\-^=]{1,8}$")) { symbol = s.toUpperCase(Locale.US); sugg.removeAllViews(); a.hideKeyboard(); load(false); }
        else suggest(s);
    }

    private void suggest(final String q) {
        async(() -> Api.fn("stock-data", "GET", "action=search&q=" + Http.enc(q), null), (j, e) -> {
            sugg.removeAllViews();
            if (e != null || j == null) return;
            JSONArray arr = j.optJSONArray("quotes");
            if (arr == null) return;
            LinearLayout box = Ui.vbox(c);
            box.setBackground(Ui.shape(Ui.CARD, 12, Ui.LINE));
            box.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
            for (int i = 0; i < Math.min(6, arr.length()); i++) {
                final JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                TextView t = Ui.text(c, J.s(o, "symbol") + "  \u2022  " + J.s(o, "name") + (J.s(o, "exchange").isEmpty() ? "" : "  (" + J.s(o, "exchange") + ")"), 14, Ui.TXT, false);
                t.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
                t.setBackground(Ui.ripple(null)); t.setClickable(true);
                t.setOnClickListener(v -> { symbol = J.s(o, "symbol"); sugg.removeAllViews(); a.hideKeyboard(); load(false); });
                box.addView(t);
            }
            if (box.getChildCount() > 0) sugg.addView(box);
        });
    }

    private void load(final boolean silent) {
        Store.put("st_sym", symbol); Store.put("st_rng", range);
        if (chipRow != null) drawChips();
        final boolean keep = silent && out.getChildCount() > 0;
        if (!keep) { out.removeAllViews(); out.addView(Ui.loading(c)); }
        final int my = ++req; final String sym = symbol, rg = range;
        async(() -> Api.fn("stock-data", "GET", "symbol=" + Http.enc(sym) + "&range=" + Http.enc(rg), null), (d, e) -> {
            if (my != req) return;
            if (e != null) {
                if (keep) { updated.setText("Refresh failed \u2022 showing the last available data"); return; }
                out.removeAllViews(); out.addView(Ui.state(c, "alert", "Couldn't load " + sym, msg(e))); return;
            }
            out.removeAllViews();
            render(d);
            updated.setText("Updated " + android.text.format.DateFormat.getTimeFormat(c).format(new Date()) + " \u2022 refreshes every minute");
        });
    }

    private static String num(double v, int dec) { return Double.isNaN(v) ? "\u2014" : String.format(Locale.US, "%,." + dec + "f", v); }
    private static String compact(double v) {
        if (Double.isNaN(v)) return "\u2014";
        double a = Math.abs(v);
        if (a >= 1e12) return String.format(Locale.US, "%.2fT", v / 1e12);
        if (a >= 1e9) return String.format(Locale.US, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.US, "%.2fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.US, "%.1fK", v / 1e3);
        return String.format(Locale.US, "%.0f", v);
    }
    private static String pct(double v, boolean already) { if (Double.isNaN(v)) return "\u2014"; double x = already ? v : v * 100; return (x >= 0 ? "+" : "") + String.format(Locale.US, "%.2f%%", x); }
    private static double dbl(JSONObject o, String k) { return o.isNull(k) ? Double.NaN : o.optDouble(k, Double.NaN); }

    private void render(JSONObject d) {
        LinearLayout hd = Ui.card(c);
        hd.addView(Ui.text(c, J.s(d, "companyName") + (J.s(d, "exchangeName").isEmpty() ? "" : "  \u2022  " + J.s(d, "exchangeName")), 13, Ui.MUT, false));
        LinearLayout sr = Ui.hbox(c);
        sr.addView(Ui.text(c, J.s(d, "symbol"), 12, Ui.MUT, true), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        company = J.s(d, "companyName", J.s(d, "symbol"));
        saveBtn = Ui.chip(c, "", false);
        saveBtn.setOnClickListener(v -> toggleSave());
        sr.addView(saveBtn);
        hd.addView(sr);
        styleSave();
        double last = dbl(d, "lastClose"), ch = dbl(d, "changePct");
        String sym0 = J.s(d, "symbol", symbol);
        RollPriceView rp = new RollPriceView(c);
        int dir = (!Double.isNaN(lastPrice) && sym0.equals(lastSym)) ? (last > lastPrice ? 1 : last < lastPrice ? -1 : 0) : 0;
        rp.set(num(last, 2), J.s(d, "currency").isEmpty() ? "" : " " + J.s(d, "currency"), dir);
        lastSym = sym0; lastPrice = last;
        hd.addView(rp, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
        hd.addView(Ui.text(c, Double.isNaN(ch) ? "\u2014" : (ch >= 0 ? "Up " : "Down ") + pct(ch, true) + " today", 14, ch >= 0 ? Ui.OK : Ui.BAD, true));
        out.addView(hd);

        LinearLayout rg = Ui.hbox(c);
        for (final String r : RANGES) {
            TextView ch2 = Ui.chip(c, r.toUpperCase(Locale.US), r.equals(range));
            ch2.setOnClickListener(v -> { range = r; load(false); });
            rg.addView(ch2);
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(rg);
        out.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));

        JSONObject se = d.optJSONObject("series");
        if (se != null && se.optJSONArray("closes") != null) {
            double[] cl = arr(se.optJSONArray("closes")), s20 = arr(se.optJSONArray("sma20")), s50 = arr(se.optJSONArray("sma50"));
            JSONArray ts = se.optJSONArray("timestamps");
            String[] xl = new String[]{"", "", ""};
            if (ts != null && ts.length() > 2) {
                boolean intraday = range.equals("1d") || range.equals("5d");
                SimpleDateFormat f = new SimpleDateFormat(intraday ? "HH:mm" : (range.equals("5y") || range.equals("max") ? "MMM yy" : "MMM d"), Locale.getDefault());
                xl[0] = f.format(new Date(ts.optLong(0) * 1000)); xl[1] = f.format(new Date(ts.optLong(ts.length() / 2) * 1000)); xl[2] = f.format(new Date(ts.optLong(ts.length() - 1) * 1000));
            }
            LineChartView cv = new LineChartView(c);
            boolean hasMa = s20.length == cl.length && s50.length == cl.length;
            cv.set(hasMa ? new double[][]{cl, s20, s50} : new double[][]{cl}, hasMa ? new int[]{Ui.ACC, 0xFFF59E0B, 0xFFA21CAF} : new int[]{Ui.ACC}, xl);
            cv.setLayoutParams(Ui.lp(Ui.MATCH, Ui.dp(210), 0, 0, 0, 4));
            out.addView(cv);
            if (hasMa) {
                LinearLayout lg = Ui.hbox(c);
                lg.addView(Ui.text(c, "Close  ", 11, Ui.ACC, true)); lg.addView(Ui.text(c, "SMA 20  ", 11, 0xFFF59E0B, true)); lg.addView(Ui.text(c, "SMA 50", 11, 0xFFA21CAF, true));
                out.addView(lg);
            }
        }

        out.addView(Ui.label(c, "Key stats"));
        String[][] rows = {
            {"Day range", range(dbl(d, "dayLow"), dbl(d, "dayHigh"))}, {"52-week range", range(dbl(d, "fiftyTwoWeekLow"), dbl(d, "fiftyTwoWeekHigh"))},
            {"Market cap", compact(dbl(d, "marketCap"))}, {"Volume", compact(dbl(d, "volume"))}, {"Avg volume", compact(dbl(d, "avgVolume"))},
            {"P/E (TTM)", num(dbl(d, "peRatio"), 2)}, {"Forward P/E", num(dbl(d, "forwardPE"), 2)}, {"Beta", num(dbl(d, "beta"), 2)},
            {"Dividend yield", pct(dbl(d, "dividendYield"), false)}, {"Sector", J.s(d, "sector", "\u2014")}, {"Industry", J.s(d, "industry", "\u2014")},
        };
        out.addView(kv(rows));

        String rec = J.s(d, "recommendationKey", "");
        double tgt = dbl(d, "targetMeanPrice"), rgw = dbl(d, "revenueGrowth"), pm = dbl(d, "profitMargins");
        out.addView(Ui.label(c, "Analysts"));
        if (!rec.isEmpty() || !Double.isNaN(tgt) || !Double.isNaN(rgw) || !Double.isNaN(pm)) {
            out.addView(kv(new String[][]{{"Rating", rec.isEmpty() ? "\u2014" : rec.replace('_', ' ').toUpperCase(Locale.US)}, {"Target (avg)", num(tgt, 2)}, {"Revenue growth", pct(rgw, false)}, {"Profit margin", pct(pm, false)}}));
        } else {
            LinearLayout nc = Ui.card(c);
            nc.addView(Ui.text(c, "No analyst coverage data available for this symbol \u2014 this is expected for ETFs and index funds, which typically aren't covered by equity analysts.", 13, Ui.MUT, false));
            out.addView(nc);
        }
        JSONObject tech = d.optJSONObject("technical");
        if (tech != null) {
            out.addView(Ui.label(c, "Technical outlook"));
            String lab = J.s(tech, "outlookLabel", "Neutral / Mixed");
            LinearLayout card = Ui.card(c);
            card.addView(Ui.text(c, lab, 16, lab.contains("Bullish") ? Ui.OK : lab.contains("Bearish") ? Ui.BAD : Ui.WARN, true));
            GaugeView gv = new GaugeView(c);
            gv.pos = lab.contains("Bullish") ? 0.78f : lab.contains("Bearish") ? 0.22f : 0.5f;     // the website places the dot the same way
            card.addView(gv, Ui.lp(Ui.MATCH, Ui.dp(22), 0, 8, 0, 0));
            JSONArray sg = tech.optJSONArray("signals");
            if (sg != null) for (int i = 0; i < sg.length(); i++) card.addView(Ui.text(c, "\u2022 " + sg.optString(i), 13, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 6, 0, 0));
            out.addView(card);
        }
        out.addView(Ui.text(c, "Market data is delayed and for information only. Not investment advice.", 11.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
    }

    private static String range(double lo, double hi) { return Double.isNaN(lo) || Double.isNaN(hi) ? "\u2014" : num(lo, 2) + " \u2013 " + num(hi, 2); }
    private static double[] arr(JSONArray a) {
        if (a == null) return new double[0];
        double[] r = new double[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.isNull(i) ? Double.NaN : a.optDouble(i, Double.NaN);
        return r;
    }
    private View kv(String[][] rows) {
        LinearLayout box = Ui.card(c);
        for (int i = 0; i < rows.length; i++) {
            LinearLayout r = Ui.hbox(c);
            r.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
            r.addView(Ui.text(c, rows[i][0], 13, Ui.MUT, false), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            TextView v = Ui.text(c, rows[i][1], 13.5f, Ui.TXT, true);
            v.setGravity(Gravity.END);
            r.addView(v, new LinearLayout.LayoutParams(0, Ui.WRAP, 1.2f));
            box.addView(r);
        }
        return box;
    }
}

/** The price with its cents rolling up or down when the quote changes, like the website. */
final class RollPriceView extends View {
    private String prefix = "", cents = "00", suffix = "";
    private char[] from = new char[]{'0', '0'};
    private int dir;
    private float prog = 1f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    RollPriceView(Context c) { super(c); p.setTextSize(Ui.dp(32)); p.setFakeBoldText(true); p.setColor(Ui.TXT); }
    void set(String num, String suf, int direction) {
        int dot = num.lastIndexOf('.');
        String newCents = dot >= 0 && num.length() - dot == 3 ? num.substring(dot + 1) : "";
        String old = cents;
        prefix = dot >= 0 && newCents.length() == 2 ? num.substring(0, dot + 1) : num;
        cents = newCents; suffix = suf;
        dir = direction;
        from = old.length() == 2 ? old.toCharArray() : new char[]{'0', '0'};
        requestLayout();
        if (direction != 0 && newCents.length() == 2) {
            final android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
            va.setDuration(380);
            va.addUpdateListener(a -> { prog = (Float) a.getAnimatedValue(); invalidate(); });
            prog = 0f;
            va.start();
        } else prog = 1f;
    }
    @Override protected void onMeasure(int w, int h) {
        float digit = p.measureText("0");
        int width = (int) (p.measureText(prefix) + (cents.length() == 2 ? digit * 2 : 0) + p.measureText(suffix)) + Ui.dp(2);
        Paint.FontMetrics fm = p.getFontMetrics();
        setMeasuredDimension(width, (int) (fm.descent - fm.ascent) + Ui.dp(2));
    }
    @Override protected void onDraw(Canvas cv) {
        float base = -p.getFontMetrics().ascent, x = 0, digit = p.measureText("0"), lh = p.getFontMetrics().descent - p.getFontMetrics().ascent;
        cv.drawText(prefix, x, base, p);
        x += p.measureText(prefix);
        if (cents.length() == 2) {
            for (int i = 0; i < 2; i++) {
                char nw = cents.charAt(i);
                if (prog >= 1f || dir == 0 || from[i] == nw) { cv.drawText(String.valueOf(nw), x, base, p); }
                else {
                    cv.save();
                    cv.clipRect(x, 0, x + digit, lh);
                    float off = lh * prog * (dir > 0 ? -1 : 1);
                    cv.drawText(String.valueOf(from[i]), x, base + off, p);
                    cv.drawText(String.valueOf(nw), x, base + off + (dir > 0 ? lh : -lh), p);
                    cv.restore();
                }
                x += digit;
            }
        }
        cv.drawText(suffix, x, base, p);
    }
}

/** Bearish-to-bullish track with a dot, the website's outlook gauge. */
final class GaugeView extends View {
    float pos = 0.5f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    GaugeView(Context c) { super(c); }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), y = getHeight() / 2f, h = Ui.dp(6);
        p.setShader(new LinearGradient(0, 0, w, 0, new int[]{Ui.BAD, Ui.WARN, Ui.OK}, null, Shader.TileMode.CLAMP));
        cv.drawRoundRect(0, y - h / 2, w, y + h / 2, h, h, p);
        p.setShader(null);
        float x = Math.max(Ui.dp(7), Math.min(w - Ui.dp(7), w * pos));
        p.setColor(0xFFFFFFFF); cv.drawCircle(x, y, Ui.dp(7), p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(2)); p.setColor(Ui.TXT); cv.drawCircle(x, y, Ui.dp(7), p);
        p.setStyle(Paint.Style.FILL);
    }
}

/* ═════════════════════════ Translator ═════════════════════════ */
final class TranslatorScreen extends Screen {
    /** value|label|native name|group, as in the website's picker. */
    static final String[] LANG_TABLE = {
        "Auto-Detect|Auto-Detect|Detect language|", "English|English|English|Most Used", "Spanish|Spanish|Español|Most Used",
        "Mandarin Chinese|Mandarin|普通话|Most Used", "French|French|Français|Most Used", "Arabic|Arabic|العربية|Most Used",
        "Hindi|Hindi|हिन्दी|Most Used", "Portuguese|Portuguese|Português|Most Used", "Russian|Russian|Русский|Most Used",
        "German|German|Deutsch|Most Used", "Japanese|Japanese|日本語|Most Used", "Italian|Italian|Italiano|European",
        "Dutch|Dutch|Nederlands|European", "Polish|Polish|Polski|European", "Swedish|Swedish|Svenska|European",
        "Norwegian|Norwegian|Norsk|European", "Danish|Danish|Dansk|European", "Finnish|Finnish|Suomi|European",
        "Greek|Greek|Ελληνικά|European", "Czech|Czech|Čeština|European", "Romanian|Romanian|Română|European",
        "Hungarian|Hungarian|Magyar|European", "Slovak|Slovak|Slovenčina|European", "Bulgarian|Bulgarian|Български|European",
        "Croatian|Croatian|Hrvatski|European", "Serbian|Serbian|Српски|European", "Ukrainian|Ukrainian|Українська|European",
        "Catalan|Catalan|Català|European", "Lithuanian|Lithuanian|Lietuvių|European", "Latvian|Latvian|Latviešu|European",
        "Estonian|Estonian|Eesti|European", "Slovenian|Slovenian|Slovenščina|European", "Albanian|Albanian|Shqip|European",
        "Macedonian|Macedonian|Македонски|European", "Maltese|Maltese|Malti|European", "Welsh|Welsh|Cymraeg|European",
        "Irish|Irish|Gaeilge|European", "Korean|Korean|한국어|Asian", "Vietnamese|Vietnamese|Tiếng Việt|Asian",
        "Thai|Thai|ภาษาไทย|Asian", "Indonesian|Indonesian|Bahasa Indonesia|Asian", "Malay|Malay|Bahasa Melayu|Asian",
        "Filipino|Filipino|Filipino|Asian", "Bengali|Bengali|বাংলা|Asian", "Urdu|Urdu|اردو|Asian",
        "Punjabi|Punjabi|ਪੰਜਾਬੀ|Asian", "Tamil|Tamil|தமிழ்|Asian", "Telugu|Telugu|తెలుగు|Asian",
        "Marathi|Marathi|मराठी|Asian", "Gujarati|Gujarati|ગુજરાતી|Asian", "Kannada|Kannada|ಕನ್ನಡ|Asian",
        "Malayalam|Malayalam|മലയാളം|Asian", "Sinhala|Sinhala|සිංහල|Asian", "Nepali|Nepali|नेपाली|Asian",
        "Burmese|Burmese|မြန်မာဘာသာ|Asian", "Khmer|Khmer|ភាសាខ្មែរ|Asian", "Lao|Lao|ພາສາລາວ|Asian",
        "Mongolian|Mongolian|Монгол|Asian", "Tibetan|Tibetan|བོད་སྐད།|Asian", "Turkish|Turkish|Türkçe|Middle Eastern & African",
        "Persian|Persian|فارسی|Middle Eastern & African", "Hebrew|Hebrew|עברית|Middle Eastern & African", "Kurdish|Kurdish|Kurdî|Middle Eastern & African",
        "Swahili|Swahili|Kiswahili|Middle Eastern & African", "Amharic|Amharic|አማርኛ|Middle Eastern & African", "Hausa|Hausa|Hausa|Middle Eastern & African",
        "Yoruba|Yoruba|Yorùbá|Middle Eastern & African", "Igbo|Igbo|Igbo|Middle Eastern & African", "Zulu|Zulu|isiZulu|Middle Eastern & African",
        "Afrikaans|Afrikaans|Afrikaans|Middle Eastern & African", "Somali|Somali|Soomaali|Middle Eastern & African", "Azerbaijani|Azerbaijani|Azərbaycan|Middle Eastern & African",
        "Kazakh|Kazakh|Қазақ|Middle Eastern & African", "Uzbek|Uzbek|Oʻzbek|Middle Eastern & African", "Georgian|Georgian|ქართული|Middle Eastern & African",
        "Armenian|Armenian|Հայերեն|Middle Eastern & African", "Latin|Latin|Latina|Other", "Esperanto|Esperanto|Esperanto|Other"
    };

    static final String[] LANGS;
    static {
        LANGS = new String[LANG_TABLE.length];
        for (int i = 0; i < LANG_TABLE.length; i++) LANGS[i] = LANG_TABLE[i].split("\\|")[0];
    }
    private static final String[][] SPEECH = {
        {"English", "en-US"}, {"Spanish", "es-ES"}, {"Mandarin Chinese", "zh-CN"}, {"French", "fr-FR"}, {"Arabic", "ar"},
        {"Hindi", "hi-IN"}, {"Portuguese", "pt-PT"}, {"Russian", "ru-RU"}, {"German", "de-DE"}, {"Japanese", "ja-JP"},
        {"Italian", "it-IT"}, {"Dutch", "nl-NL"}, {"Polish", "pl-PL"}, {"Swedish", "sv-SE"}, {"Norwegian", "nb-NO"},
        {"Danish", "da-DK"}, {"Finnish", "fi-FI"}, {"Greek", "el-GR"}, {"Czech", "cs-CZ"}, {"Romanian", "ro-RO"},
        {"Hungarian", "hu-HU"}, {"Slovak", "sk-SK"}, {"Bulgarian", "bg-BG"}, {"Croatian", "hr-HR"}, {"Serbian", "sr-RS"},
        {"Ukrainian", "uk-UA"}, {"Catalan", "ca-ES"}, {"Lithuanian", "lt-LT"}, {"Latvian", "lv-LV"}, {"Estonian", "et-EE"},
        {"Slovenian", "sl-SI"}, {"Albanian", "sq-AL"}, {"Macedonian", "mk-MK"}, {"Maltese", "mt-MT"}, {"Welsh", "cy-GB"},
        {"Irish", "ga-IE"}, {"Korean", "ko-KR"}, {"Vietnamese", "vi-VN"}, {"Thai", "th-TH"}, {"Indonesian", "id-ID"},
        {"Malay", "ms-MY"}, {"Filipino", "fil-PH"}, {"Bengali", "bn-BD"}, {"Urdu", "ur-PK"}, {"Punjabi", "pa-IN"}};
    static String locale(String lang) { for (String[] p : SPEECH) if (p[0].equals(lang)) return p[1]; return "en-US"; }
    private static String nativeName(String value) {
        for (String t : LANG_TABLE) { String[] p = t.split("\\|", -1); if (p[0].equals(value)) return p[2]; }
        return value;
    }

    private String from = "Auto-Detect", to = "Spanish";
    private TextView fromBtn, toBtn, result, note, listen, stop, pron, defStatus, pronStatus;
    private EditText in;
    private LinearLayout card, defCard, defList, pronCard, pronList;
    private TextView refreshDefs;
    private String translated = "", translatedLang = "";
    private int dictReq, pronReq, plays;
    private android.media.MediaPlayer player;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady, speaking;
    private java.io.File audioFile;
    private int ttsReq;
    @Override String title() { return "Translator"; }
    @Override void onDestroy() { stopSpeech(); if (tts != null) { tts.shutdown(); tts = null; } super.onDestroy(); }

    @Override View build() {
        LinearLayout l = col();
        LinearLayout pick = Ui.hbox(c);
        fromBtn = Ui.chip(c, from, false); toBtn = Ui.chip(c, to, true);
        fromBtn.setOnClickListener(v -> choose(true)); toBtn.setOnClickListener(v -> choose(false));
        pick.addView(fromBtn);
        FrameLayout sw = Ui.iconButton(c, "swap", v -> swap());
        pick.addView(sw); pick.addView(toBtn);
        l.addView(pick, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
        in = Ui.input(c, "Enter text to translate");
        in.setSingleLine(false); in.setMinLines(5); in.setGravity(Gravity.TOP);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        l.addView(in);
        final TextView go = Ui.button(c, "Translate", 0);
        l.addView(go);
        result = Ui.text(c, "", 16, Ui.TXT, false);
        result.setTextIsSelectable(true);
        card = Ui.card(c);
        card.addView(result);
        note = Ui.text(c, "Translated with a public service because the 360 translator could not be reached.", 11.5f, Ui.MUT, false);
        note.setVisibility(View.GONE);
        card.addView(note, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 0));
        LinearLayout acts = Ui.hbox(c);
        listen = Ui.chip(c, "Listen", true);
        pron = Ui.chip(c, "Pronunciation guide", false);
        stop = Ui.chip(c, "Stop", false);
        listen.setOnClickListener(v -> listen());
        pron.setOnClickListener(v -> loadPronunciation());
        stop.setOnClickListener(v -> stopSpeech());
        acts.addView(listen); acts.addView(pron); acts.addView(stop);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(acts);
        card.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        final TextView copy = Ui.button(c, "Copy translation", 1);
        copy.setOnClickListener(v -> { if (result.getText().length() > 0) copyText(c, result.getText().toString()); a.toast("Copied"); });
        card.addView(copy, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        card.setVisibility(View.GONE);
        l.addView(card);

        // pronunciation guide
        pronCard = Ui.card(c);
        pronCard.addView(Ui.text(c, "Pronunciation guide", 15, Ui.TXT, true));
        pronCard.addView(Ui.text(c, "Sound out each word, including letter groups, silent letters, and syllables.", 12, Ui.MUT, false));
        pronStatus = Ui.text(c, "", 12.5f, Ui.MUT, false);
        pronCard.addView(pronStatus, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 6, 0, 4));
        pronList = Ui.vbox(c);
        pronCard.addView(pronList);
        pronCard.setVisibility(View.GONE);
        l.addView(pronCard);

        // dictionary
        defCard = Ui.card(c);
        LinearLayout dh = Ui.hbox(c);
        dh.addView(Ui.text(c, "Dictionary", 15, Ui.TXT, true), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        refreshDefs = Ui.chip(c, "Refresh definitions", false);
        refreshDefs.setOnClickListener(v -> { if (!translated.isEmpty()) define(translated, translatedLang); });
        dh.addView(refreshDefs);
        defCard.addView(dh);
        defStatus = Ui.text(c, "", 12.5f, Ui.MUT, false);
        defCard.addView(defStatus, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 6, 0, 4));
        defList = Ui.vbox(c);
        defCard.addView(defList);
        defCard.setVisibility(View.GONE);
        l.addView(defCard);

        setActions(false);
        go.setOnClickListener(v -> {
            final String text = in.getText().toString().trim();
            if (text.isEmpty()) { a.toast("Enter some text first."); return; }
            if (!from.equals("Auto-Detect") && from.equals(to)) { a.toast("Source and target languages are the same."); return; }
            a.hideKeyboard(); go.setEnabled(false); stopSpeech(); plays = 0;
            clearExtras(); setActions(false);
            card.setVisibility(View.VISIBLE); result.setTextColor(Ui.MUT); result.setText("Translating\u2026");
            final String f = from, t = to;
            async(() -> {
                try {
                    JSONObject j = Api.fn("dynamic-endpoint", "POST", null, new JSONObject().put("text", text).put("from", f).put("to", t));
                    String tr = J.s(j, "translated");
                    if (tr.isEmpty()) throw new Exception("The 360 translator returned nothing.");
                    return new String[]{tr, ""};
                } catch (Exception ex) {
                    if (!Translate.fallbackOn()) throw ex;
                    try { return new String[]{Translate.viaPublic(text, f, t), "public"}; }
                    catch (Exception ex2) { throw ex; }          // report the original 360 error, it is the one to fix
                }
            }, (res, e) -> {
                go.setEnabled(true);
                if (e != null) { result.setTextColor(Ui.BAD); result.setText("Translation failed: " + msg(e)); note.setVisibility(View.GONE); return; }
                result.setTextColor(Ui.TXT);
                result.setText(res[0]);
                note.setVisibility(res[1].isEmpty() ? View.GONE : View.VISIBLE);
                translated = res[0].trim(); translatedLang = t;
                setActions(true);
                define(translated, t);
            });
        });
        return scroll(l);
    }

    private void setActions(boolean on) {
        listen.setEnabled(on); pron.setEnabled(on); stop.setEnabled(on && speaking);
        listen.setAlpha(on ? 1f : .45f); pron.setAlpha(on ? 1f : .45f); stop.setAlpha(on && speaking ? 1f : .45f);
    }
    private void clearExtras() {
        dictReq++; pronReq++; translated = "";
        defCard.setVisibility(View.GONE); defList.removeAllViews();
        pronCard.setVisibility(View.GONE); pronList.removeAllViews();
    }

    /** Swap languages and, as the website does, move the translation into the input box. */
    private void swap() {
        if (from.equals("Auto-Detect")) { a.toast("Pick a source language to swap."); return; }
        String t = from; from = to; to = t; sync();
        String out = result.getText().toString().trim();
        if (card.getVisibility() == View.VISIBLE && !translated.isEmpty() && !out.isEmpty()) {
            in.setText(out);
            in.setSelection(in.getText().length());
            stopSpeech(); clearExtras(); setActions(false);
            result.setText(""); card.setVisibility(View.GONE);
        }
    }

    private void sync() { fromBtn.setText(from); toBtn.setText(to); }

    /** Searchable language list with native names, grouped like the website. */
    private void choose(final boolean source) {
        LinearLayout box = Ui.vbox(c);
        final EditText q = Ui.input(c, "Search languages");
        box.addView(q);
        final LinearLayout list = Ui.vbox(c);
        android.widget.ScrollView sv = new android.widget.ScrollView(c);
        sv.addView(list);
        box.addView(sv, Ui.lp(Ui.MATCH, Ui.dp(360), 0, 8, 0, 0));
        final Popup[] pp = new Popup[1];
        final Runnable fill = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                String f = q.getText().toString().trim().toLowerCase(Locale.ROOT), lastGroup = null;
                for (String row : LANG_TABLE) {
                    final String[] p = row.split("\\|", -1);
                    if (!source && p[0].equals("Auto-Detect")) continue;
                    if (!f.isEmpty() && !p[1].toLowerCase(Locale.ROOT).contains(f) && !p[2].toLowerCase(Locale.ROOT).contains(f)) continue;
                    if (!p[3].isEmpty() && !p[3].equals(lastGroup) && f.isEmpty()) { list.addView(Ui.text(c, p[3].toUpperCase(Locale.ROOT), 11, Ui.MUT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 10, 0, 4)); lastGroup = p[3]; }
                    LinearLayout r = Ui.hbox(c);
                    r.setPadding(Ui.dp(8), Ui.dp(11), Ui.dp(8), Ui.dp(11));
                    boolean cur = p[0].equals(source ? from : to);
                    r.setBackground(Ui.ripple(Ui.shape(cur ? ((Ui.ACC & 0x00FFFFFF) | 0x33000000) : 0x00000000, 10, 0)));
                    r.addView(Ui.text(c, p[1], 15, Ui.TXT, cur), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
                    if (!p[2].equals(p[1])) r.addView(Ui.text(c, p[2], 13, Ui.MUT, false));
                    r.setOnClickListener(v -> { if (source) from = p[0]; else to = p[0]; sync(); if (pp[0] != null) pp[0].dismiss(); });
                    list.addView(r);
                }
            }
        };
        q.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a1, int b1, int c1) { }
            public void onTextChanged(CharSequence s, int a1, int b1, int c1) { fill.run(); }
            public void afterTextChanged(android.text.Editable s) { }
        });
        fill.run();
        pp[0] = new Popup.Builder(a).setTitle(source ? "Translate from" : "Translate to").setView(box).setNegativeButton("Cancel", null).create();
        pp[0].show();
    }

    // ── dictionary ──
    private void define(final String text, final String lang) {
        final int my = ++dictReq;
        defCard.setVisibility(View.VISIBLE); defList.removeAllViews();
        defStatus.setText("Finding key words in " + lang + "\u2026");
        refreshDefs.setEnabled(false); refreshDefs.setAlpha(.45f);
        async(() -> Api.fn("dynamic-endpoint", "POST", null, new JSONObject().put("action", "define").put("text", text).put("language", lang)), (j, e) -> {
            if (my != dictReq) return;
            refreshDefs.setEnabled(true); refreshDefs.setAlpha(1f);
            if (e != null || j == null) { defStatus.setText("Definitions could not be loaded. Select Refresh definitions to try again."); return; }
            JSONArray arr = j.optJSONArray("definitions");
            int count = 0;
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null || J.s(it, "term").trim().isEmpty() || J.s(it, "definition").trim().isEmpty()) continue;
                count++;
                LinearLayout en = Ui.vbox(c);
                en.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                LinearLayout tl = Ui.hbox(c);
                tl.addView(Ui.text(c, J.s(it, "term"), 16, Ui.TXT, true));
                String pr = J.s(it, "pronunciation"), pos = J.s(it, "part_of_speech");
                if (!pr.isEmpty()) tl.addView(Ui.text(c, "  /" + pr.replace("/", "") + "/", 13, Ui.MUT, false));
                if (!pos.isEmpty()) tl.addView(Ui.text(c, "  " + pos, 12, Ui.ACC, true));
                en.addView(tl);
                en.addView(Ui.text(c, J.s(it, "definition"), 14, Ui.TXT, false));
                if (!J.s(it, "definition_translation").isEmpty()) en.addView(Ui.text(c, J.s(it, "definition_translation"), 13, Ui.MUT, false));
                if (!J.s(it, "example").isEmpty()) en.addView(Ui.text(c, "\u201C" + J.s(it, "example") + "\u201D", 13, Ui.TXT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
                if (!J.s(it, "example_translation").isEmpty()) en.addView(Ui.text(c, J.s(it, "example_translation"), 12.5f, Ui.MUT, false));
                defList.addView(en);
            }
            defStatus.setText(count > 0 ? count + " useful " + (count == 1 ? "term" : "terms") + " in " + lang : "No key terms found in this translation.");
        });
    }

    // ── pronunciation guide ──
    private void loadPronunciation() {
        if (translated.isEmpty()) return;
        final int my = ++pronReq;
        pronCard.setVisibility(View.VISIBLE); pronList.removeAllViews();
        pronStatus.setText("Working out the sounds in each word\u2026");
        pron.setEnabled(false); pron.setAlpha(.45f);
        final String text = translated, lang = translatedLang;
        async(() -> Api.fn("dynamic-endpoint", "POST", null, new JSONObject().put("action", "pronounce").put("text", text).put("language", lang)), (j, e) -> {
            if (my != pronReq) return;
            pron.setEnabled(true); pron.setAlpha(1f);
            JSONArray w = j == null ? null : j.optJSONArray("words");
            if (e != null || w == null || w.length() == 0) { pronStatus.setText(e != null ? "The pronunciation guide could not be loaded. Try again." : "The pronunciation service returned no word breakdown."); return; }
            for (int i = 0; i < w.length(); i++) {
                JSONObject it = w.optJSONObject(i);
                if (it == null) continue;
                LinearLayout en = Ui.vbox(c);
                en.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                LinearLayout tl = Ui.hbox(c);
                tl.addView(Ui.text(c, J.s(it, "word"), 16, Ui.TXT, true));
                if (!J.s(it, "pronunciation").isEmpty()) tl.addView(Ui.text(c, "  " + J.s(it, "pronunciation"), 14, Ui.ACC, true));
                if (!J.s(it, "ipa").isEmpty()) tl.addView(Ui.text(c, "  " + J.s(it, "ipa"), 12.5f, Ui.MUT, false));
                en.addView(tl);
                JSONArray sy = it.optJSONArray("syllables"), so = it.optJSONArray("sounds");
                if (sy != null && sy.length() > 0) en.addView(Ui.text(c, "Syllables: " + join(sy, "  \u00B7  "), 13, Ui.TXT, false));
                if (so != null && so.length() > 0) en.addView(Ui.text(c, "Letter sounds: " + join(so, "   "), 12.5f, Ui.MUT, false));
                pronList.addView(en);
            }
            pronStatus.setText(w.length() + " words broken down for " + lang + ".");
        });
    }
    private static String join(JSONArray a, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length(); i++) { if (i > 0) sb.append(sep); sb.append(a.optString(i)); }
        return sb.toString();
    }

    // ── listen: the 360 speech service first, the phone's own voice as a fallback; every second play is slower ──
    private void listen() {
        if (translated.isEmpty()) return;
        stopSpeech();
        final boolean slower = (++plays % 2) == 0;
        final String text = translated, loc = locale(translatedLang);
        final int my = ++ttsReq;
        listen.setText("Preparing\u2026"); listen.setEnabled(false); listen.setAlpha(.45f);
        async(() -> {
            JSONObject body = new JSONObject().put("action", "tts").put("text", text).put("locale", loc).put("slow", slower);
            Http.Bin b = Http.binary("POST", Api.SB + "/functions/v1/dynamic-endpoint", Api.headers(true), body.toString());
            if (b.code >= 400 || b.data.length == 0) throw new Exception(Api.errorOf(Api.parse(b.error)) != null ? Api.errorOf(Api.parse(b.error)) : "Speech service did not return playable audio.");
            java.io.File f = new java.io.File(c.getCacheDir(), "tts-" + System.nanoTime() + ".audio");
            java.io.FileOutputStream o = new java.io.FileOutputStream(f);
            try { o.write(b.data); } finally { o.close(); }
            return f;
        }, (f, e) -> {
            if (my != ttsReq) { if (f != null) f.delete(); return; }
            listen.setText("Listen"); listen.setEnabled(true); listen.setAlpha(1f);
            if (e != null || f == null) { speakWithPhone(text, loc, slower); return; }
            try {
                audioFile = f;
                player = new android.media.MediaPlayer();
                player.setDataSource(f.getAbsolutePath());
                player.setOnCompletionListener(mp -> stopSpeech());
                player.setOnErrorListener((mp, w, x) -> { stopSpeech(); speakWithPhone(text, loc, slower); return true; });
                player.setOnPreparedListener(mp -> { mp.start(); speaking = true; listen.setText(slower ? "Speaking slowly\u2026" : "Speaking\u2026"); setActions(true); });
                player.prepareAsync();
            } catch (Exception ex) { stopSpeech(); speakWithPhone(text, loc, slower); }
        });
    }
    private void speakWithPhone(final String text, final String loc, final boolean slower) {
        if (tts == null) {
            tts = new android.speech.tts.TextToSpeech(c.getApplicationContext(), status -> {
                ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS;
                if (ttsReady) speakWithPhone(text, loc, slower); else a.toast("Speech isn't available on this device.");
            });
            return;
        }
        if (!ttsReady) return;
        int r = tts.setLanguage(Locale.forLanguageTag(loc));
        if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) { a.toast("This device has no voice for " + translatedLang + "."); return; }
        tts.setSpeechRate(slower ? 0.82f : 1f);
        tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { Http.MAIN.post(() -> { speaking = false; listen.setText("Listen"); setActions(!translated.isEmpty()); }); }
            @Override public void onError(String id) { onDone(id); }
        });
        speaking = true; listen.setText(slower ? "Speaking slowly\u2026" : "Speaking\u2026"); setActions(true);
        tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "360tr");
    }
    private void stopSpeech() {
        ttsReq++;
        if (player != null) { try { player.release(); } catch (Exception ignored) { } player = null; }
        if (audioFile != null) { audioFile.delete(); audioFile = null; }
        if (tts != null && speaking) { try { tts.stop(); } catch (Exception ignored) { } }
        speaking = false;
        if (listen != null) { listen.setText("Listen"); setActions(!translated.isEmpty()); }
    }

    static void copyText(Context c, String s) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("360", s));
    }
}

/* ═════════════════════════ Pomodoro ═════════════════════════ */
final class RingView extends View {
    float progress = 1f; String label = "25:00", sub = "Focus";
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG), sp = new Paint(Paint.ANTI_ALIAS_FLAG);
    RingView(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE); track.setStrokeWidth(Ui.dp(12)); track.setColor(Ui.LINE);
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeWidth(Ui.dp(12)); arc.setStrokeCap(Paint.Cap.ROUND); arc.setColor(Ui.ACC);
        tp.setColor(Ui.TXT); tp.setTextAlign(Paint.Align.CENTER); tp.setTextSize(Ui.dp(54)); tp.setFakeBoldText(true);
        sp.setColor(Ui.MUT); sp.setTextAlign(Paint.Align.CENTER); sp.setTextSize(Ui.dp(14));
    }
    @Override protected void onDraw(Canvas cv) {
        float s = Math.min(getWidth(), getHeight()), pad = Ui.dp(14);
        RectF r = new RectF((getWidth() - s) / 2 + pad, (getHeight() - s) / 2 + pad, (getWidth() + s) / 2 - pad, (getHeight() + s) / 2 - pad);
        cv.drawArc(r, 0, 360, false, track);
        cv.drawArc(r, -90, 360 * Math.max(0f, Math.min(1f, progress)), false, arc);
        cv.drawText(label, getWidth() / 2f, getHeight() / 2f + Ui.dp(14), tp);
        cv.drawText(sub, getWidth() / 2f, getHeight() / 2f + Ui.dp(44), sp);
    }
}


/** Public-service fallback for the translator, used only when the 360 function is unreachable (and only if allowed in Settings). */
final class Translate {
    static final String[][] CODES = {{"English","en"},{"Spanish","es"},{"Mandarin Chinese","zh-CN"},{"French","fr"},{"Arabic","ar"},{"Hindi","hi"},{"Portuguese","pt"},{"Russian","ru"},{"German","de"},{"Japanese","ja"},{"Italian","it"},{"Dutch","nl"},{"Polish","pl"},{"Swedish","sv"},{"Norwegian","no"},{"Danish","da"},{"Finnish","fi"},{"Greek","el"},{"Czech","cs"},{"Romanian","ro"},{"Hungarian","hu"},{"Slovak","sk"},{"Bulgarian","bg"},{"Croatian","hr"},{"Serbian","sr"},{"Ukrainian","uk"},{"Catalan","ca"},{"Lithuanian","lt"},{"Latvian","lv"},{"Estonian","et"},{"Slovenian","sl"},{"Albanian","sq"},{"Macedonian","mk"},{"Maltese","mt"},{"Welsh","cy"},{"Irish","ga"},{"Korean","ko"},{"Vietnamese","vi"},{"Thai","th"},{"Indonesian","id"},{"Malay","ms"},{"Filipino","tl"},{"Bengali","bn"},{"Urdu","ur"},{"Punjabi","pa"},{"Tamil","ta"},{"Telugu","te"},{"Marathi","mr"},{"Gujarati","gu"},{"Kannada","kn"},{"Malayalam","ml"},{"Sinhala","si"},{"Nepali","ne"},{"Burmese","my"},{"Khmer","km"},{"Lao","lo"},{"Mongolian","mn"},{"Tibetan","bo"},{"Turkish","tr"},{"Persian","fa"},{"Hebrew","he"},{"Kurdish","ku"},{"Swahili","sw"},{"Amharic","am"},{"Hausa","ha"},{"Yoruba","yo"},{"Igbo","ig"},{"Zulu","zu"},{"Afrikaans","af"},{"Somali","so"},{"Azerbaijani","az"},{"Kazakh","kk"},{"Uzbek","uz"},{"Georgian","ka"},{"Armenian","hy"},{"Latin","la"},{"Esperanto","eo"}};

    static boolean fallbackOn() { return !"off".equals(Store.get("fallbacks", "on")); }

    static String codeOf(String lang) {
        if (lang == null || lang.equals("Auto-Detect")) return "Autodetect";
        for (String[] c : CODES) if (c[0].equals(lang)) return c[1];
        return "en";
    }

    /** Split at line / sentence boundaries into pieces of at most `max` characters (the service limits each request). */
    static java.util.List<String> chunks(String text, int max) {
        java.util.List<String> out = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            if (line.trim().isEmpty()) { out.add(""); out.add("\u0000"); continue; }      // keep blank lines (paragraph breaks)
            String rest = line.trim();
            while (rest.length() > max) {
                int cut = -1;
                for (int i = max; i > max / 2; i--) { char ch = rest.charAt(i - 1); if (ch == '.' || ch == '!' || ch == '?' || ch == ';') { cut = i; break; } }
                if (cut < 0) { int sp = rest.lastIndexOf(' ', max); cut = sp > max / 3 ? sp : max; }
                out.add(rest.substring(0, cut).trim());
                rest = rest.substring(cut).trim();
            }
            if (!rest.isEmpty()) out.add(rest);
            out.add("\u0000");     // marks the end of a source line
        }
        return out;
    }

    static String decode(String s) {
        String t = HtmlReader.decode(s);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("&#(\\d+);").matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) { try { m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(m.group(1))))); } catch (Exception e) { m.appendReplacement(sb, ""); } }
        m.appendTail(sb);
        return sb.toString();
    }

    static String viaPublic(String text, String from, String to) throws Exception {
        String pair = codeOf(from) + "|" + codeOf(to);
        StringBuilder out = new StringBuilder();
        boolean lineOpen = false;
        for (String piece : chunks(text, 450)) {
            if (piece.equals("\u0000")) { out.append('\n'); lineOpen = false; continue; }
            if (piece.isEmpty()) continue;
            Http.Resp r = Http.request("GET", "https://api.mymemory.translated.net/get?q=" + Http.enc(piece) + "&langpair=" + Http.enc(pair), null, null);
            JSONObject j = Api.parse(r.body);
            JSONObject d = j.optJSONObject("responseData");
            String t = d == null ? "" : J.s(d, "translatedText");
            if (r.code != 200 || t.isEmpty() || t.toUpperCase(Locale.US).startsWith("QUERY LENGTH LIMIT") || t.toUpperCase(Locale.US).contains("MYMEMORY WARNING")) throw new Exception("The public translation service is unavailable.");
            if (lineOpen) out.append(' ');
            out.append(decode(t));
            lineOpen = true;
        }
        return out.toString().trim();
    }
}
