package com.search360.app;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;
import java.util.WeakHashMap;

/**
 * Spring physics for glass surfaces. A pane pressed by a finger is pulled towards "pressed" by a damped spring and
 * released back to rest with a little overshoot, the way glass controls move in the web's Gallium and Zero-G modes.
 * The spring value (0 at rest, 1 fully pressed, a little past 1 or below 0 while it rings) scales the view and is passed
 * to the glass lens. One frame callback steps every moving spring; it stops itself when everything is at rest.
 */
final class GlassSpring {
    private static final float K = 520f;          // stiffness
    private static final float C = 2f * (float) Math.sqrt(K) * .56f;   // damping: under-damped, so it overshoots
    private static final float SWELL = .045f;     // how much a fully pressed pane grows
    private static final WeakHashMap<View, GlassSpring> ALL = new WeakHashMap<>();
    private static final ArrayList<GlassSpring> RUNNING = new ArrayList<>();
    private static boolean posted;
    private static long last;

    private final View view;
    private float x, v, target;

    private GlassSpring(View view) { this.view = view; }

    /** The Glass behind a view's background (it may sit inside a ripple), or null if there is none. */
    static Glass glassOf(Drawable d) {
        if (d instanceof Glass) return (Glass) d;
        if (d instanceof LayerDrawable) {
            LayerDrawable l = (LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) {
                Glass g = glassOf(l.getDrawable(i));
                if (g != null) return g;
            }
        }
        return null;
    }

    static void press(View view, boolean down) {
        GlassSpring s = ALL.get(view);
        if (s == null) { s = new GlassSpring(view); ALL.put(view, s); }
        s.target = down ? 1f : 0f;
        if (!RUNNING.contains(s)) RUNNING.add(s);
        if (!posted) {
            posted = true;
            last = 0;
            Choreographer.getInstance().postFrameCallback(TICK);
        }
    }

    private static final Choreographer.FrameCallback TICK = new Choreographer.FrameCallback() {
        @Override public void doFrame(long nanos) {
            float dt = last == 0 ? 1f / 60f : Math.min((nanos - last) / 1e9f, 1f / 30f);
            last = nanos;
            for (int i = RUNNING.size() - 1; i >= 0; i--) {
                GlassSpring s = RUNNING.get(i);
                if (!s.step(dt)) RUNNING.remove(i);
            }
            if (RUNNING.isEmpty()) { posted = false; return; }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    /** One physics step (semi-implicit Euler, split into small slices so it stays stable). Returns false at rest. */
    private boolean step(float dt) {
        int n = Math.max(1, Math.round(dt / .004f));
        float h = dt / n;
        for (int i = 0; i < n; i++) {
            float a = K * (target - x) - C * v;
            v += a * h;
            x += v * h;
        }
        boolean rest = Math.abs(x - target) < .002f && Math.abs(v) < .02f;
        if (rest) { x = target; v = 0; }
        float sc = 1f + SWELL * x;
        view.setScaleX(sc);
        view.setScaleY(sc);
        Glass g = glassOf(view.getBackground());
        if (g != null) g.setPress(Math.max(0f, Math.min(1.2f, x)));
        return !rest;
    }
}
