package com.search360.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Tiny key/value store (private prefs). */
final class Store {
    static SharedPreferences p;
    static void init(Context c) { p = c.getSharedPreferences("360", Context.MODE_PRIVATE); }
    static String get(String k, String d) { return p.getString(k, d); }
    static void put(String k, String v) { p.edit().putString(k, v).apply(); }
    static void remove(String k) { p.edit().remove(k).apply(); }
}

/** Vector-drawable icons (res/drawable/ic_*.xml), tinted at runtime. */
final class Icons {
    private static final java.util.HashMap<String, Drawable.ConstantState> CACHE = new java.util.HashMap<>();
    private static final java.util.HashSet<String> BROKEN = new java.util.HashSet<>();

    static Drawable drawable(Context c, String name, int color) {
        String key = name.replace('-', '_');
        Drawable d = null;
        // The animated icon's first frame is the resting icon. Any problem with an animated file falls back to the plain one,
        // so a bad animation can never stop the app from opening.
        if (!BROKEN.contains(key)) {
            try {
                Drawable.ConstantState cs = CACHE.get(key);
                if (cs != null) d = cs.newDrawable(c.getResources(), c.getTheme());
                else {
                    int id = c.getResources().getIdentifier("avd_" + key, "drawable", c.getPackageName());
                    if (id != 0) {
                        d = c.getResources().getDrawable(id, c.getTheme());
                        if (d.getConstantState() != null) CACHE.put(key, d.getConstantState());
                    }
                }
            } catch (Throwable t) { d = null; BROKEN.add(key); }
        }
        if (d == null) {
            int id = c.getResources().getIdentifier("ic_" + key, "drawable", c.getPackageName());
            if (id == 0) id = c.getResources().getIdentifier("ic_alert", "drawable", c.getPackageName());
            d = c.getResources().getDrawable(id, c.getTheme());
        }
        d = d.mutate();
        if (color != 0) d.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return d;
    }
    static ImageView view(Context c, String name, int sizeDp, int color) {
        IconView v = new IconView(c, name);
        v.color = color;
        v.setImageDrawable(drawable(c, name, color));
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp)));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }
}

/** Theme palette + programmatic view builders (no XML layouts, no WebView). */
final class Ui {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static int ACC = 0xFF3B82F6, ACC2 = 0xFF06B6D4;
    static final int OK = 0xFF16A34A, BAD = 0xFFEF4444, WARN = 0xFFD97706;
    static float density = 1f;
    static boolean dark;
    static int BG, CARD, TXT, MUT, LINE;
    /** Surface style from the web: standard, wide, gallium or zerog (sun side applies to Zero-G). */
    static String style = "standard";
    static boolean sunLeft;
    static int screenW, screenH;
    static boolean glass() { return !style.equals("standard"); }
    /** Fresh backdrop drawable for a screen background. */
    static Drawable backdrop() { return glass() ? new Backdrop(style, dark, sunLeft) : new android.graphics.drawable.ColorDrawable(BG); }

    /** The web's six accent themes: {key, label, accent, accent2}. */
    static final String[][] ACCENTS = {
        {"ocean", "Ocean", "3B82F6", "06B6D4"}, {"midnight", "Midnight", "0EA5E9", "6366F1"},
        {"sunset", "Sunset", "F97316", "EF4444"}, {"mint", "Mint", "10B981", "34D399"},
        {"neon", "Neon", "A21CAF", "EC4899"}, {"mono", "Mono", "6B7280", "9CA3AF"}};

    static void init(Context c) {
        String ak = Store.get("accent", "ocean");
        for (String[] t : ACCENTS) if (t[0].equals(ak)) { ACC = 0xFF000000 | Integer.parseInt(t[2], 16); ACC2 = 0xFF000000 | Integer.parseInt(t[3], 16); }
        density = c.getResources().getDisplayMetrics().density;
        screenW = c.getResources().getDisplayMetrics().widthPixels; screenH = c.getResources().getDisplayMetrics().heightPixels;
        String t = Store.get("theme", "system");
        boolean sys = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        dark = t.equals("dark") || (t.equals("system") && sys);
        if (dark) { BG = 0xFF0B0F1A; CARD = 0xFF141A2A; TXT = 0xFFEEF0F5; MUT = 0xFF9AA3B5; LINE = 0x1AFFFFFF; }
        else { BG = 0xFFF4F5F8; CARD = 0xFFFFFFFF; TXT = 0xFF111827; MUT = 0xFF6B7280; LINE = 0x1A0F172A; }
        style = Store.get("surface", "standard");
        sunLeft = Store.get("zg_sun", "right").equals("left");
        if (style.equals("wide")) {
            if (dark) { BG = 0xFF0A0F1E; CARD = 0x610A0F23; LINE = 0x29FFFFFF; } else { BG = 0xFFEEF3FB; CARD = 0x85FFFFFF; LINE = 0x61FFFFFF; }
        } else if (style.equals("gallium")) {
            if (dark) { BG = 0xFF0B1020; CARD = 0x85161E34; TXT = 0xFFF5F8FF; LINE = 0x40D5E2FF; MUT = 0xFFA9B4CC; }
            else { BG = 0xFFDCE7F7; CARD = 0x94FFFFFF; TXT = 0xFF172036; LINE = 0xA0FFFFFF; MUT = 0xFF55627D; }
        } else if (style.equals("zerog")) {
            if (dark) { BG = 0xFF070A24; CARD = 0x380F1446; TXT = 0xFFE8EAFF; LINE = 0x99C8D4FF; MUT = 0xFFB4BDEB; }
            else { BG = 0xFFC4CDFB; CARD = 0x47FFFFFF; TXT = 0xFF1B1E4B; LINE = 0xF2FFFFFF; MUT = 0xFF4A4F8A; }
        }
    }

