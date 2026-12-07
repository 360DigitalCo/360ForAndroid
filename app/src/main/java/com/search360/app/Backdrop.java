package com.search360.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.Random;

/**
 * Painted backdrops for the web's Wide, Gallium and Zero-G surface styles. Drawn from the same radial-gradient
 * recipes as wide.css, gallium.css and 360ZeroG.css. Static (no blur: the framework has no backdrop blur on API 24+).
 */
final class Backdrop extends Drawable {
    private final String style;
    private final boolean dark, sunLeft;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float unit;
    private float[] stars;   // x, y, r, alpha (all 0..1 except r in dp)

    Backdrop(String style, boolean dark, boolean sunLeft) { this(style, dark, sunLeft, Ui.density); }

    /** unit: pixels per dp for stars and the sun (smaller for the low-res frost copy). */
    Backdrop(String style, boolean dark, boolean sunLeft, float unit) {
        this.unit = unit;
        this.style = style; this.dark = dark; this.sunLeft = sunLeft;
        if (style.equals("zerog")) {
            Random r = new Random(360);
            int n = 170;
            stars = new float[n * 4];
            for (int i = 0; i < n; i++) {
                stars[i * 4] = r.nextFloat(); stars[i * 4 + 1] = r.nextFloat();
                stars[i * 4 + 2] = .5f + r.nextFloat() * 1.1f; stars[i * 4 + 3] = .25f + r.nextFloat() * .7f;
            }
        }
    }

    /** One soft ellipse: centre as a fraction of the box, radii as fractions of width and height. */
    private void blob(Canvas cv, Rect b, float cx, float cy, float rx, float ry, int color) {
        float w = b.width(), h = b.height();
        float r = Math.max(rx * w, ry * h);
        p.setShader(new RadialGradient(0, 0, r, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        cv.save();
        cv.translate(b.left + cx * w, b.top + cy * h);
        cv.scale(rx * w / r, ry * h / r);
        cv.drawCircle(0, 0, r, p);
        cv.restore();
        p.setShader(null);
    }
    private static int rgba(int r, int g, int b, double a) { return ((int) Math.round(a * 255) << 24) | (r << 16) | (g << 8) | b; }

    @Override public void draw(Canvas cv) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        p.setStyle(Paint.Style.FILL);
        switch (style) {
            case "wide":
                cv.drawColor(dark ? 0xFF0A0F1E : 0xFFEEF3FB);
                blob(cv, b, .14f, .18f, .72f, .56f, rgba(59, 130, 246, dark ? .22 : .18));
                blob(cv, b, .86f, .80f, .58f, .72f, rgba(6, 182, 212, dark ? .18 : .15));
                blob(cv, b, .50f, .50f, .50f, .44f, rgba(139, 92, 246, dark ? .14 : .09));
                break;
            case "gallium":
                p.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    dark ? new int[]{0xFF111A34, 0xFF090E1C, 0xFF15102A} : new int[]{0xFFEDF5FF, 0xFFDCE7F7, 0xFFE9E5FC}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
                cv.drawRect(b, p); p.setShader(null);
                if (dark) {
                    blob(cv, b, 0f, 0f, .54f, .52f, rgba(87, 120, 255, .28));
                    blob(cv, b, 1.05f, .12f, .52f, .45f, rgba(58, 214, 219, .18));
                    blob(cv, b, .5f, 1.12f, .48f, .45f, rgba(146, 95, 255, .18));
                } else {
                    blob(cv, b, -.08f, -.12f, .70f, .52f, rgba(255, 255, 255, .95));
                    blob(cv, b, 1.08f, .08f, .53f, .42f, rgba(157, 195, 255, .65));
                    blob(cv, b, .54f, 1.10f, .54f, .45f, rgba(186, 159, 255, .33));
                }
                break;
            default: // zerog
                cv.drawColor(dark ? 0xFF070A24 : 0xFFC4CDFB);
                p.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * .65f, dark ? 0x7332329B : 0x736E82FF, 0x00000000, Shader.TileMode.CLAMP));
                cv.drawRect(b, p); p.setShader(null);
                blob(cv, b, .12f, .10f, .70f, .55f, dark ? rgba(110, 80, 220, .45) : rgba(176, 150, 255, .55));
                blob(cv, b, .88f, .85f, .60f, .60f, dark ? rgba(40, 110, 220, .38) : rgba(120, 190, 255, .55));
                blob(cv, b, .55f, .45f, .45f, .40f, dark ? rgba(180, 60, 170, .20) : rgba(255, 190, 230, .35));
                for (int i = 0; i < stars.length; i += 4) {
                    p.setColor(rgba(255, 255, 255, stars[i + 3] * (dark ? 1 : .55)));
                    cv.drawCircle(b.left + stars[i] * b.width(), b.top + stars[i + 1] * b.height(), stars[i + 2] * unit, p);
                }
                // the sun, on the chosen side
                float sx = sunLeft ? .12f : .88f, sy = .08f;
                blob(cv, b, sx, sy, .62f, .40f, rgba(255, 214, 140, dark ? .30 : .45));
                p.setColor(0xFFFFF1C2);
                cv.drawCircle(b.left + sx * b.width(), b.top + sy * b.height(), 16 * unit, p);
                break;
        }
    }
    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
