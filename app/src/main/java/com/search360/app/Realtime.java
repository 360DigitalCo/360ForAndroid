package com.search360.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;

/**
 * Supabase Realtime (Phoenix channels, vsn 1.0.0) for one channel: broadcast send/receive and presence
 * track/state/diff. This is what supabase-js does under channel("meet:CODE", {broadcast:{self:false}, presence:{key}}).
 * Callbacks arrive on the socket's reader thread (or the timer thread); the owner posts to the UI itself.
 */
final class Realtime {
    interface Handler {
        void onStatus(String status);                          // SUBSCRIBED, CHANNEL_ERROR, TIMED_OUT, CLOSED
        void onBroadcast(String event, JSONObject payload);
        void onPresenceJoin(String key, JSONObject meta);
        void onPresenceLeave(String key);
        void onPresenceSync(Map<String, JSONObject> state);
    }

    private final String wsUrl, topic, presenceKey;
    private String token;
    private final Handler h;
    private Ws ws;
    private final Object lock = new Object();
    private int refN = 0;
    private String joinRef;
    private volatile boolean closed, joined;
    private Timer timer;
    private TimerTask joinTimeout;
    private JSONObject lastMeta;
    private int attempts;
    /** presence: key -> metas (each has phx_ref) */
    private final Map<String, List<JSONObject>> presence = new LinkedHashMap<>();

    Realtime(String wsUrl, String name, String presenceKey, String accessToken, Handler h) {
        this.wsUrl = wsUrl; this.topic = "realtime:" + name; this.presenceKey = presenceKey; this.token = accessToken; this.h = h;
    }

    void connect() {
        synchronized (lock) {
            if (closed) return;
            if (timer == null) timer = new Timer("rt-timer", true);
            joined = false;
            presence.clear();
            ws = new Ws(wsUrl, new Ws.Listener() {
                @Override public void onOpen() { sendJoin(); startHeartbeat(); }
                @Override public void onText(String s) { handle(s); }
                @Override public void onClose(String reason) { dropped(reason); }
            });
            ws.connect();
        }
    }

    private String nextRef() { synchronized (lock) { return String.valueOf(++refN); } }

    private void sendJoin() {
        try {
            joinRef = nextRef();
            JSONObject cfg = new JSONObject()
                .put("broadcast", new JSONObject().put("ack", false).put("self", false))
                .put("presence", new JSONObject().put("key", presenceKey))
                .put("postgres_changes", new JSONArray())
                .put("private", false);
            JSONObject payload = new JSONObject().put("config", cfg);
            if (token != null) payload.put("access_token", token);
            push(topic, "phx_join", payload, joinRef);
            synchronized (lock) {
                if (joinTimeout != null) joinTimeout.cancel();
                joinTimeout = new TimerTask() { @Override public void run() { if (!joined && !closed) { h.onStatus("TIMED_OUT"); } } };
                timer.schedule(joinTimeout, 10000);
            }
        } catch (Exception e) { h.onStatus("CHANNEL_ERROR"); }
    }

    private void startHeartbeat() {
        synchronized (lock) {
            final Ws mine = ws;
            timer.schedule(new TimerTask() {
                @Override public void run() {
                    if (closed || ws != mine) { cancel(); return; }
                    try { push("phoenix", "heartbeat", new JSONObject(), null); } catch (Exception ignored) { }
                }
            }, 25000, 25000);
        }
    }

    private void push(String t, String event, JSONObject payload, String joinRefOverride) throws Exception {
        JSONObject m = new JSONObject().put("topic", t).put("event", event).put("payload", payload).put("ref", event.equals("phx_join") && joinRefOverride != null ? joinRefOverride : nextRef());
        String jr = joinRefOverride != null ? joinRefOverride : (t.equals(topic) ? joinRef : null);
        if (jr != null) m.put("join_ref", jr);
        Ws w = ws;
        if (w != null) w.send(m.toString());
    }