    static int dp(float v) { return Math.round(v * density); }

    /** Springy press feedback. Flat surfaces shrink a little while a finger is down and settle back with a small
     *  overshoot; glass surfaces (Gallium, Zero-G) swell instead, like a lens being pushed up, driven by a real
     *  spring (GlassSpring) that also feeds the lens, so refraction and rim light follow the motion. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static <T extends View> T pressable(T v) {
        v.setOnTouchListener((x, e) -> {
            boolean glassy = glass() && !style.equals("wide") && GlassSpring.glassOf(x.getBackground()) != null;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    if (glassy) GlassSpring.press(x, true);
                    else x.animate().scaleX(.95f).scaleY(.95f).setDuration(90).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                    break;
                case android.view.MotionEvent.ACTION_UP: case android.view.MotionEvent.ACTION_CANCEL:
                    if (glassy) GlassSpring.press(x, false);
                    else x.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
                    break;
                default: break;
            }
            return false;
        });
        return v;
    }

    static GradientDrawable shape(int fill, float radiusDp, int stroke) {
        int a = fill >>> 24;
        if ((style.equals("zerog") || style.equals("gallium")) && a > 0 && a < 0xF0 && screenW > 0) return new Glass(fill, dp(radiusDp), dark);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }
    static Drawable ripple(Drawable bg) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x28FFFFFF : 0x16000000), bg, null);
    }
    static GradientDrawable gradient(float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACC, ACC2});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** LayoutParams with dp margins. */
    static LinearLayout.LayoutParams lp(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }
    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    static LinearLayout.LayoutParams weight(float w) { return new LinearLayout.LayoutParams(0, WRAP, w); }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    static LinearLayout vbox(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    static LinearLayout hbox(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    static View spacer(Context c, float hDp) { View v = new View(c); v.setLayoutParams(lp(MATCH, dp(hDp))); return v; }

    static LinearLayout card(Context c) {
        LinearLayout l = vbox(c);
        l.setBackground(shape(CARD, 14, LINE));
        l.setPadding(dp(14), dp(14), dp(14), dp(14));
        l.setLayoutParams(lp(MATCH, WRAP, 0, 0, 0, 10));
        return l;
    }

    /** style: 0 primary (gradient), 1 outline, 2 danger, 3 ghost */
    static TextView button(Context c, String label, int style) {
        TextView t = text(c, label, 15, style == 0 || style == 2 ? 0xFFFFFFFF : (style == 3 ? ACC : TXT), true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        Drawable bg = style == 0 ? gradient(13) : style == 2 ? shape(BAD, 13, 0) : shape(style == 3 ? 0 : CARD, 13, LINE);
        t.setBackground(ripple(bg));
        t.setClickable(true);
        t.setLayoutParams(lp(MATCH, WRAP, 0, 0, 0, 10));
        return pressable(t);
    }
    static TextView chip(Context c, String label, boolean on) {
        TextView t = text(c, label, 13, on ? 0xFFFFFFFF : TXT, true);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        t.setBackground(ripple(on ? shape(ACC, 20, 0) : shape(CARD, 20, LINE)));
        t.setClickable(true);
        t.setLayoutParams(lp(WRAP, WRAP, 0, 0, 8, 0));
        return pressable(t);
    }
    static EditText input(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(MUT);
        e.setTextColor(TXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        e.setBackground(shape(CARD, 12, LINE));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setSingleLine(true);
        e.setLayoutParams(lp(MATCH, WRAP, 0, 0, 0, 10));
        return e;
    }
    static ImageView icon(Context c, String name, int sizeDp, int color) { return Icons.view(c, name, sizeDp, color); }

    /** Round icon button (header actions). */
    static FrameLayout iconButton(Context c, String name, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(ripple(shape(CARD, 19, LINE)));
        f.setClickable(true);
        f.setOnClickListener(l);
        f.setContentDescription(name);
        ImageView i = icon(c, name, 18, TXT);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
        f.addView(i, p);
        f.setLayoutParams(lp(dp(38), dp(38), 4, 0, 0, 0));
        return pressable(f);
    }

    static View loading(Context c) {
        FrameLayout f = new FrameLayout(c);
        ProgressBar p = new ProgressBar(c);
        p.getIndeterminateDrawable().setColorFilter(ACC, PorterDuff.Mode.SRC_IN);
        f.addView(p, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
        f.setPadding(0, dp(40), 0, dp(40));
        f.setLayoutParams(lp(MATCH, WRAP));
        return f;
    }
    static View state(Context c, String icon, String title, String msg) {
        LinearLayout l = vbox(c);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(dp(24), dp(44), dp(24), dp(44));
        l.addView(icon(c, icon, 36, MUT));
        TextView t = text(c, title, 16, TXT, true);
        t.setGravity(Gravity.CENTER);
        l.addView(t, lp(WRAP, WRAP, 0, 10, 0, 4));
        if (msg != null && !msg.isEmpty()) {
            TextView m = text(c, msg, 13, MUT, false);
            m.setGravity(Gravity.CENTER);
            l.addView(m);
        }
        l.setLayoutParams(lp(MATCH, WRAP));
        return l;
    }
    static TextView label(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 11, MUT, true);
        t.setLetterSpacing(0.07f);
        t.setLayoutParams(lp(WRAP, WRAP, 2, 16, 0, 8));
        return t;
    }
    static void click(View v, Runnable r) { v.setClickable(true); v.setOnClickListener(x -> r.run()); }
}
