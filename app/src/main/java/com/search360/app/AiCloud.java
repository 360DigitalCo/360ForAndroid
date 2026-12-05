package com.search360.app;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cloud side of 360 AI, matching the website: saved chats in ai_conversations, sealed with the same per-account key
 * (rpc get_chat_key, AES-GCM, "enc1:" + base64(iv + ciphertext)); the model list from the openrouter-models function;
 * and today's token usage.
 */
final class AiCloud {
    private static final String PREFIX = "enc1:";
    private static SecretKeySpec key;
    private static String keyFor;

    static final class Conv { String id, title, updated; }
    static final class Model { String id, name; long ctx; double promptPrice; }

    private static synchronized SecretKeySpec key() throws Exception {
        if (key != null && Auth.userId != null && Auth.userId.equals(keyFor)) return key;
        String r = Api.rpc("get_chat_key", null).trim();
        if (r.startsWith("\"")) r = new JSONArray("[" + r + "]").getString(0);
        if (r.isEmpty() || r.equals("null")) throw new Exception("chat key unavailable");
        key = new SecretKeySpec(Base64.decode(r, Base64.DEFAULT), "AES");
        keyFor = Auth.userId;
        return key;
    }
    static String seal(String text) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return PREFIX + Base64.encodeToString(out, Base64.NO_WRAP);
    }
    static String open(String v) throws Exception {
        if (v == null || !v.startsWith(PREFIX)) return v;
        byte[] raw = Base64.decode(v.substring(PREFIX.length()), Base64.DEFAULT);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, raw, 0, 12));
        return new String(c.doFinal(raw, 12, raw.length - 12), StandardCharsets.UTF_8);
    }

    static List<Conv> list() throws Exception {
        JSONArray rows = Api.rest("GET", "ai_conversations?select=id,title,updated_at&user_id=eq." + Http.enc(Auth.userId) + "&order=updated_at.desc&limit=60", null, true);
        List<Conv> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject o = rows.getJSONObject(i);
            Conv c = new Conv();
            c.id = J.s(o, "id"); c.updated = J.s(o, "updated_at");
            try { c.title = open(J.s(o, "title", "Chat")); } catch (Exception e) { c.title = "Encrypted chat"; }
            out.add(c);
        }
        return out;
    }

    /** Messages as {role, content} pairs plus the decrypted title in [0]. */
    static List<String[]> load(String id, String[] titleOut) throws Exception {
        JSONArray rows = Api.rest("GET", "ai_conversations?select=*&id=eq." + Http.enc(id) + "&limit=1", null, true);
        if (rows.length() == 0) throw new Exception("That chat no longer exists.");
        JSONObject o = rows.getJSONObject(0);
        try { titleOut[0] = open(J.s(o, "title", "Chat")); } catch (Exception e) { titleOut[0] = "Chat"; }
        Object m = o.opt("messages");
        JSONArray arr;
        if (m instanceof JSONArray) arr = (JSONArray) m;
        else if (m instanceof String) arr = new JSONArray(open((String) m));
        else arr = new JSONArray();
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject x = arr.optJSONObject(i);
            if (x == null) continue;
            String role = J.s(x, "role"), content = J.s(x, "content");
            if (role.equals("user") || role.equals("assistant")) out.add(new String[]{role, content});
        }
        return out;
    }

    /** Insert (id == null) or update; returns the conversation id. */
    static String save(String id, String title, List<String[]> hist) throws Exception {
        JSONArray arr = new JSONArray();
        for (String[] h : hist) arr.put(new JSONObject().put("role", h[0]).put("content", h[1]));
        JSONObject p = new JSONObject().put("title", seal(title)).put("messages", seal(arr.toString()))
            .put("updated_at", NoteTime.iso());
        if (id != null) { Api.rest("PATCH", "ai_conversations?id=eq." + Http.enc(id), p, false); return id; }
        p.put("user_id", Auth.userId);
        JSONArray r = Api.rest("POST", "ai_conversations", p, true);
        return r.length() > 0 ? J.s(r.getJSONObject(0), "id") : null;
    }
    static void rename(String id, String title) throws Exception {
        Api.rest("PATCH", "ai_conversations?id=eq." + Http.enc(id), new JSONObject().put("title", seal(title)), false);
    }
    static void delete(String id) throws Exception { Api.rest("DELETE", "ai_conversations?id=eq." + Http.enc(id), null, false); }
    static void duplicate(String id) throws Exception {
        String[] t = {""};
        List<String[]> msgs = load(id, t);
        save(null, t[0] + " (copy)", msgs);
    }

    static List<Model> models() throws Exception {
        java.util.Map<String, String> h = Api.headers(true);
        Auth.refreshIfNeeded();
        Http.Resp r = Http.request("POST", Api.SB + "/functions/v1/openrouter-models", h, "{}");
        if (r.code >= 400) throw new Exception("Couldn't load models (" + r.code + ").");
        JSONObject j = new JSONObject(r.body);
        JSONArray a = j.optJSONArray("models");
        List<Model> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Model m = new Model();
            m.id = J.s(o, "id"); m.name = J.s(o, "name", m.id); m.ctx = o.optLong("context_length", 0);
            JSONObject pr = o.optJSONObject("pricing");
            try { m.promptPrice = pr == null ? 0 : Double.parseDouble(pr.optString("prompt", "0")); } catch (Exception e) { m.promptPrice = 0; }
            if (!m.id.isEmpty()) out.add(m);
        }
        return out;
    }
    static String category(String id) {
        if (id.startsWith("openai/")) return "OpenAI";
        if (id.startsWith("anthropic/")) return "Anthropic";
        if (id.startsWith("azure/") || id.contains("azure")) return "Azure";
        if (id.startsWith("deepseek/")) return "DeepSeek";
        if (id.startsWith("google/")) return "Google AI Studio";
        if (id.startsWith("groq/") || id.contains("groq")) return "Groq";
        if (id.startsWith("meta-llama/") || id.startsWith("meta/")) return "Meta";
        if (id.startsWith("nvidia/")) return "NVIDIA";
        return "Other";
    }
    static final String[] CATEGORIES = {"All", "OpenAI", "Anthropic", "Azure", "DeepSeek", "Google AI Studio", "Groq", "Meta", "NVIDIA", "Other"};

    /** "used/limit" text for today's usage, or null. */
    static String usage() {
        try {
            JSONArray r = Api.rest("GET", "ai_usage_today?select=total_tokens,daily_token_limit&user_id=eq." + Http.enc(Auth.userId) + "&limit=1", null, true);
            if (r.length() == 0) return null;
            JSONObject o = r.getJSONObject(0);
            long used = o.optLong("total_tokens", 0);
            if (o.isNull("daily_token_limit") || o.optLong("daily_token_limit", -1) < 0) return String.format(java.util.Locale.US, "%,d tokens today", used);
            return String.format(java.util.Locale.US, "%,d / %,d tokens today", used, o.optLong("daily_token_limit"));
        } catch (Exception e) { return null; }
    }
}
