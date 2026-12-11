package com.search360.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.EnumMap;
import java.util.Map;

/** AURA's on-device helpers: perceptual-hash cache, barcode/QR reading. All blocking; call off the main thread. */
final class LensExtras {
    private LensExtras() {}

    /* ── cache ── */

    /** 64-bit difference hash of a 9x8 greyscale copy. */
    static long dhash(Bitmap bm) {
        Bitmap s = Bitmap.createScaledBitmap(bm, 9, 8, true);
        long h = 0;
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
            h <<= 1;
            if (grey(s.getPixel(x, y)) > grey(s.getPixel(x + 1, y))) h |= 1;
        }
        if (s != bm) s.recycle();
        return h;
    }

    private static int grey(int p) { return ((p >> 16 & 255) * 30 + (p >> 8 & 255) * 59 + (p & 255) * 11) / 100; }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("aura_cache", Context.MODE_PRIVATE); }

    /** A saved result for a near-identical picture (hamming distance 4 or less), or null. */
    static JSONObject cacheGet(Context c, long h) {
        try {
            JSONArray a = new JSONArray(sp(c).getString("items", "[]"));
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject o = a.getJSONObject(i);
                if (Long.bitCount(Long.parseUnsignedLong(o.getString("h"), 16) ^ h) <= 4) return new JSONObject(o.getJSONObject("d").toString());
            }
        } catch (Exception e) { /* treat as a miss */ }
        return null;
    }

    static void cachePut(Context c, long h, JSONObject j) {
        try {
            JSONArray a = new JSONArray(sp(c).getString("items", "[]"));
            JSONArray n = new JSONArray();
            for (int i = Math.max(0, a.length() - 59); i < a.length(); i++) n.put(a.get(i));
            n.put(new JSONObject().put("h", Long.toHexString(h)).put("d", new JSONObject(j.toString())));
            sp(c).edit().putString("items", n.toString()).apply();
        } catch (Exception e) { /* cache is best effort */ }
    }

    /* ── barcodes and QR codes ── */

    /** {format, value} or null. */
    static String[] code(Bitmap bm) {
        try {
            int w = bm.getWidth(), h = bm.getHeight();
            int[] px = new int[w * h];
            bm.getPixels(px, 0, w, 0, 0, w, h);
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            Result r = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px))), hints);
            BarcodeFormat f = r.getBarcodeFormat();
            return new String[]{f == BarcodeFormat.QR_CODE ? "QR code" : "Barcode", r.getText()};
        } catch (Throwable e) { return null; }
    }
}
