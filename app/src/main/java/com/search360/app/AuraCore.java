package com.search360.app;

import android.graphics.Bitmap;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Blocking AURA calls with no dependency on MainActivity state, so the assistant popup can use them. */
final class AuraCore {
    private AuraCore() {}

    static JSONObject identify(Bitmap bm, String ask, String mode) throws Exception {
        Bitmap send = bm;
        int lg = Math.max(bm.getWidth(), bm.getHeight());
        if (lg > 1024) { float k = 1024f / lg; send = Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * k), Math.round(bm.getHeight() * k), true); }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        send.compress(Bitmap.CompressFormat.JPEG, 82, bo);
        JSONObject body = new JSONObject().put("image", "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
        if (ask != null && !ask.isEmpty()) body.put("ask", ask);
        if (mode != null && !"identify".equals(mode)) body.put("mode", mode).put("lang", java.util.Locale.getDefault().getDisplayLanguage(java.util.Locale.ENGLISH));
        JSONObject j = post("aura", body.toString(), 120000);
        return j;
    }

    /** A question answered by the AI, with web results only when asked for or needed. web is "auto", "on" or "off". Returns answer, spoken and sources. */
    static JSONObject ask(String question, String web) throws Exception {
        return post("aura-ask", new JSONObject().put("q", question).put("web", web).toString(), 70000);
    }

    private static Map<String, String> headers() {
        Map<String, String> h = new HashMap<>();
        h.put("apikey", Api.ANON);
        h.put("Authorization", "Bearer " + Api.ANON);
        h.put("Content-Type", "application/json");
        return h;
    }

    private static JSONObject post(String fn, String body, int ms) throws Exception {
        java.net.HttpURLConnection con = Http.open("POST", Api.SB + "/functions/v1/" + fn, headers(), body, ms);
        try {
            int code = con.getResponseCode();
            InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream();
            JSONObject j = Api.parse(in == null ? "" : Http.readAll(in));
            String err = Api.errorOf(j);
            if (code >= 400 || err != null) throw new Exception(err != null ? err : "AURA is unavailable right now.");
            return j;
        } finally { con.disconnect(); }
    }

    /** Cartesia audio from the aura-tts function (mp3 bytes), or null. */
    static byte[] tts(String text) {
        java.net.HttpURLConnection con = null;
        try {
            con = Http.open("POST", Api.SB + "/functions/v1/aura-tts", headers(), new JSONObject().put("text", text).toString(), 30000);
            if (con.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            InputStream in = con.getInputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        } catch (Exception e) { return null; }
        finally { if (con != null) con.disconnect(); }
    }

    /** One line to say aloud for any result. */
    static String line(JSONObject j) {
        String a = j.optString("answer", "");
        if (!a.isEmpty()) return a;
        String s = j.optString("spoken", "");
        if (!s.isEmpty()) return s;
        String t = j.optString("translation", "");
        return t.isEmpty() ? j.optString("summary", j.optString("title", "")) : t;
    }
}
