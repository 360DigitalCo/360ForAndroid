package com.search360.app;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minecraft formatting codes, like the website's parseMinecraftCodes(): "&c" or the section sign (U+00A7) followed by
 * a colour (0-9 a-f, Bedrock g h i j p q s t u), a style (k obfuscated, l bold, m strike, n underline, o italic,
 * r reset) or "#RRGGBB". Words that start with http:// or https:// are left alone, so "&" in a query string survives.
 */
final class McText {
    private static final Pattern CODE = Pattern.compile("[§&](#[0-9a-fA-F]{6}|[0-9a-fA-Fg-uG-U])");
    private static final Pattern URL = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);

    static boolean has(CharSequence s) { return s != null && CODE.matcher(s).find(); }

    static int color(char k) {
        switch (k) {
            case '0': return 0x000000; case '1': return 0x0000AA; case '2': return 0x00AA00; case '3': return 0x00AAAA;
            case '4': return 0xAA0000; case '5': return 0xAA00AA; case '6': return 0xFFAA00; case '7': return 0xAAAAAA;
            case '8': return 0x555555; case '9': return 0x5555FF; case 'a': return 0x55FF55; case 'b': return 0x55FFFF;
            case 'c': return 0xFF5555; case 'd': return 0xFF55FF; case 'e': return 0xFFFF55; case 'f': return 0xFFFFFF;
            case 'g': return 0xDDD605; case 'h': return 0xE3D4D1; case 'i': return 0xCECECE; case 'j': return 0x443A3B;
            case 'p': return 0xDEB12D; case 'q': return 0x47A036; case 's': return 0x2CBAA8; case 't': return 0x21497B;
            case 'u': return 0x9A5CC6;
        }
        return -1;
    }

    /** Plain string to a styled one. */
    static CharSequence format(String text, int defaultColor) {
        if (!has(text)) return text;
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        apply(sb);
        return sb;
    }

    /** Removes the codes from the builder and applies the styles in place (existing spans shift with the text). */
    static void apply(SpannableStringBuilder sb) {
        String s = sb.toString();
        // protected ranges: URLs
        java.util.List<int[]> urls = new java.util.ArrayList<>();
        Matcher um = URL.matcher(s);
        while (um.find()) urls.add(new int[]{um.start(), um.end()});
        java.util.List<int[]> hits = new java.util.ArrayList<>();   // start, end, type...
        java.util.List<String> codes = new java.util.ArrayList<>();
        Matcher m = CODE.matcher(s);
        outer:
        while (m.find()) {
            for (int[] u : urls) if (m.start() >= u[0] && m.start() < u[1]) continue outer;
            hits.add(new int[]{m.start(), m.end()});
            codes.add(m.group(1).toLowerCase(java.util.Locale.US));
        }
        if (hits.isEmpty()) return;
        // style runs between codes
        int color = -1; boolean bold = false, it = false, st = false, un = false;
        int[] runStart = new int[hits.size() + 1];
        int[] cols = new int[hits.size() + 1]; boolean[][] flags = new boolean[hits.size() + 1][4];
        // run 0 is before the first code (unstyled); run i+1 follows code i
        cols[0] = -1;
        for (int i = 0; i < hits.size(); i++) {
            String c = codes.get(i);
            if (c.charAt(0) == '#') color = 0xFFFFFF & Integer.parseInt(c.substring(1), 16);
            else {
                char k = c.charAt(0);
                int col = color(k);
                if (col >= 0) color = col;
                else if (k == 'l') bold = true; else if (k == 'o') it = true; else if (k == 'm') st = true; else if (k == 'n') un = true;
                else if (k == 'r') { color = -1; bold = it = st = un = false; }
            }
            cols[i + 1] = color; flags[i + 1] = new boolean[]{bold, it, st, un};
        }
        // apply from the end so earlier offsets stay valid
        for (int i = hits.size() - 1; i >= 0; i--) {
            int a = hits.get(i)[0], b = hits.get(i)[1];
            int runEnd = i + 1 < hits.size() ? hits.get(i + 1)[0] : sb.length();
            int from = b;
            if (runEnd > from) {
                int col = cols[i + 1]; boolean[] f = flags[i + 1];
                if (col >= 0) sb.setSpan(new ForegroundColorSpan(0xFF000000 | col), from, runEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (f[0]) sb.setSpan(new StyleSpan(Typeface.BOLD), from, runEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (f[1]) sb.setSpan(new StyleSpan(Typeface.ITALIC), from, runEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (f[2]) sb.setSpan(new StrikethroughSpan(), from, runEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (f[3]) sb.setSpan(new UnderlineSpan(), from, runEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        for (int i = hits.size() - 1; i >= 0; i--) sb.delete(hits.get(i)[0], hits.get(i)[1]);
    }
}
