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
    private final float radius;
    private final boolean dark;

    Glass(int tint, float radiusPx, boolean dark) {
        this.radius = radiusPx; this.dark = dark;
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
