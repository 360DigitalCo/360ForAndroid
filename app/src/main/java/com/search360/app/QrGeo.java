package com.search360.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Geometry of a styled QR code (dot shapes, finder frames, finder centres, gradient, logo hole), independent of Android
 * so the same shapes feed both the on-screen bitmap and the SVG export. Shapes are double[]:
 * {0, x, y, w, h, tl, tr, br, bl} for a rounded rectangle, {1, cx, cy, r} for a circle.
 */
final class QrGeo {
    static final class Style {
        int dot = 0xFF172033, bg = 0xFFFFFFFF, finder = 0xFF2563EB, finderDot = 0xFF172033, gradEnd = 0xFF38BDF8;
        String dotStyle = "rounded", finderStyle = "extra-rounded", finderDotStyle = "dot";
        boolean gradient;
        int correction = Qr.M;
        int margin = 16;
        String caption = "";
        boolean captionOn = true;
        boolean hasLogo;
        String logoDataUrl = "";            // for the SVG export
        Style copy() {
            Style s = new Style();
            s.dot = dot; s.bg = bg; s.finder = finder; s.finderDot = finderDot; s.gradEnd = gradEnd;
            s.dotStyle = dotStyle; s.finderStyle = finderStyle; s.finderDotStyle = finderDotStyle; s.gradient = gradient;
            s.correction = correction; s.margin = margin; s.caption = caption; s.captionOn = captionOn;
            s.hasLogo = hasLogo; s.logoDataUrl = logoDataUrl;
            return s;
        }
    }

    static final class Layout {
        double size, margin, cell, inner;
        double logoX, logoY, logoW;       // logo box in px (0 when none)
        final List<double[]> dots = new ArrayList<>(), rings = new ArrayList<>(), centers = new ArrayList<>();
    }

    static final double LOGO_SIZE = 0.27, LOGO_MARGIN = 5;

    /** @param logoAspect width/height of the logo image (the logo is fitted inside a square of 27% of the code). */
    static Layout layout(Qr q, Style st, double px, double logoAspect) {
        Layout L = new Layout();
        L.size = px; L.margin = Math.min(st.margin, px / 4);
        L.inner = px - 2 * L.margin; L.cell = L.inner / q.size;
        double c = L.cell, ox = L.margin, oy = L.margin;
        double hx0 = 0, hy0 = 0, hx1 = -1, hy1 = -1;       // logo hole (with margin)
        if (st.hasLogo) {
            double box = L.inner * LOGO_SIZE, w = box, h = box;
            if (logoAspect > 1) h = box / logoAspect; else w = box * logoAspect;
            L.logoW = w;
            L.logoX = ox + (L.inner - w) / 2; L.logoY = oy + (L.inner - h) / 2;
            hx0 = L.logoX - LOGO_MARGIN; hy0 = L.logoY - LOGO_MARGIN; hx1 = L.logoX + w + LOGO_MARGIN; hy1 = L.logoY + h + LOGO_MARGIN;
        }
        for (int y = 0; y < q.size; y++) for (int x = 0; x < q.size; x++) {
            if (!q.get(x, y) || q.inFinder(x, y)) continue;
            double px0 = ox + x * c, py0 = oy + y * c;
            if (st.hasLogo && px0 + c > hx0 && px0 < hx1 && py0 + c > hy0 && py0 < hy1) continue;
            boolean t = q.get(x, y - 1), b = q.get(x, y + 1), l = q.get(x - 1, y), r = q.get(x + 1, y);
            double tl = 0, tr = 0, br = 0, bl = 0;
            switch (st.dotStyle) {
                case "dots":
                    L.dots.add(new double[]{1, px0 + c / 2, py0 + c / 2, c / 2});
                    continue;
                case "rounded": case "extra-rounded": {
                    double rad = st.dotStyle.equals("rounded") ? c * 0.3 : c * 0.5;
                    if (!t && !l) tl = rad; if (!t && !r) tr = rad; if (!b && !r) br = rad; if (!b && !l) bl = rad;
                    break;
                }
                case "classy": {
                    double rad = c * 0.5;
                    if (!t && !l) tl = rad; if (!b && !r) br = rad;
                    break;
                }
                case "classy-rounded": {
                    if (!t && !l) tl = c * 0.5; if (!b && !r) br = c * 0.5;
                    if (!t && !r) tr = c * 0.25; if (!b && !l) bl = c * 0.25;
                    break;
                }
                default: break;
            }
            L.dots.add(new double[]{0, px0, py0, c, c, tl, tr, br, bl});
        }
        int[][] fp = {{0, 0}, {q.size - 7, 0}, {0, q.size - 7}};
        for (int[] f : fp) {
            double x = ox + f[0] * c, y = oy + f[1] * c;
            switch (st.finderStyle) {
                case "dot":
                    L.rings.add(new double[]{1, x + 3.5 * c, y + 3.5 * c, 3.5 * c});
                    L.rings.add(new double[]{1, x + 3.5 * c, y + 3.5 * c, 2.5 * c});
                    break;
                case "extra-rounded":
                    L.rings.add(new double[]{0, x, y, 7 * c, 7 * c, 2.2 * c, 2.2 * c, 2.2 * c, 2.2 * c});
                    L.rings.add(new double[]{0, x + c, y + c, 5 * c, 5 * c, 1.2 * c, 1.2 * c, 1.2 * c, 1.2 * c});
                    break;
                default:
                    L.rings.add(new double[]{0, x, y, 7 * c, 7 * c, 0, 0, 0, 0});
                    L.rings.add(new double[]{0, x + c, y + c, 5 * c, 5 * c, 0, 0, 0, 0});
            }
            if (st.finderDotStyle.equals("dot")) L.centers.add(new double[]{1, x + 3.5 * c, y + 3.5 * c, 1.5 * c});
            else L.centers.add(new double[]{0, x + 2 * c, y + 2 * c, 3 * c, 3 * c, 0, 0, 0, 0});
        }
        return L;
    }

