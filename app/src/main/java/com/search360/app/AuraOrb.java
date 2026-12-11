package com.search360.app;

import android.animation.ArgbEvaluator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.view.View;

/**
 * AURA's living orb. It breathes when idle, wobbles and swells with your voice while listening, spins while thinking and
 * pulses with the answer while speaking. Fed by {@link #setLevel(float)} (0..1); one draw loop, no allocations per frame.
 */
final class AuraOrb extends View {
    static final int IDLE = 0, LISTEN = 1, THINK = 2, SPEAK = 3;

    private static final int BLUE = 0xFF3B82F6, CYAN = 0xFF22D3EE, VIOLET = 0xFF8B5CF6;

    private volatile float target;
    private float level, spk, lis, thk;
    private int state = IDLE;
    private boolean synthetic;
    private final long t0 = SystemClock.uptimeMillis();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG), core = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG), tint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();
    private final ArgbEvaluator ev = new ArgbEvaluator();
    private float cx, cy, r;

    AuraOrb(Context c) {
        super(c);
        ring.setStyle(Paint.Style.STROKE);
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeCap(Paint.Cap.ROUND);
    }

    void setState(int s) { state = s; if (s == IDLE || s == THINK) target = 0f; invalidate(); }

    /** Voice or audio loudness, 0..1. Safe to call from any thread. */
    void setLevel(float l) { target = Math.max(0f, Math.min(1f, l)); }

    /** When real audio levels are unavailable while speaking, fake a natural speech rhythm. */
    void setSynthetic(boolean b) { synthetic = b; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        cx = w / 2f; cy = h / 2f; r = Math.min(w, h) / 2f * 0.5f;
        glow.setShader(new RadialGradient(cx, cy, r * 2.1f, new int[]{0x883B82F6, 0x223B82F6, 0x003B82F6}, new float[]{0.25f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        core.setShader(new RadialGradient(cx - r * 0.25f, cy - r * 0.3f, r * 1.25f, new int[]{0xFFEFF6FF, 0xFF7FB2FF, 0xFF2563EB, 0xFF1E3A8A}, new float[]{0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        tint.setShader(new RadialGradient(cx, cy, r * 1.3f, new int[]{0x008B5CF6, 0xCC8B5CF6}, null, Shader.TileMode.CLAMP));
        arc.setShader(new SweepGradient(cx, cy, new int[]{0x0022D3EE, 0xFF22D3EE, 0xFF8B5CF6, 0x008B5CF6}, new float[]{0f, 0.4f, 0.8f, 1f}));
        arc.setStrokeWidth(getResources().getDisplayMetrics().density * 3.5f);
        ring.setStrokeWidth(getResources().getDisplayMetrics().density * 1.6f);
    }

    @Override protected void onDraw(Canvas cv) {
        float t = (SystemClock.uptimeMillis() - t0) / 1000f;
        float tg = target;
        if (state == IDLE) tg = 0.05f + 0.04f * (float) Math.sin(t * 1.7f);
        else if (state == THINK) tg = 0.12f + 0.05f * (float) Math.sin(t * 3.1f);
        else if (state == SPEAK && synthetic) tg = clamp(0.4f + 0.22f * (float) Math.sin(t * 7.3f) + 0.16f * (float) Math.sin(t * 12.9f + 1.3f) + 0.1f * (float) Math.sin(t * 3.7f));
        level += (tg - level) * (tg > level ? 0.45f : 0.12f);

        spk += ((state == SPEAK ? 1f : 0f) - spk) * 0.08f;
        lis += ((state == LISTEN ? 1f : 0f) - lis) * 0.08f;
        thk += ((state == THINK ? 1f : 0f) - thk) * 0.1f;

        // soft glow that swells with the level
        float gs = 1f + level * 0.55f;
        cv.save(); cv.scale(gs, gs, cx, cy); cv.drawCircle(cx, cy, r * 2.1f, glow); cv.restore();

        // wobbling rings: the voice makes them vibrate
        int c1 = (Integer) ev.evaluate(spk, state == LISTEN || lis > 0.5f ? CYAN : BLUE, VIOLET);
        int c2 = (Integer) ev.evaluate(Math.max(spk, lis * 0.6f), VIOLET, CYAN);
        drawRing(cv, r * (1.2f + level * 0.12f), 0.035f + level * 0.2f, 3, t * 1.4f, 0, c1, 0.9f);
        drawRing(cv, r * (1.34f + level * 0.16f), 0.03f + level * 0.17f, 5, -t * 1.9f, 1.7f, c2, 0.55f);
        drawRing(cv, r * (1.5f + level * 0.2f), 0.025f + level * 0.14f, 7, t * 2.3f, 3.1f, c1, 0.28f);

        // the orb itself
        float s = 1f + level * 0.2f + 0.015f * (float) Math.sin(t * 1.3f);
        cv.save(); cv.scale(s, s, cx, cy);
        cv.drawCircle(cx, cy, r, core);
        if (spk > 0.02f) { tint.setAlpha(Math.round(255 * spk * 0.9f)); cv.drawCircle(cx, cy, r, tint); }
        cv.restore();

        // thinking: a bright arc circles the orb
        if (thk > 0.03f) {
            arc.setAlpha(Math.round(255 * thk));
            cv.save(); cv.rotate(t * 280f, cx, cy);
            float ar = r * 1.18f; oval.set(cx - ar, cy - ar, cx + ar, cy + ar);
            cv.drawArc(oval, 0, 300, false, arc);
            cv.restore();
        }

        if (getVisibility() == VISIBLE && isAttachedToWindow()) postInvalidateOnAnimation();
    }

    private void drawRing(Canvas cv, float base, float amp, int k, float phase, float off, int color, float alpha) {
        path.reset();
        final int n = 72;
        for (int i = 0; i <= n; i++) {
            float a = (float) (i * 2 * Math.PI / n);
            float rr = base * (1f + amp * (float) Math.sin(a * k + phase + off) + amp * 0.5f * (float) Math.sin(a * (k + 2) - phase * 1.3f));
            float x = cx + rr * (float) Math.cos(a), y = cy + rr * (float) Math.sin(a);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        ring.setColor(color);
        ring.setAlpha(Math.round(255 * alpha * (0.55f + 0.45f * Math.min(1f, level * 2f + 0.3f))));
        cv.drawPath(path, ring);
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
}
