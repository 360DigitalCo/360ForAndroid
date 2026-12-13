package com.search360.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/**
 * Zero-G liquid glass. Each pane shows a frosted, slightly magnified copy of the backdrop behind it (a low-resolution
 * render of the same backdrop, so it is blurred by construction), then a thin tint, a bright specular rim and cool
 * edge glow. Works on API 24: no backdrop-blur API is needed.
 */
final class Glass extends GradientDrawable {
    private static Bitmap frost;
    private static String frostKey = "";
    private static final int DIV = 14;
    private final Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static Bitmap lensBmp;
    private static String lensKey = "";
    private static final int LDIV = 3;
    private final float radius;
    private final boolean dark;
    private final int tintColor;
    private float press;   // 0..1, how far the finger is pressing; driven by GlassSpring
    private Object lens;   // GlassLens on API 33+, created lazily so older devices never load the class

    /** Pressing swells the pane and makes the lens bend more and the rim catch more light. */
    void setPress(float p) { press = p; invalidateSelf(); }

    Glass(int tint, float radiusPx, boolean dark) {
        this.radius = radiusPx; this.dark = dark; this.tintColor = tint;
        setColor(tint);
        setCornerRadius(radiusPx);
        ColorMatrix cm = new ColorMatrix(); cm.setSaturation(1.7f);
        bp.setColorFilter(new ColorMatrixColorFilter(cm));
        rim.setStyle(Paint.Style.STROKE);
        sheen.setStyle(Paint.Style.FILL);
    }

    private static Bitmap frost() {
        String key = Ui.style + Ui.dark + Ui.sunLeft + Ui.screenW + "x" + Ui.screenH;
        if (frost == null || !key.equals(frostKey)) {
            int w = Math.max(8, Ui.screenW / DIV), h = Math.max(8, Ui.screenH / DIV);
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Backdrop d = new Backdrop(Ui.style, Ui.dark, Ui.sunLeft, 1f / DIV * Ui.density);
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            frost = b; frostKey = key;
        }
        return frost;
    }

    /** Medium-resolution backdrop the AGSL lens refracts (sharper than the frost copy, so stars bend visibly). */
    private static Bitmap lensBitmap() {
        String key = Ui.style + Ui.dark + Ui.sunLeft + Ui.screenW + "x" + Ui.screenH;
        if (lensBmp == null || !key.equals(lensKey)) {
            int w = Math.max(8, Ui.screenW / LDIV), h = Math.max(8, Ui.screenH / LDIV);
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Backdrop d = new Backdrop(Ui.style, Ui.dark, Ui.sunLeft, 1f / LDIV * Ui.density);
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            lensBmp = b; lensKey = key;
        }
        return lensBmp;
    }

    private View host() {
        Drawable.Callback cb = getCallback();
        for (int i = 0; i < 6 && cb != null; i++) {
            if (cb instanceof View) return (View) cb;
            if (cb instanceof Drawable) cb = ((Drawable) cb).getCallback(); else break;
        }
        return null;
    }

    @Override public void draw(Canvas cv) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float w = b.width(), h = b.height();
        RectF r = new RectF(b);
        float rad = Math.min(radius, Math.min(w, h) / 2f);
        View v = host();
        if (v != null && Ui.screenW > 0 && android.os.Build.VERSION.SDK_INT >= 33) {
            int[] wl = new int[2];
            v.getLocationInWindow(wl);
            if (lens == null) lens = new GlassLens();
            // Gallium is lit from the top left and bends light a little more than Zero-G.
            boolean gal = Ui.style.equals("gallium");
            if (((GlassLens) lens).draw(cv, r, rad, Ui.density, dark, tintColor, gal || Ui.sunLeft, lensBitmap(),
                    1f / LDIV, wl[0], wl[1], press, gal ? 1.2f : 1f)) return;
        }
        if (v != null && Ui.screenW > 0) {
            int[] loc = new int[2];
            v.getLocationInWindow(loc);
            Bitmap fb = frost();
            float sx = fb.getWidth() / (float) Ui.screenW, sy = fb.getHeight() / (float) Ui.screenH;
            float cx = loc[0] + b.centerX(), cy = loc[1] + b.centerY();
            float lens = .93f;     // magnify a little, like a thick glass lens
            Rect src = new Rect(Math.round((cx - w * lens / 2) * sx), Math.round((cy - h * lens / 2) * sy),
                Math.round((cx + w * lens / 2) * sx), Math.round((cy + h * lens / 2) * sy));
            Path clip = new Path();
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            cv.drawBitmap(fb, src, b, bp);
            // edge lens: the outer bezel shows a stronger magnification, like light bending at a thick glass edge
            float bez = Math.min(Math.min(w, h) / 2f, 18 * Ui.density);
            if (bez > 4) {
                Path inner = new Path();
                inner.addRoundRect(new RectF(r.left + bez, r.top + bez, r.right - bez, r.bottom - bez),
                    Math.max(0, rad - bez), Math.max(0, rad - bez), Path.Direction.CW);
                Path ring = new Path(clip);
                if (ring.op(inner, Path.Op.DIFFERENCE)) {
                    float l2 = .74f;
                    Rect s2 = new Rect(Math.round((cx - w * l2 / 2) * sx), Math.round((cy - h * l2 / 2) * sy),
                        Math.round((cx + w * l2 / 2) * sx), Math.round((cy + h * l2 / 2) * sy));
                    cv.save();
                    cv.clipPath(ring);
                    cv.drawBitmap(fb, s2, b, bp);
                    cv.restore();
                }
            }
            cv.restore();
        }
        super.draw(cv);   // thin tint over the frosted layer

        float d = Ui.density;
        // top specular sheen
        sheen.setShader(new LinearGradient(0, r.top, 0, r.top + h * .55f, dark ? 0x40FFFFFF : 0x80FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        Path sp = new Path(); sp.addRoundRect(new RectF(r.left + d, r.top + d, r.right - d, r.top + h * .55f), rad, rad, Path.Direction.CW);
        cv.drawPath(sp, sheen);
        sheen.setShader(null);
        // soft inner glow along the lower/right edge (refracted cool light)
        rim.setStrokeWidth(4 * d);
        rim.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, 0x00FFFFFF, dark ? 0x558C9BFF : 0x558C9BFF, Shader.TileMode.CLAMP));
        cv.drawRoundRect(new RectF(r.left + 2.5f * d, r.top + 2.5f * d, r.right - 2.5f * d, r.bottom - 2.5f * d), rad, rad, rim);
        // crisp specular rim: bright top-left, fading, brighter again at the opposite corner
        rim.setStrokeWidth(1.5f * d);
        rim.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
            new int[]{0xF2FFFFFF, 0x33FFFFFF, 0x1AFFFFFF, 0xB3FFFFFF}, new float[]{0, .35f, .65f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRoundRect(new RectF(r.left + .75f * d, r.top + .75f * d, r.right - .75f * d, r.bottom - .75f * d), rad, rad, rim);
        rim.setShader(null);
    }
}