    static String hex(int argb) { return String.format(Locale.US, "#%06x", argb & 0xFFFFFF); }
    private static String f(double v) { return String.format(Locale.US, "%.2f", v); }

    static String pathData(List<double[]> shapes) {
        StringBuilder sb = new StringBuilder();
        for (double[] s : shapes) {
            if (s[0] == 1) {
                double cx = s[1], cy = s[2], r = s[3];
                sb.append("M").append(f(cx - r)).append(' ').append(f(cy))
                  .append("a").append(f(r)).append(' ').append(f(r)).append(" 0 1 0 ").append(f(2 * r)).append(" 0")
                  .append("a").append(f(r)).append(' ').append(f(r)).append(" 0 1 0 ").append(f(-2 * r)).append(" 0Z");
            } else {
                double x = s[1], y = s[2], w = s[3], h = s[4], tl = s[5], tr = s[6], br = s[7], bl = s[8];
                sb.append("M").append(f(x + tl)).append(' ').append(f(y));
                sb.append("H").append(f(x + w - tr));
                if (tr > 0) sb.append("A").append(f(tr)).append(' ').append(f(tr)).append(" 0 0 1 ").append(f(x + w)).append(' ').append(f(y + tr));
                sb.append("V").append(f(y + h - br));
                if (br > 0) sb.append("A").append(f(br)).append(' ').append(f(br)).append(" 0 0 1 ").append(f(x + w - br)).append(' ').append(f(y + h));
                sb.append("H").append(f(x + bl));
                if (bl > 0) sb.append("A").append(f(bl)).append(' ').append(f(bl)).append(" 0 0 1 ").append(f(x)).append(' ').append(f(y + h - bl));
                sb.append("V").append(f(y + tl));
                if (tl > 0) sb.append("A").append(f(tl)).append(' ').append(f(tl)).append(" 0 0 1 ").append(f(x + tl)).append(' ').append(f(y));
                sb.append('Z');
            }
        }
        return sb.toString();
    }

    static final int BAND = 54;

    static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }

    /** SVG of the styled code at `px` square (plus the caption band when there is a caption). */
    static String svg(Qr q, Style st, int px, double logoAspect) {
        Layout L = layout(q, st, px, logoAspect);
        String cap = st.captionOn ? st.caption.trim() : "";
        int h = px + (cap.isEmpty() ? 0 : BAND);
        StringBuilder sb = new StringBuilder();
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"").append(px).append("\" height=\"").append(h)
          .append("\" viewBox=\"0 0 ").append(px).append(' ').append(h).append("\">");
        sb.append("<rect width=\"").append(px).append("\" height=\"").append(h).append("\" fill=\"").append(hex(st.bg)).append("\"/>");
        String fill = hex(st.dot);
        if (st.gradient) {
            sb.append("<defs><linearGradient id=\"g\" gradientUnits=\"userSpaceOnUse\" x1=\"").append(f(L.margin)).append("\" y1=\"0\" x2=\"").append(f(L.margin + L.inner))
              .append("\" y2=\"0\"><stop offset=\"0\" stop-color=\"").append(hex(st.dot)).append("\"/><stop offset=\"1\" stop-color=\"").append(hex(st.gradEnd)).append("\"/></linearGradient></defs>");
            fill = "url(#g)";
        }
        sb.append("<path fill=\"").append(fill).append("\" d=\"").append(pathData(L.dots)).append("\"/>");
        sb.append("<path fill-rule=\"evenodd\" fill=\"").append(hex(st.finder)).append("\" d=\"").append(pathData(L.rings)).append("\"/>");
        sb.append("<path fill=\"").append(hex(st.finderDot)).append("\" d=\"").append(pathData(L.centers)).append("\"/>");
        if (st.hasLogo && !st.logoDataUrl.isEmpty() && L.logoW > 0) {
            double lh = L.logoW / (logoAspect <= 0 ? 1 : logoAspect);
            sb.append("<image x=\"").append(f(L.logoX)).append("\" y=\"").append(f(L.logoY)).append("\" width=\"").append(f(L.logoW)).append("\" height=\"").append(f(lh))
              .append("\" href=\"").append(st.logoDataUrl).append("\" xlink:href=\"").append(st.logoDataUrl).append("\"/>");
        }
        if (!cap.isEmpty()) {
            int fs = Math.max(16, Math.round(px / 34f));
            sb.append("<text x=\"").append(px / 2).append("\" y=\"").append(px + 34).append("\" text-anchor=\"middle\" font-family=\"Arial, sans-serif\" font-size=\"").append(fs)
              .append("\" font-weight=\"700\" letter-spacing=\"").append(Math.max(1, Math.round(px / 320f))).append("\" fill=\"").append(hex(st.dot)).append("\">").append(esc(cap)).append("</text>");
        }
        return sb.append("</svg>").toString();
    }
}
