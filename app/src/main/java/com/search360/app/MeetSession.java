package com.search360.app;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.UUID;

/**
 * The 360 Meet protocol, matching assets/js/meet.js event for event, so app and web participants share a room:
 * channel "meet:CODE" with presence key = peer id; events join-request / join-response / signal / meta / chat /
 * force-mute / force-camera-off / meeting-ended / kick. The host admits a joiner automatically (or on a passcode match).
 * Media is behind {@link Media}, so this class has no WebRTC in it and runs (and is tested) on a plain JVM.
 */
final class MeetSession {
    interface SignalOut { void send(String type, JSONObject data); }
    interface Link {
        void onSignal(String type, JSONObject data);
        void close();
    }
    interface Media { Link open(String peerId, boolean polite, SignalOut out); }

    static final class Peer {
        String id, name = "Guest", avatarUrl;
        boolean isHost, video = true, audio = true, screenSharing;
        Link link;
    }

    interface Listener {
        void onConnectError(String message);
        void onJoinResult(boolean approved, String reason, String mode, boolean micLocked, boolean camLocked);
        void onEntered();
        void onRoster();
        void onChat(String fromId, String name, String text, long ts, boolean mine);
        void onLocks(boolean micLocked, boolean camLocked, String notice);
        void onEnded(String notice);
        void onReconnecting(boolean on);
    }

    static final String CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    static final long ADMIT_TIMEOUT_MS = 9000;

    final String myId = UUID.randomUUID().toString();
    final String name, avatarUrl;
    private final Media media;
    private final Listener ls;
    private final String wsUrl, apikey;
    private volatile String token;

    private Realtime rt;
    private final Map<String, Peer> peers = new LinkedHashMap<>();
    private Map<String, JSONObject> lastPresence = new LinkedHashMap<>();
    private Timer timer;
    private TimerTask admitTask;

    String roomCode = "", passcode = "", mode = "video";
    boolean isHost, inCall, micOn = true, camOn = true, micLocked, camLocked, hostMicLocked, hostCamLocked;
    private boolean joinSettled = true;
    private String joinPass = "";

    MeetSession(String wsUrl, String apikey, String token, String name, String avatarUrl, Media media, Listener ls) {
        this.wsUrl = wsUrl; this.apikey = apikey; this.token = token;
        this.name = name; this.avatarUrl = avatarUrl; this.media = media; this.ls = ls;
    }

