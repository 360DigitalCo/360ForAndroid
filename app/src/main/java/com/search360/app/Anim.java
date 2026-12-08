package com.search360.app;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.Keyframe;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

/** An ImageView that remembers which icon it shows, so taps anywhere in the app can animate it. */
final class IconView extends ImageView {
    final String name;
    int color;
    Animator running;
    boolean avdRunning;
    IconView(Context c, String name) { super(c); this.name = name; }
}

/** Per-icon tap animations. MainActivity calls Anim.onTap() for every finished tap; no call sites need changing. */
final class Anim {

    /** Find the clickable view under the finger, then play the animation of the first icon inside it. */
    static void onTap(View root, float x, float y) {
        View hit = clickableAt(root, x, y);
        if (hit == null) return;
        IconView ic = iconIn(hit);
        if (ic != null) {
            play(ic);
            hit.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);   // honours the system touch-feedback setting
        }
    }

    private static View clickableAt(View v, float x, float y) {
        if (v.getVisibility() != View.VISIBLE) return null;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        if (x < loc[0] || y < loc[1] || x > loc[0] + v.getWidth() || y > loc[1] + v.getHeight()) return null;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View r = clickableAt(g.getChildAt(i), x, y);
                if (r != null) return r;
            }
        }
        return v.isClickable() ? v : null;
    }
    private static IconView iconIn(View v) {
        if (v instanceof IconView) return (IconView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { IconView r = iconIn(g.getChildAt(i)); if (r != null) return r; }
        }
        return null;
    }

    private static PropertyValuesHolder kf(String prop, float[] t, float[] val) {
        Keyframe[] k = new Keyframe[t.length];
        for (int i = 0; i < t.length; i++) k[i] = Keyframe.ofFloat(t[i], val[i]);
        return PropertyValuesHolder.ofKeyframe(prop, k);
    }
    private static final float[] T5 = {0, .25f, .5f, .75f, 1};

    /** Lucide Animated icon (res/drawable/avd_<name>.xml). Returns false when this icon has none. */
    private static boolean playAvd(final IconView v) {
        if (v.avdRunning) return true;
        android.graphics.drawable.Drawable cur = v.getDrawable();
        if (cur instanceof android.graphics.drawable.AnimatedVectorDrawable) {
            android.graphics.drawable.AnimatedVectorDrawable avd = (android.graphics.drawable.AnimatedVectorDrawable) cur;
            try { avd.stop(); avd.reset(); avd.start(); } catch (Throwable t) { return false; }   // frame 0 is the resting icon, so replaying never jumps
            return true;
        }
        int id = v.getResources().getIdentifier("avd_" + v.name.replace('-', '_'), "drawable", v.getContext().getPackageName());
        if (id == 0) return false;
        try {
            final android.graphics.drawable.Drawable base = v.getDrawable();
            android.graphics.drawable.Drawable d = v.getResources().getDrawable(id, v.getContext().getTheme()).mutate();
            if (!(d instanceof android.graphics.drawable.Animatable)) return false;
            if (v.getColorFilter() != null) d.setColorFilter(v.getColorFilter()); else if (v.color != 0) d.setColorFilter(v.color, android.graphics.PorterDuff.Mode.SRC_IN);
            v.setImageDrawable(d);
            v.avdRunning = true;
            final Runnable restore = new Runnable() { @Override public void run() { if (v.avdRunning) { v.avdRunning = false; v.setImageDrawable(base); } } };
            if (d instanceof android.graphics.drawable.AnimatedVectorDrawable) {
                ((android.graphics.drawable.AnimatedVectorDrawable) d).registerAnimationCallback(new android.graphics.drawable.Animatable2.AnimationCallback() {
                    @Override public void onAnimationEnd(android.graphics.drawable.Drawable dd) { v.post(restore); }
                });
            }
            ((android.graphics.drawable.Animatable) d).start();
            v.postDelayed(restore, 1600);   // safety net if the end callback never fires
            return true;
        } catch (Exception e) { v.avdRunning = false; return false; }
    }

    static void play(IconView v) {
        if (playAvd(v)) return;
        if (v.running != null) v.running.cancel();
        reset(v);
        float d = Ui.density;
        String n = v.name == null ? "" : v.name;
        PropertyValuesHolder[] p;
        long ms = 520;
        android.animation.TimeInterpolator ip = new DecelerateInterpolator();
        v.setPivotX(v.getWidth() / 2f); v.setPivotY(v.getHeight() / 2f);
        switch (n) {
            case "home":   // the door: squash against the floor, swing up, bounce back
                v.setPivotY(v.getHeight());
                p = new PropertyValuesHolder[]{kf("scaleY", T5, new float[]{1, .78f, 1.16f, .96f, 1}), kf("scaleX", T5, new float[]{1, 1.1f, .94f, 1.02f, 1}), kf("translationY", T5, new float[]{0, 0, -5 * d, 0, 0})};
                ms = 560; break;
            case "search": // magnifying glass spin
                p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, 360), kf("scaleX", new float[]{0, .5f, 1}, new float[]{1, 1.2f, 1}), kf("scaleY", new float[]{0, .5f, 1}, new float[]{1, 1.2f, 1})};
                ms = 600; ip = new android.view.animation.AccelerateDecelerateInterpolator(); break;
            case "mail":   // lift out of the envelope and slide back in
                p = new PropertyValuesHolder[]{kf("translationY", new float[]{0, .35f, .7f, 1}, new float[]{0, -7 * d, -2 * d, 0}), kf("rotationX", new float[]{0, .35f, 1}, new float[]{0, -35, 0}), kf("scaleX", new float[]{0, .35f, 1}, new float[]{1, 1.12f, 1})};
                ms = 560; break;
            case "chat": case "ai": case "send":
                if (n.equals("send")) { p = new PropertyValuesHolder[]{kf("translationX", new float[]{0, .5f, .51f, 1}, new float[]{0, 14 * d, -14 * d, 0}), kf("alpha", new float[]{0, .5f, .51f, 1}, new float[]{1, 0, 0, 1})}; ms = 480; }
                else p = new PropertyValuesHolder[]{kf("rotation", T5, new float[]{0, -14, 12, -6, 0}), kf("scaleX", T5, new float[]{1, 1.12f, 1.08f, 1.02f, 1}), kf("scaleY", T5, new float[]{1, 1.12f, 1.08f, 1.02f, 1})};
                break;
            case "grid": case "apps":
                p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, 90), kf("scaleX", new float[]{0, .5f, 1}, new float[]{1, .8f, 1}), kf("scaleY", new float[]{0, .5f, 1}, new float[]{1, .8f, 1})}; break;
            case "sun": case "moon": case "refresh": case "clock": case "swap": case "redo":
                p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, 360)}; ms = n.equals("clock") ? 700 : 560; ip = new android.view.animation.AccelerateDecelerateInterpolator(); break;
            case "undo":
                p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, -360)}; ip = new android.view.animation.AccelerateDecelerateInterpolator(); break;
            case "plus": p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, 180), kf("scaleX", new float[]{0, .5f, 1}, new float[]{1, 1.25f, 1}), kf("scaleY", new float[]{0, .5f, 1}, new float[]{1, 1.25f, 1})}; break;
            case "x": p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, 90), kf("scaleX", new float[]{0, .5f, 1}, new float[]{1, .75f, 1}), kf("scaleY", new float[]{0, .5f, 1}, new float[]{1, .75f, 1})}; break;
            case "star": case "star-fill":
                p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotation", 0, 144), kf("scaleX", new float[]{0, .5f, 1}, new float[]{1, 1.45f, 1}), kf("scaleY", new float[]{0, .5f, 1}, new float[]{1, 1.45f, 1})}; break;
            case "check": p = new PropertyValuesHolder[]{kf("scaleX", T5, new float[]{1, .6f, 1.35f, .95f, 1}), kf("scaleY", T5, new float[]{1, .6f, 1.35f, .95f, 1})}; break;
            case "trash": case "alert": case "lock": case "mic_off": case "bag":
                p = new PropertyValuesHolder[]{kf("rotation", new float[]{0, .15f, .35f, .55f, .75f, 1}, new float[]{0, -14, 12, -9, 5, 0})}; ms = 460; break;
            case "pen": case "edit": case "note": case "doc": case "paperclip":
                p = new PropertyValuesHolder[]{kf("rotation", T5, new float[]{0, -22, 10, -4, 0}), kf("translationX", T5, new float[]{0, -2 * d, 2 * d, 0, 0})}; break;
            case "back": p = new PropertyValuesHolder[]{kf("translationX", T5, new float[]{0, -7 * d, 2 * d, -1 * d, 0})}; break;
            case "down": p = new PropertyValuesHolder[]{kf("translationY", T5, new float[]{0, 7 * d, -2 * d, 1 * d, 0})}; break;
            case "external": p = new PropertyValuesHolder[]{kf("translationX", T5, new float[]{0, 6 * d, -1 * d, 0, 0}), kf("translationY", T5, new float[]{0, -6 * d, 1 * d, 0, 0})}; break;
            case "play": p = new PropertyValuesHolder[]{kf("translationX", T5, new float[]{0, 6 * d, -1 * d, 0, 0}), kf("scaleX", T5, new float[]{1, 1.2f, 1, 1, 1}), kf("scaleY", T5, new float[]{1, 1.2f, 1, 1, 1})}; break;
            case "gamepad": p = new PropertyValuesHolder[]{kf("rotation", T5, new float[]{0, -16, 16, -8, 0}), kf("translationY", T5, new float[]{0, -3 * d, 0, -1 * d, 0})}; break;
            case "video": case "users": case "user": p = new PropertyValuesHolder[]{kf("scaleX", T5, new float[]{1, 1.25f, .92f, 1.06f, 1}), kf("scaleY", T5, new float[]{1, 1.25f, .92f, 1.06f, 1})}; break;
            case "cloud": case "rain": case "snow": case "fog": case "storm": case "news":
                p = new PropertyValuesHolder[]{kf("translationY", T5, new float[]{0, -6 * d, 1 * d, -1 * d, 0}), kf("translationX", T5, new float[]{0, 3 * d, -2 * d, 1 * d, 0})}; break;
            case "trend": p = new PropertyValuesHolder[]{kf("translationY", T5, new float[]{0, -6 * d, 2 * d, 0, 0}), kf("translationX", T5, new float[]{0, 4 * d, -1 * d, 0, 0})}; break;
            case "map": case "pin": p = new PropertyValuesHolder[]{kf("translationY", new float[]{0, .3f, .6f, .8f, 1}, new float[]{0, -9 * d, 0, -3 * d, 0})}; ms = 560; break;
            case "translate": p = new PropertyValuesHolder[]{PropertyValuesHolder.ofFloat("rotationY", 0, 360)}; ms = 600; break;
            case "link": case "hash": p = new PropertyValuesHolder[]{kf("rotation", T5, new float[]{0, -30, 20, -8, 0}), kf("scaleX", T5, new float[]{1, 1.2f, 1.1f, 1, 1}), kf("scaleY", T5, new float[]{1, 1.2f, 1.1f, 1, 1})}; break;
            case "list": case "sliders": p = new PropertyValuesHolder[]{kf("translationX", T5, new float[]{0, 5 * d, -3 * d, 1 * d, 0})}; break;
            default: p = new PropertyValuesHolder[]{kf("scaleX", new float[]{0, .35f, .7f, 1}, new float[]{1, .78f, 1.18f, 1}), kf("scaleY", new float[]{0, .35f, .7f, 1}, new float[]{1, .78f, 1.18f, 1})}; ms = 380;
        }
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(v, p);
        a.setDuration(ms);
        a.setInterpolator(ip);
        final IconView fv = v;
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { reset(fv); }
            @Override public void onAnimationCancel(Animator an) { reset(fv); }
        });
        v.running = a;
        a.start();
    }
    private static void reset(View v) {
        v.setRotation(0); v.setRotationX(0); v.setRotationY(0); v.setScaleX(1); v.setScaleY(1);
        v.setTranslationX(0); v.setTranslationY(0); v.setAlpha(1);
    }
}