    private void handle(String raw) {
        try {
            JSONObject m = new JSONObject(raw);
            String event = m.optString("event");
            String t = m.optString("topic");
            JSONObject p = m.optJSONObject("payload");
            if (p == null) p = new JSONObject();
            if (!t.equals(topic)) return;
            switch (event) {
                case "phx_reply": {
                    if (joinRef != null && joinRef.equals(m.optString("ref"))) {
                        if ("ok".equals(p.optString("status"))) {
                            joined = true; attempts = 0;
                            synchronized (lock) { if (joinTimeout != null) joinTimeout.cancel(); }
                            h.onStatus("SUBSCRIBED");
                            JSONObject meta; synchronized (lock) { meta = lastMeta; }
                            if (meta != null) track(meta);       // re-announce after a reconnect
                        } else h.onStatus("CHANNEL_ERROR");
                    }
                    break;
                }
                case "broadcast": {
                    String ev = p.optString("event");
                    JSONObject inner = p.optJSONObject("payload");
                    h.onBroadcast(ev, inner == null ? new JSONObject() : inner);
                    break;
                }
                case "presence_state": {
                    synchronized (lock) {
                        presence.clear();
                        Iterator<String> it = p.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            JSONObject e = p.optJSONObject(k);
                            if (e != null) presence.put(k, metas(e));
                        }
                    }
                    h.onPresenceSync(snapshot());
                    break;
                }
                case "presence_diff": {
                    List<String[]> joins = new ArrayList<>();
                    List<String> leaves = new ArrayList<>();
                    JSONObject j = p.optJSONObject("joins"), lv = p.optJSONObject("leaves");
                    synchronized (lock) {
                        if (j != null) for (Iterator<String> it = j.keys(); it.hasNext(); ) {
                            String k = it.next();
                            List<JSONObject> add = metas(j.optJSONObject(k));
                            List<JSONObject> cur = presence.get(k);
                            if (cur == null) { cur = new ArrayList<>(); presence.put(k, cur); }
                            for (JSONObject a : add) {
                                boolean dup = false;
                                for (JSONObject c : cur) if (c.optString("phx_ref").equals(a.optString("phx_ref"))) dup = true;
                                if (!dup) cur.add(a);
                            }
                            if (!add.isEmpty()) joins.add(new String[]{k, add.get(add.size() - 1).toString()});
                        }
                        if (lv != null) for (Iterator<String> it = lv.keys(); it.hasNext(); ) {
                            String k = it.next();
                            List<JSONObject> gone = metas(lv.optJSONObject(k));
                            List<JSONObject> cur = presence.get(k);
                            if (cur == null) continue;
                            for (JSONObject g : gone) for (int i = cur.size() - 1; i >= 0; i--) if (cur.get(i).optString("phx_ref").equals(g.optString("phx_ref"))) cur.remove(i);
                            if (cur.isEmpty()) { presence.remove(k); leaves.add(k); }
                        }
                    }
                    for (String[] a : joins) h.onPresenceJoin(a[0], new JSONObject(a[1]));
                    for (String k : leaves) h.onPresenceLeave(k);
                    h.onPresenceSync(snapshot());
                    break;
                }
                case "phx_error": case "phx_close": {
                    if (joinRef != null && !closed) { joined = false; h.onStatus("CHANNEL_ERROR"); }
                    break;
                }
                default: break;
            }
        } catch (Exception ignored) { }
    }

    private static List<JSONObject> metas(JSONObject e) {
        List<JSONObject> out = new ArrayList<>();
        if (e == null) return out;
        JSONArray a = e.optJSONArray("metas");
        if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) out.add(o); }
        return out;
    }

    private Map<String, JSONObject> snapshot() {
        Map<String, JSONObject> s = new LinkedHashMap<>();
        synchronized (lock) { for (Map.Entry<String, List<JSONObject>> e : presence.entrySet()) if (!e.getValue().isEmpty()) s.put(e.getKey(), e.getValue().get(0)); }
        return s;
    }

    private void dropped(String reason) {
        if (closed) return;
        joined = false;
        attempts++;
        if (attempts > 6) { h.onStatus("CHANNEL_ERROR"); return; }
        h.onStatus("RECONNECTING");
        synchronized (lock) {
            timer.schedule(new TimerTask() { @Override public void run() { connect(); } }, Math.min(8000, 1000L * attempts));
        }
    }

    boolean isJoined() { return joined; }

    void broadcast(String event, JSONObject payload) {
        try { push(topic, "broadcast", new JSONObject().put("type", "broadcast").put("event", event).put("payload", payload), null); } catch (Exception ignored) { }
    }

    void track(JSONObject meta) {
        synchronized (lock) { lastMeta = meta; }
        try { push(topic, "presence", new JSONObject().put("type", "presence").put("event", "track").put("payload", meta), null); } catch (Exception ignored) { }
    }

    void untrack() {
        synchronized (lock) { lastMeta = null; }
        try { push(topic, "presence", new JSONObject().put("type", "presence").put("event", "untrack"), null); } catch (Exception ignored) { }
    }

    void setToken(String t) {
        token = t;
        try { if (joined) push(topic, "access_token", new JSONObject().put("access_token", t), null); } catch (Exception ignored) { }
    }

    void close() {
        closed = true;
        try { push(topic, "phx_leave", new JSONObject(), null); } catch (Exception ignored) { }
        synchronized (lock) { if (timer != null) timer.cancel(); }
        Ws w = ws;
        if (w != null) w.close();
    }
}