    static String genCode() {
        java.security.SecureRandom r = new java.security.SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) { if (i == 3) b.append('-'); b.append(CODE_CHARS.charAt(r.nextInt(CODE_CHARS.length()))); }
        return b.toString();
    }

    private void open() {
        timer = new Timer("meet-timer", true);
        String url = wsUrl + (wsUrl.contains("?") ? "&" : "?") + "apikey=" + apikey + "&vsn=1.0.0";
        rt = new Realtime(url, "meet:" + roomCode, myId, token, new Realtime.Handler() {
            @Override public void onStatus(String s) { status(s); }
            @Override public void onBroadcast(String event, JSONObject p) { broadcastIn(event, p); }
            @Override public void onPresenceJoin(String key, JSONObject meta) { }
            @Override public void onPresenceLeave(String key) { }
            @Override public void onPresenceSync(Map<String, JSONObject> state) { synchronized (MeetSession.this) { lastPresence = state; } evaluatePresence(); }
        });
        rt.connect();
    }

    void setToken(String t) { token = t; Realtime r = rt; if (r != null) r.setToken(t); }

    /* ── host ── */
    void host(String code, String pass, String callMode, boolean mic, boolean cam) {
        roomCode = code; passcode = pass == null ? "" : pass; mode = callMode; isHost = true; micOn = mic; camOn = cam;
        open();
    }

    /* ── joiner, step 1: ask the host ── */
    void requestJoin(String code, String pass) {
        roomCode = code.trim().toUpperCase(java.util.Locale.US); isHost = false; joinPass = pass == null ? "" : pass; joinSettled = false;
        open();
    }

    /** Joiner, step 2: after the prepare screen. */
    synchronized void enter(boolean mic, boolean cam) {
        micOn = mic; camOn = cam; inCall = true;
        trackPresence();
        evaluatePresence();
    }

    private void status(String s) {
        switch (s) {
            case "SUBSCRIBED":
                ls.onReconnecting(false);
                if (isHost) {
                    boolean first;
                    synchronized (this) { first = !inCall; inCall = true; trackPresence(); }
                    if (first) ls.onEntered();
                } else if (!joinSettled) {
                    rt.broadcast("join-request", obj("from", myId, "name", name, "passcode", joinPass));
                    admitTask = new TimerTask() { @Override public void run() {
                        synchronized (MeetSession.this) { if (joinSettled) return; joinSettled = true; }
                        close();
                        ls.onConnectError("No response from the host. The meeting may not have started, or the code is wrong.");
                    } };
                    timer.schedule(admitTask, ADMIT_TIMEOUT_MS);
                }
                break;
            case "RECONNECTING": ls.onReconnecting(true); break;
            case "CHANNEL_ERROR": case "TIMED_OUT":
                if (inCall) { ls.onReconnecting(false); end("Lost the connection to the meeting."); }
                else { synchronized (this) { joinSettled = true; } close(); ls.onConnectError("Could not reach the meeting service. Check your connection and try again."); }
                break;
            default: break;
        }
    }

    private void broadcastIn(String event, JSONObject p) {
        switch (event) {
            case "join-request": {
                if (!isHost) return;
                boolean approved = passcode.isEmpty() || passcode.equals(p.optString("passcode"));
                String sharer = currentSharer();
                JSONObject r = obj("to", p.optString("from"), "approved", approved, "mode", mode, "micLocked", hostMicLocked, "camLocked", hostCamLocked);
                try {
                    r.put("reason", approved ? JSONObject.NULL : "passcode");
                    r.put("screenSharer", sharer == null ? JSONObject.NULL : sharer);
                    r.put("screenSharerName", sharer == null ? JSONObject.NULL : (sharer.equals(myId) ? name : peerName(sharer)));
                } catch (Exception ignored) { }
                rt.broadcast("join-response", r);
                break;
            }
            case "join-response": {
                if (!myId.equals(p.optString("to"))) return;
                synchronized (this) { if (joinSettled) return; joinSettled = true; }
                if (admitTask != null) admitTask.cancel();
                boolean ok = p.optBoolean("approved");
                if (ok) {
                    mode = "video".equals(p.optString("mode")) ? "video" : "voice";
                    micLocked = p.optBoolean("micLocked"); camLocked = p.optBoolean("camLocked");
                    ls.onJoinResult(true, null, mode, micLocked, camLocked);
                } else {
                    close();
                    ls.onJoinResult(false, p.isNull("reason") ? "" : p.optString("reason"), mode, false, false);
                }
                break;
            }
            case "signal": {
                if (!myId.equals(p.optString("to"))) return;
                Peer pe;
                synchronized (this) {
                    if (!inCall) return;
                    String from = p.optString("from");
                    pe = peers.get(from);
                    if (pe == null) { pe = addPeer(from, lastPresence.get(from)); }
                }
                if (pe != null && pe.link != null) pe.link.onSignal(p.optString("type"), p.optJSONObject("data") == null ? new JSONObject() : p.optJSONObject("data"));
                break;
            }
            case "meta": {
                synchronized (this) {
                    Peer pe = peers.get(p.optString("from"));
                    JSONObject d = p.optJSONObject("data");
                    if (pe != null && d != null) {
                        if (d.has("video")) pe.video = d.optBoolean("video");
                        if (d.has("audio")) pe.audio = d.optBoolean("audio");
                        if (d.has("screenSharing")) pe.screenSharing = d.optBoolean("screenSharing");
                    }
                }
                ls.onRoster();
                break;
            }
            case "chat":
                ls.onChat(p.optString("from"), p.optString("name", "Guest"), p.optString("text"), p.optLong("ts", System.currentTimeMillis()), false);
                break;
            case "force-mute":
                if (isHost) return;
                micLocked = p.optBoolean("lock");
                ls.onLocks(micLocked, camLocked, micLocked ? "The host muted everyone and locked the microphone." : "The host unlocked the microphone. You can unmute yourself.");
                break;
            case "force-camera-off":
                if (isHost) return;
                camLocked = p.optBoolean("lock");
                ls.onLocks(micLocked, camLocked, camLocked ? "The host turned off everyone's camera and locked it." : "The host unlocked cameras. You can turn yours back on.");
                break;
            case "meeting-ended":
                if (isHost) return;
                end("The host ended the meeting.");
                break;
            case "kick":
                if (!myId.equals(p.optString("to"))) return;
                end("You were removed from the meeting by the host.");
                break;
            default: break;
        }
    }

    private static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) { }
        return o;
    }

    private synchronized String peerName(String id) { Peer p = peers.get(id); return p == null ? null : p.name; }

    synchronized String currentSharer() {
        for (Peer p : peers.values()) if (p.screenSharing) return p.id;
        return null;
    }

    private void trackPresence() {
        if (rt == null) return;
        rt.track(obj("name", name, "avatarUrl", avatarUrl == null ? JSONObject.NULL : avatarUrl, "isHost", isHost,
            "video", "video".equals(mode) && camOn, "audio", micOn, "screenSharing", false));
    }

    private synchronized Peer addPeer(String key, JSONObject meta) {
        if (key == null || key.equals(myId) || peers.containsKey(key)) return peers.get(key);
        final Peer p = new Peer();
        p.id = key;
        if (meta != null) {
            p.name = meta.optString("name", "Guest");
            p.avatarUrl = meta.isNull("avatarUrl") ? null : meta.optString("avatarUrl", null);
            p.isHost = meta.optBoolean("isHost");
        }
        peers.put(key, p);
        final boolean polite = myId.compareTo(key) < 0;
        p.link = media.open(key, polite, (type, data) -> { if (rt != null) rt.broadcast("signal", obj("from", myId, "to", key, "type", type, "data", data)); });
        return p;
    }

    private void evaluatePresence() {
        boolean changed = false;
        List<Link> gone = new ArrayList<>();
        synchronized (this) {
            if (!inCall) return;
            for (Map.Entry<String, JSONObject> e : lastPresence.entrySet()) {
                if (e.getKey().equals(myId)) continue;
                Peer p = peers.get(e.getKey());
                if (p == null) { addPeer(e.getKey(), e.getValue()); changed = true; }
                else {
                    JSONObject m = e.getValue();
                    if (m.has("name")) p.name = m.optString("name", p.name);
                    if (m.optBoolean("isHost")) p.isHost = true;
                }
            }
            for (String k : new ArrayList<>(peers.keySet())) if (!lastPresence.containsKey(k)) { Peer p = peers.remove(k); if (p.link != null) gone.add(p.link); changed = true; }
        }
        for (Link l : gone) l.close();
        ls.onRoster();
    }

    /* ── local state ── */
    synchronized void setMic(boolean on) {
        if (on && micLocked) return;
        micOn = on; broadcastMeta();
    }
    synchronized void setCam(boolean on) {
        if (!"video".equals(mode) || (on && camLocked)) return;
        camOn = on; broadcastMeta();
    }
    private void broadcastMeta() {
        if (rt == null || !inCall) return;
        trackPresence();
        rt.broadcast("meta", obj("from", myId, "data", obj("video", "video".equals(mode) && camOn, "audio", micOn, "screenSharing", false)));
    }

    void sendChat(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty() || rt == null) return;
        long ts = System.currentTimeMillis();
        rt.broadcast("chat", obj("from", myId, "name", name, "avatarUrl", avatarUrl == null ? JSONObject.NULL : avatarUrl, "text", text, "ts", ts));
        ls.onChat(myId, name, text, ts, true);
    }

    /* ── host controls ── */
    boolean hostMuteAll() {
        if (!isHost || rt == null) return false;
        hostMicLocked = !hostMicLocked;
        rt.broadcast("force-mute", obj("lock", hostMicLocked));
        return hostMicLocked;
    }
    boolean hostCamsOff() {
        if (!isHost || rt == null) return false;
        hostCamLocked = !hostCamLocked;
        rt.broadcast("force-camera-off", obj("lock", hostCamLocked));
        return hostCamLocked;
    }
    void kick(String peerId) { if (isHost && rt != null) rt.broadcast("kick", obj("to", peerId)); }

    synchronized List<Peer> peers() { return new ArrayList<>(peers.values()); }

    /* ── ending ── */
    private void end(String notice) {
        close();
        ls.onEnded(notice);
    }

    /** Leave. The host's leave ends the meeting for everyone, like the website. */
    void leave() {
        Realtime r = rt;
        if (isHost && inCall && r != null) {
            r.broadcast("meeting-ended", new JSONObject());
            try { Thread.sleep(250); } catch (InterruptedException ignored) { }
        }
        close();
    }

    synchronized void close() {
        inCall = false;
        if (admitTask != null) admitTask.cancel();
        for (Peer p : peers.values()) if (p.link != null) p.link.close();
        peers.clear();
        Realtime r = rt;
        rt = null;
        if (r != null) { r.untrack(); r.close(); }
        if (timer != null) { timer.cancel(); timer = null; }
    }
}
