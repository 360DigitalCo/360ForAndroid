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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/** AURA's on-device helpers: perceptual-hash cache, barcode/QR reading and OCR. All blocking; call off the main thread. */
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

    /* ── OCR ── */

    private static final String DATA_URL = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/eng.traineddata";

    /** Downloads the English model once (about 4 MB, from GitHub) and keeps it in app storage. */
    private static File model(Context c) throws Exception {
        File dir = new File(c.getFilesDir(), "tess/tessdata");
        File f = new File(dir, "eng.traineddata");
        if (f.length() > 1_000_000) return f;
        dir.mkdirs();
        File tmp = new File(dir, "eng.traineddata.part");
        java.net.HttpURLConnection con = Http.open("GET", DATA_URL, new java.util.HashMap<>(), null, 60000);
        try {
            if (con.getResponseCode() != 200) throw new Exception("OCR model unavailable");
            InputStream in = con.getInputStream();
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
        } finally { con.disconnect(); }
        if (tmp.length() < 1_000_000 || !tmp.renameTo(f)) throw new Exception("OCR model incomplete");
        return f;
    }

    /** Text found in the picture, keeping only lines that look like words (drops noise from textures and codes). */
    static String ocr(Context c, Bitmap bm) {
        com.googlecode.tesseract.android.TessBaseAPI api = null;
        try {
            File data = model(c);
            api = new com.googlecode.tesseract.android.TessBaseAPI();
            if (!api.init(data.getParentFile().getParent(), "eng")) return "";
            api.setImage(bm);
            String raw = api.getUTF8Text();
            if (raw == null) return "";
            StringBuilder out = new StringBuilder();
            for (String line : raw.split("\\n")) {
                String t = line.trim();
                if (t.length() < 3) continue;
                int ok = 0;
                for (int i = 0; i < t.length(); i++) if (Character.isLetterOrDigit(t.charAt(i)) || t.charAt(i) == ' ') ok++;
                if (ok * 100 >= t.length() * 70) out.append(out.length() > 0 ? "\n" : "").append(t);
            }
            return out.toString();
        } catch (Throwable e) { return ""; }
        finally { if (api != null) try { api.recycle(); } catch (Throwable ignored) { /* ignore */ } }
    }
}
