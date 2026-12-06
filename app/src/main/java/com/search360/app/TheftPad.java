package com.search360.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnApplyWindowInsetsListener;
import android.view.WindowInsets;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.FrameLayout;

import java.util.Locale;

/**
 * Native touch controls for TheftCity, drawn as real Android views on top of the game's WebView (the game itself
 * still renders in the WebView). A left stick, a drag-to-look pad on the right and the buttons all feed the page
 * through the small TCTN bridge in tools/theft-touch.js. Stick and look values are pushed at most once per frame.
 * The pad stays hidden until the game reports that a run has started, so the title screen and menus get plain touches.
 */
final class TheftPad extends FrameLayout {
    private final WebView wv;
    private final float dp;
    private final Look look;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float mx, my, lookDx, lookDy;
    private boolean dirty, frameQueued, started, attached;

    TheftPad(Context c, WebView wv) {
        super(c);
        this.wv = wv;
        this.dp = c.getResources().getDisplayMetrics().density;
        setVisibility(INVISIBLE);
        setMotionEventSplittingEnabled(true);
        // keep the controls clear of display cutouts and system bars (the page does the same with env(safe-area-inset-*))
        setOnApplyWindowInsetsListener(new OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int l = in.getSystemWindowInsetLeft(), t = in.getSystemWindowInsetTop(), r = in.getSystemWindowInsetRight(), b = in.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 28) {
                    DisplayCutout dc = in.getDisplayCutout();
                    if (dc != null) {
                        l = Math.max(l, dc.getSafeInsetLeft()); t = Math.max(t, dc.getSafeInsetTop());
                        r = Math.max(r, dc.getSafeInsetRight()); b = Math.max(b, dc.getSafeInsetBottom());
                    }
                }
                setPadding(l, t, r, b);
                return in;
            }
        });

        look = new Look(c);
        addView(look, new LayoutParams(0, -1, Gravity.RIGHT | Gravity.TOP));

        add(new Stick(c), 150, 150, Gravity.LEFT | Gravity.BOTTOM, 24, 0, 0, 28);

        add(btn("FIRE", true, "TCTN.hold('fire',true)", "TCTN.hold('fire',false)"), 92, 92, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 24, 110);
        add(btn("JUMP", true, "TCTN.key('Space',true)", "TCTN.key('Space',false)"), 74, 74, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 110, 24);
        add(btn("ENTER", true, "TCTN.tap('KeyF')", null), 74, 74, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 24, 24);
        add(btn("ACT", true, "TCTN.tap('KeyE')", null), 62, 62, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 196, 86);
        add(btn("AIM", true, "TCTN.hold('aim',true)", "TCTN.hold('aim',false)"), 58, 58, Gravity.RIGHT | Gravity.BOTTOM, 0, 0, 128, 150);
        add(btn("RUN", true, "TCTN.hold('sprint',true)", "TCTN.hold('sprint',false)"), 62, 62, Gravity.LEFT | Gravity.BOTTOM, 190, 0, 0, 90);

        add(btn("PHONE", false, "TCTN.tap('Tab')", null), 64, 34, Gravity.LEFT | Gravity.TOP, 24, 12, 0, 0);
        add(btn("MAP", false, "TCTN.tap('KeyM')", null), 56, 34, Gravity.LEFT | Gravity.TOP, 94, 12, 0, 0);
        add(btn("CAM", false, "TCTN.tap('KeyC')", null), 56, 34, Gravity.LEFT | Gravity.TOP, 156, 12, 0, 0);
        add(btn("HORN", false, "TCTN.tap('KeyH')", null), 60, 34, Gravity.LEFT | Gravity.TOP, 218, 12, 0, 0);

        add(btn("PAUSE", false, "TCTN.tap('Escape')", null), 64, 34, Gravity.RIGHT | Gravity.TOP, 0, 12, 24, 0);
        add(btn("OK", false, "TCTN.tap('Enter')", null), 48, 34, Gravity.RIGHT | Gravity.TOP, 0, 12, 94, 0);
        add(btn("GUN", false, "TCTN.weapon()", null), 56, 34, Gravity.RIGHT | Gravity.TOP, 0, 12, 148, 0);
        add(btn("ROLL", false, "TCTN.tap('KeyX')", null), 56, 34, Gravity.RIGHT | Gravity.TOP, 0, 12, 210, 0);
        add(btn("RESCUE", false, "TCTN.tap('KeyR')", null), 76, 34, Gravity.RIGHT | Gravity.TOP, 0, 12, 272, 0);
    }

    private void add(View v, int wDp, int hDp, int gravity, int l, int t, int r, int b) {
        LayoutParams lp = new LayoutParams(Math.round(wDp * dp), Math.round(hDp * dp), gravity);
        lp.setMargins(Math.round(l * dp), Math.round(t * dp), Math.round(r * dp), Math.round(b * dp));
        addView(v, lp);
    }

    private Btn btn(String label, boolean round, String down, String up) { return new Btn(getContext(), label, round, down, up); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        LayoutParams lp = (LayoutParams) look.getLayoutParams();
        int lw = Math.round(w * 0.55f);
        if (lp.width != lw) { lp.width = lw; look.setLayoutParams(lp); }
    }

    boolean isStarted() { return started; }

    /** Runs a snippet in the game page. */
    void js(String code) {
        WebView w = wv;
        if (w != null) w.evaluateJavascript("(function(){try{" + code + "}catch(e){}})()", null);
    }

    // ---- sending stick and look values, at most once per frame ----
    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long t) {
            frameQueued = false;
            if (!dirty) return;
            dirty = false;
            float dx = lookDx, dy = lookDy;
            lookDx = lookDy = 0;
            js(String.format(Locale.US, "TCTN.set(%.3f,%.3f,%.2f,%.2f)", mx, my, dx, dy));
        }
    };

    private void queue() {
        dirty = true;
        if (!frameQueued) { frameQueued = true; Choreographer.getInstance().postFrameCallback(frame); }
    }

    void setMove(float x, float y) { mx = x; my = y; queue(); }
    void addLook(float dxDp, float dyDp) { lookDx += dxDp; lookDy += dyDp; queue(); }

    // ---- show the pad only while a run is in progress ----
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!attached || wv == null) return;
            wv.evaluateJavascript("(window.TCTN&&TCTN.started())?1:0", new ValueCallback<String>() {
                @Override public void onReceiveValue(String v) {
                    boolean s = "1".equals(v);
                    if (s != started) {
                        started = s;
                        setVisibility(s ? VISIBLE : INVISIBLE);
                        if (!s) setMove(0, 0);
                    }
                }
            });
            handler.postDelayed(this, 400);
        }
    };

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); attached = true; requestApplyInsets(); handler.post(poll); }
    @Override protected void onDetachedFromWindow() {
        attached = false;
        handler.removeCallbacks(poll);
        Choreographer.getInstance().removeFrameCallback(frame);
        super.onDetachedFromWindow();
    }

    // ---- views ----
    private static final class Btn extends View {
        private final String label, down, up;
        private final boolean round;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private boolean pressed;

        Btn(Context c, String label, boolean round, String down, String up) {
            super(c);
            this.label = label; this.round = round; this.down = down; this.up = up;
            float d = c.getResources().getDisplayMetrics().density;
            t.setColor(0xFFFFFFFF); t.setTextAlign(Paint.Align.CENTER); t.setFakeBoldText(true); t.setTextSize(11 * d);
            p.setStrokeWidth(2 * d);
        }

        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight();
            r.set(d, d, w - d, h - d);
            p.setStyle(Paint.Style.FILL); p.setColor(pressed ? 0x66FFFFFF : 0x55000000);
            if (round) c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2 - d, p); else c.drawRoundRect(r, 10 * d, 10 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setColor(0x77FFFFFF);
            if (round) c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2 - d, p); else c.drawRoundRect(r, 10 * d, 10 * d, p);
            c.drawText(label, w / 2, h / 2 - (t.descent() + t.ascent()) / 2, t);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            TheftPad pad = (TheftPad) getParent();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = true; invalidate();
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    pad.js(down);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (pressed) { pressed = false; invalidate(); if (up != null) pad.js(up); }
                    return true;
                default:
                    return true;
            }
        }
    }

    private static final class Stick extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float kx, ky;

        Stick(Context c) { super(c); p.setStrokeWidth(2 * c.getResources().getDisplayMetrics().density); }

        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight(), R = reach();
            p.setStyle(Paint.Style.FILL); p.setColor(0x33000000);
            c.drawCircle(w / 2, h / 2, w / 2 - d, p);
            p.setStyle(Paint.Style.STROKE); p.setColor(0x55FFFFFF);
            c.drawCircle(w / 2, h / 2, w / 2 - d, p);
            float kxp = w / 2 + kx * R, kyp = h / 2 + ky * R;
            p.setStyle(Paint.Style.FILL); p.setColor(0x55FFFFFF);
            c.drawCircle(kxp, kyp, 32 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setColor(0xFFFFFFFF);
            c.drawCircle(kxp, kyp, 32 * d, p);
        }

        private float reach() { return 56 * getResources().getDisplayMetrics().density; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            TheftPad pad = (TheftPad) getParent();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE: {
                    float R = reach(), dx = e.getX() - getWidth() / 2f, dy = e.getY() - getHeight() / 2f, dist = (float) Math.hypot(dx, dy);
                    if (dist > R) { dx *= R / dist; dy *= R / dist; }
                    kx = dx / R; ky = dy / R;
                    invalidate();
                    pad.setMove(kx, ky);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    kx = ky = 0; invalidate();
                    pad.setMove(0, 0);
                    return true;
                default:
                    return true;
            }
        }
    }

    /** Drag to look. A short tap that lands on a page control (not the game canvas) is passed through to the page. */
    private static final class Look extends View {
        private float lx, ly, sx, sy;
        private long t0;

        Look(Context c) { super(c); }

        @Override public boolean onTouchEvent(final MotionEvent e) {
            final TheftPad pad = (TheftPad) getParent();
            float d = getResources().getDisplayMetrics().density;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lx = sx = e.getX(); ly = sy = e.getY(); t0 = SystemClock.uptimeMillis();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    pad.addLook((e.getX() - lx) / d, (e.getY() - ly) / d);
                    lx = e.getX(); ly = e.getY();
                    return true;
                case MotionEvent.ACTION_UP: {
                    boolean tap = SystemClock.uptimeMillis() - t0 < 250 && Math.hypot(e.getX() - sx, e.getY() - sy) < 10 * d;
                    if (tap) pad.passTap(e.getX() + getLeft(), e.getY() + getTop(), d);
                    return true;
                }
                default:
                    return true;
            }
        }
    }

    /** Sends a tap to the page when it hits a non-canvas element (menus, the phone, shop panels). */
    void passTap(final float x, final float y, float density) {
        final WebView w = wv;
        if (w == null) return;
        String q = String.format(Locale.US, "(function(){var e=document.elementFromPoint(%.1f,%.1f);return e&&e.tagName!=='CANVAS'&&e!==document.body&&e!==document.documentElement?1:0})()", x / density, y / density);
        w.evaluateJavascript(q, new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if (!"1".equals(v)) return;
                long now = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
                MotionEvent up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0);
                w.dispatchTouchEvent(down);
                w.dispatchTouchEvent(up);
                down.recycle();
                up.recycle();
            }
        });
    }
}
