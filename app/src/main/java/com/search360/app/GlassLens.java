package com.search360.app;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

/**
 * Real liquid-glass lens for API 33+ (AGSL). The pane is a rounded-rect signed distance field with a curved bezel:
 * across the bezel the surface normal tilts from flat to edge-on, which bends (refracts) the backdrop sampled behind
 * it, splits the colour channels slightly (dispersion), lifts saturation, adds a thin Fresnel + directional specular
 * rim and a soft counter-light on the far edge. The centre stays almost flat and clear, as Apple's does.
 * Falls back (returns false) on any failure so Glass can use its Canvas approximation.
 */
@TargetApi(33)
final class GlassLens {
    private static final String SRC =
        "uniform shader img;\n" +
        "uniform float2 size;\n" +
        "uniform float radius;\n" +
        "uniform float dens;\n" +
        "uniform float dark;\n" +
        "uniform float4 tint;\n" +
        "uniform float2 light;\n" +
        "uniform float press;\n" +
        "uniform float lift;\n" +
        "float sdr(float2 p, float2 b, float r){ float2 q = abs(p) - b + r; return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r; }\n" +
        "half4 main(float2 fc){\n" +
        "  float2 c = size * 0.5;\n" +
        "  float2 p = fc - c;\n" +
        "  float d = sdr(p, c, radius);\n" +
        "  float mask = 1.0 - smoothstep(-1.0, 0.5, d);\n" +
        "  if (mask <= 0.0) return half4(0.0);\n" +
        "  float depth = max(-d, 0.0);\n" +
        "  float bez = min(min(size.x, size.y) * 0.5, 26.0 * dens);\n" +
        "  float s = clamp(depth / bez, 0.0, 1.0);\n" +
        "  float t = 1.0 - s;\n" +
        "  float e = 1.0;\n" +
        "  float2 g = float2(sdr(p + float2(e, 0.0), c, radius) - sdr(p - float2(e, 0.0), c, radius),\n" +
        "                    sdr(p + float2(0.0, e), c, radius) - sdr(p - float2(0.0, e), c, radius));\n" +
        "  float gl = length(g);\n" +
        "  float2 n = gl > 0.001 ? g / gl : float2(0.0, -1.0);\n" +
        "  float fade = smoothstep(0.0, 0.35, gl) * smoothstep(0.0, 2.0 * dens, depth);\n" +
        "  float disp = bez * 0.62 * lift * pow(t, 2.0) * fade * (1.0 + 0.45 * press);\n" +
        "  float2 base = c + (fc - c) * 0.975;\n" +
        "  float2 off = -n * disp;\n" +
        "  float blur = 2.0 * dens;\n" +
        "  float2 q = base + off;\n" +
        "  float3 col;\n" +
        "  col.r = img.eval(q + off * 0.10).r;\n" +
        "  col.b = img.eval(q - off * 0.10).b;\n" +
        "  col.g = 0.25 * (img.eval(q + float2(blur, 0.0)).g + img.eval(q - float2(blur, 0.0)).g +\n" +
        "                  img.eval(q + float2(0.0, blur)).g + img.eval(q - float2(0.0, blur)).g);\n" +
        "  float lum = dot(col, float3(0.299, 0.587, 0.114));\n" +
        "  col = mix(float3(lum), col, 1.45);\n" +
        "  col = mix(col, tint.rgb, tint.a);\n" +
        "  float2 L = normalize(light);\n" +
        "  float al = abs(dot(n, L));\n" +
        "  float rim = 1.0 - smoothstep(0.0, 1.7 * dens, depth);\n" +
        "  float spec = rim * (0.22 + 0.78 * pow(al, 2.4)) * (1.0 + 0.55 * press);\n" +
        "  float halo = (1.0 - smoothstep(0.0, bez * 0.9, depth)) * pow(max(dot(n, -L), 0.0), 2.0) * 0.20;\n" +
        "  float fres = pow(t, 3.0) * 0.14;\n" +
        "  float shade = pow(t, 2.0) * mix(0.07, 0.16, dark);\n" +
        "  float sheen = (1.0 - smoothstep(0.0, 0.55, fc.y / max(size.y, 1.0))) * 0.05 * (1.0 - dark * 0.4);\n" +
        "  col = col * (1.0 - shade) + float3(spec * 0.80 + halo + fres + sheen + press * 0.045);\n" +
        "  return half4(half3(clamp(col, 0.0, 1.0) * mask), half(mask));\n" +
        "}\n";

    private RuntimeShader rs;
    private BitmapShader bs;
    private Bitmap bound;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private boolean failed;

    boolean draw(Canvas cv, RectF r, float radius, float density, boolean dark, int tint, boolean sunLeft,
                 Bitmap lens, float scale, float winX, float winY, float press, float lift) {
        if (failed || !cv.isHardwareAccelerated()) return false;
        try {
            if (rs == null) rs = new RuntimeShader(SRC);
            if (bs == null || bound != lens) {
                bs = new BitmapShader(lens, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                bound = lens;
                rs.setInputShader("img", bs);
            }
            // shader local coords are the view's; map them to the lens bitmap via the window position
            m.reset();
            m.setScale(1f / scale, 1f / scale);
            m.postTranslate(-(winX + r.left), -(winY + r.top));
            bs.setLocalMatrix(m);
            rs.setFloatUniform("size", r.width(), r.height());
            rs.setFloatUniform("radius", radius);
            rs.setFloatUniform("dens", density);
            rs.setFloatUniform("dark", dark ? 1f : 0f);
            float a = ((tint >>> 24) & 255) / 255f;
            rs.setFloatUniform("tint", ((tint >> 16) & 255) / 255f, ((tint >> 8) & 255) / 255f, (tint & 255) / 255f, Math.min(a, .35f));
            rs.setFloatUniform("light", sunLeft ? -0.6f : 0.6f, -0.8f);
            rs.setFloatUniform("press", press);
            rs.setFloatUniform("lift", lift);
            paint.setShader(rs);
            cv.save();
            cv.translate(r.left, r.top);
            cv.drawRect(0, 0, r.width(), r.height(), paint);
            cv.restore();
            return true;
        } catch (Throwable t) {
            failed = true;
            return false;
        }
    }
}
