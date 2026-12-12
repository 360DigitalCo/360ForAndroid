package com.search360.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * AURA's voice meter: a row of rounded bars, flat and white with a single accent, like a studio level meter rather than a
 * glowing sci-fi orb. Idle bars rest as small dots, listening and speaking bars rise and fall with the level, thinking
 * sends a quiet wave across. Same API as before: {@link #setState(int)}, {@link #setLevel(float)}, {@link #setSynthetic(boolean)}.
 */
final class AuraOrb extends View {
    static final int IDLE = 0, LISTEN = 1, THINK = 2, SPEAK = 3;

    private static final int N = 21;
    private static final int ACCENT = 0xFF3B82F6, WHITE = 0xFFF1F5F9;

    private volatile float target;
    private float level;
    private int state = IDLE;
    private boolean synthetic;
    private final long t0 = SystemClock.uptimeMillis();
    private final float[] h = new float[N];
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float d;

    AuraOrb(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
    }

    void setState(int s) { state = s; if (s == IDLE || s == THINK) target = 0f; invalidate(); }

    /** Voice or audio loudness, 0..1. Safe to call from any thread. */
    void setLevel(float l) { target = Math.max(0f, Math.min(1f, l)); }

    /** When real audio levels are unavailable while speaking, fake a natural speech rhythm. */
    void setSynthetic(boolean b) { synthetic = b; }

    @Override protected void onDraw(Canvas cv) {
        float t = (SystemClock.uptimeMillis() - t0) / 1000f;
        float tg = target;
        if (state == IDLE) tg = 0f;
        else if (state == SPEAK && synthetic) tg = clamp(0.45f + 0.25f * (float) Math.sin(t * 7.3f) + 0.15f * (float) Math.sin(t * 12.9f + 1.3f));
        level += (tg - level) * (tg > level ? 0.5f : 0.15f);

        float w = getWidth(), ht = getHeight();
        float bw = 4f * d, gap = 5f * d, total = N * bw + (N - 1) * gap;
        float x0 = (w - total) / 2f, cy = ht / 2f, maxH = ht * 0.92f, minH = bw;
        boolean live = state == LISTEN || state == SPEAK;
        bar.setColor(live ? ACCENT : WHITE);

        for (int i = 0; i < N; i++) {
            float pos = (i - (N - 1) / 2f) / ((N - 1) / 2f);          // -1..1
            float env = 1f - 0.65f * pos * pos;                        // taller in the middle
            float want;
            if (live) {
                float wob = 0.5f + 0.5f * (float) Math.sin(t * 9f + i * 1.7f) * (float) Math.sin(t * 5.3f - i * 0.9f);
                want = minH + (maxH - minH) * clamp(level * env * (0.55f + 0.7f * wob));
            } else if (state == THINK) {
                float wave = 0.5f + 0.5f * (float) Math.sin(t * 5f - i * 0.55f);
                want = minH + (maxH * 0.42f - minH) * wave * env;
            } else {
                want = minH;
            }
            h[i] += (want - h[i]) * 0.3f;
            float bh = Math.max(minH, h[i]);
            float x = x0 + i * (bw + gap);
            rect.set(x, cy - bh / 2f, x + bw, cy + bh / 2f);
            bar.setAlpha(live || state == THINK ? 255 : 120);
            cv.drawRoundRect(rect, bw / 2f, bw / 2f, bar);
        }
        if (getVisibility() == VISIBLE && isAttachedToWindow()) postInvalidateOnAnimation();
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
}
