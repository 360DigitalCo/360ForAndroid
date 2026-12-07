package com.search360.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.webrtc.RendererCommon;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoTrack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 360 Meet, native: lobby, camera/mic check, and the call itself. Same rooms as the website (see MeetSession for the
 * protocol and MeetRtc for the media). No WebView.
 */
public final class MeetActivity extends Activity implements MeetSession.Listener, MeetRtc.Events {
    static Intent intent(Context c, String code) {
        Intent i = new Intent(c, MeetActivity.class);
        if (code != null && !code.isEmpty()) i.putExtra("code", code);
        return i;
    }

    private static final int REQ_PERMS = 31;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private MeetSession session;
    private MeetRtc rtc;
    private String userName = "User", userAvatar;
    private String mode = "video";
    private boolean previewMic = true, previewCam = true, micOn = true, camOn = true, camAvailable;
    private boolean inCall, hosting, ending;
    private String code = "", pass = "";
    private Runnable afterPerms;
    private AudioManager am;
    private int oldAudioMode;
    private boolean oldSpeaker;
    private long callStart;

    // call UI
    private FrameLayout stage;
    private Tile localTile;
    private final Map<String, Tile> tiles = new HashMap<>();          // key: peerId or peerId + ":screen"
    private final Map<String, VideoTrack[]> remote = new HashMap<>();  // peerId -> {camera, screen}
    private TextView timerText, countText, chatBadge, status;
    private LinearLayout chatList;
    private ScrollView chatScroll;
    private FrameLayout chatPanel;
    private ImageView micIcon, camIcon;
    private int unread;
    private boolean chatOpen;
    private final Runnable tick = new Runnable() { @Override public void run() {
        if (timerText != null && inCall) { long s = (System.currentTimeMillis() - callStart) / 1000; timerText.setText(String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60)); ui.postDelayed(this, 1000); }
    } };
    private final Runnable tokenRefresh = new Runnable() { @Override public void run() {
        if (session == null) return;
        Http.async(() -> { Auth.refreshIfNeeded(); return Auth.access; }, (r, e) -> { if (e == null && session != null && r != null) session.setToken(r); });
        ui.postDelayed(this, 5 * 60 * 1000);
    } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        if (!Auth.signedIn()) { Popup.toast(this, "Sign in to use Meet."); finish(); return; }
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        String c = getIntent().getStringExtra("code");
        lobby(c == null ? "" : c.toUpperCase(java.util.Locale.US), null);
        Http.async(() -> {
            JSONArray rows = Api.rest("GET", "profiles?select=username,avatar_url&id=eq." + Http.enc(Auth.userId) + "&limit=1", null, true);
            return rows.length() > 0 ? rows.getJSONObject(0) : new JSONObject();
        }, (r, e) -> {
            String fallback = Auth.email != null && Auth.email.contains("@") ? Auth.email.substring(0, Auth.email.indexOf('@')) : "User";
            userName = fallback;
            if (e == null && r != null) {
                if (!r.optString("username").isEmpty()) userName = r.optString("username");
                if (!r.isNull("avatar_url") && !r.optString("avatar_url").isEmpty()) userAvatar = r.optString("avatar_url");
            }
        });
    }

    /* ───────────── lobby ───────────── */
    private void lobby(String prefillCode, String error) {
        root.removeAllViews();
        root.setBackgroundColor(Ui.BG);
        ScrollView sv = new ScrollView(this);
        LinearLayout l = Ui.vbox(this);
        l.setPadding(Ui.dp(20), Ui.dp(24), Ui.dp(20), Ui.dp(24));
        LinearLayout top = Ui.hbox(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.iconButton(this, "back", v -> finish()));
        top.addView(Ui.text(this, "360 Meet", 22, Ui.TXT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 12, 0, 0, 0));
        l.addView(top, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 16));
        status = Ui.text(this, error == null ? "" : error, 13.5f, Ui.BAD, false);
        status.setVisibility(error == null ? View.GONE : View.VISIBLE);
        l.addView(status, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 12));

        l.addView(Ui.label(this, "Start a meeting"));
        LinearLayout seg = Ui.hbox(this);
        final TextView video = Ui.chip(this, "Video call", mode.equals("video")), voice = Ui.chip(this, "Voice call", mode.equals("voice"));
        video.setOnClickListener(v -> { mode = "video"; lobby(code(), null); });
        voice.setOnClickListener(v -> { mode = "voice"; lobby(code(), null); });
        seg.addView(video, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        seg.addView(voice);
        l.addView(seg);
        final EditText pw = Ui.input(this, "Passcode (optional)");
        pw.setText(pass);
        l.addView(pw, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        TextView start = Ui.button(this, "Start meeting", 0);
        start.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        start.setOnClickListener(v -> { pass = pw.getText().toString().trim(); hosting = true; needPerms(this::prepareHost); });
        l.addView(start);

        l.addView(Ui.label(this, "Join with a code"));
        final EditText ce = Ui.input(this, "Meeting code (ABC-123)");
        ce.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        ce.setText(prefillCode);
        ce.setTag("code");
        l.addView(ce);
        final EditText jp = Ui.input(this, "Passcode (if the host set one)");
        l.addView(jp, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        TextView join = Ui.button(this, "Join meeting", 1);
        join.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        join.setOnClickListener(v -> {
            String t = ce.getText().toString().trim().toUpperCase(java.util.Locale.US);
            if (t.isEmpty()) { lobby("", "Enter a meeting code."); return; }
            code = t; pass = jp.getText().toString().trim(); hosting = false;
            requestJoin();
        });
        l.addView(join);
        l.addView(Ui.text(this, "Works with 360 Meet on the web: app and browser users can share a meeting.", 12, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 18, 0, 0));
        sv.addView(l);
        root.addView(sv);
    }
    private String code() { View v = root.findViewWithTag("code"); return v instanceof EditText ? ((EditText) v).getText().toString() : ""; }

    private void wait(String msg) {
        root.removeAllViews();
        LinearLayout l = Ui.vbox(this);
        l.setGravity(Gravity.CENTER);
        l.addView(Ui.loading(this), Ui.lp(Ui.dp(48), Ui.dp(48), 0, 0, 0, 16));
        TextView t = Ui.text(this, msg, 15, Ui.TXT, false);
        t.setGravity(Gravity.CENTER);
        l.addView(t);
        TextView cancel = Ui.button(this, "Cancel", 1);
        cancel.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 20, 0, 0));
        cancel.setOnClickListener(v -> { teardown(); lobby(code, null); });
        l.addView(cancel);
        root.addView(l, new FrameLayout.LayoutParams(-1, -1));
    }

    /* ───────────── permissions ───────────── */
    private void needPerms(Runnable next) {
        if (Build.VERSION.SDK_INT < 23) { next.run(); return; }
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (mic && (cam || mode.equals("voice"))) { next.run(); return; }
        afterPerms = next;
        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
    }
    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        super.onRequestPermissionsResult(rc, p, r);
        if (rc != REQ_PERMS) return;
        Runnable n = afterPerms; afterPerms = null;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (!mic) { Popup.toast(this, "Microphone permission is needed for meetings."); if (session != null || !inCall) { teardown(); lobby(code, "Microphone permission was denied. Allow it in Settings > Apps > 360."); } return; }
        if (n != null) n.run();
    }

    /* ───────────── host / join ───────────── */
    private MeetSession newSession() {
        String ws = Api.SB.replace("https://", "wss://") + "/realtime/v1/websocket";
        return new MeetSession(ws, Api.ANON, Auth.access, userName, userAvatar, (peerId, polite, out) -> rtc.open(peerId, polite, out), this);
    }

    private void prepareHost() {
        wait("Starting your camera…");
        startRtc(() -> preview("Start meeting", () -> {
            code = MeetSession.genCode();
            micOn = previewMic; camOn = previewCam;
            wait("Starting the meeting…");
            Http.async(() -> { Auth.refreshIfNeeded(); return Auth.access; }, (r, e) -> {
                session = newSession();
                session.host(code, pass, mode, micOn, camOn);
            });
        }));
    }

    private void requestJoin() {
        wait("Waiting for the host to let you in…");
        Http.async(() -> { Auth.refreshIfNeeded(); return Auth.access; }, (r, e) -> {
            session = newSession();
            session.requestJoin(code, pass);
        });
    }

    private void startRtc(final Runnable then) {
        Http.POOL.execute(() -> {
            try {
                if (rtc == null) rtc = new MeetRtc(getApplicationContext(), this);
                final boolean wantVideo = mode.equals("video") && (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED);
                camAvailable = rtc.startLocal(wantVideo) && rtc.hasCamera();
                ui.post(() -> { if (!isFinishing() && !ending) then.run(); });
            } catch (Throwable t) {
                ui.post(() -> { teardown(); lobby(code, "Couldn't start the camera or microphone: " + t.getMessage()); });
            }
        });
    }

    /* ───────────── camera / mic check ───────────── */
    private void preview(String goLabel, final Runnable go) {
        root.removeAllViews();
        root.setBackgroundColor(0xFF0B0F1A);
        previewMic = !(session != null && session.micLocked) && previewMic;
        previewCam = camAvailable && mode.equals("video") && !(session != null && session.camLocked);
        FrameLayout f = new FrameLayout(this);
        final Tile t = new Tile(this, true);
        t.setName(userName + " (you)");
        t.bind(rtc.localVideo(), previewCam, true);
        f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bar = Ui.hbox(this);
        bar.setGravity(Gravity.CENTER);
        final ImageView[] mi = new ImageView[1], ci = new ImageView[1];
        final FrameLayout mb = roundBtn(previewMic ? "mic" : "mic_off", previewMic ? 0x40FFFFFF : Ui.BAD, mi);
        mb.setOnClickListener(v -> {
            if (session != null && session.micLocked && !previewMic) { Popup.toast(this, "The host has muted the microphone for everyone."); return; }
            previewMic = !previewMic; mi[0].setImageDrawable(Icons.drawable(this, previewMic ? "mic" : "mic_off", Color.WHITE)); mb.setBackground(Ui.shape(previewMic ? 0x40FFFFFF : Ui.BAD, 28, 0));
            if (rtc != null) rtc.setMic(previewMic);
        });
        bar.addView(mb);
        if (mode.equals("video") && camAvailable) {
            final FrameLayout cb = roundBtn(previewCam ? "video" : "video_off", previewCam ? 0x40FFFFFF : Ui.BAD, ci);
            cb.setOnClickListener(v -> {
                if (session != null && session.camLocked && !previewCam) { Popup.toast(this, "The host has turned off cameras for everyone."); return; }
                previewCam = !previewCam; ci[0].setImageDrawable(Icons.drawable(this, previewCam ? "video" : "video_off", Color.WHITE)); cb.setBackground(Ui.shape(previewCam ? 0x40FFFFFF : Ui.BAD, 28, 0));
                t.bind(rtc.localVideo(), previewCam, true);
                if (rtc != null) rtc.setCam(previewCam);
            });
            bar.addView(cb);
            FrameLayout fl = roundBtn("swap", 0x40FFFFFF, null);
            fl.setOnClickListener(v -> rtc.switchCamera());
            bar.addView(fl);
        }
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bp.bottomMargin = Ui.dp(150);
        f.addView(bar, bp);
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(24), 0, Ui.dp(24), Ui.dp(30));
        if (!camAvailable && mode.equals("video")) box.addView(Ui.text(this, "No camera available. You'll join with audio only.", 13, 0xFFFFD9A0, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 8));
        TextView goBtn = Ui.button(this, goLabel, 0);
        goBtn.setOnClickListener(v -> { t.release(); go.run(); });
        box.addView(goBtn, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        TextView cancel = Ui.button(this, "Cancel", 1);
        cancel.setOnClickListener(v -> { t.release(); teardown(); lobby(code, null); });
        box.addView(cancel, Ui.lp(Ui.MATCH, Ui.WRAP));
        f.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
    }

    private FrameLayout roundBtn(String icon, int bg, ImageView[] holder) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Ui.shape(bg, 28, 0));
        b.setClickable(true);
        ImageView i = Icons.view(this, icon, 24, Color.WHITE);
        b.addView(i, new FrameLayout.LayoutParams(Ui.dp(24), Ui.dp(24), Gravity.CENTER));
        if (holder != null) holder[0] = i;
        b.setLayoutParams(Ui.lp(Ui.dp(56), Ui.dp(56), 8, 0, 8, 0));
        return b;
    }

    /* ───────────── MeetSession.Listener (network threads) ───────────── */
    @Override public void onConnectError(final String m) { ui.post(() -> { teardown(); lobby(code, m); }); }

    @Override public void onJoinResult(final boolean ok, final String reason, final String callMode, final boolean ml, final boolean cl) {
        ui.post(() -> {
            if (!ok) { teardown(); lobby(code, "passcode".equals(reason) ? "Incorrect passcode." : "Unable to join this meeting."); return; }
            mode = callMode;
            needPerms(() -> { wait("Starting your camera…"); startRtc(() -> preview("Join meeting", () -> {
                micOn = previewMic; camOn = previewCam;
                wait("Joining…");
                session.enter(micOn, camOn);
                enterCall();
            })); });
        });
    }

    @Override public void onEntered() { ui.post(this::enterCall); }

    @Override public void onRoster() { ui.post(this::refreshStage); }

    @Override public void onChat(String fromId, String name, String text, long ts, boolean mine) {
        ui.post(() -> addChat(name, text, mine));
    }

    @Override public void onLocks(final boolean micLocked, final boolean camLocked, final String notice) {
        ui.post(() -> {
            if (micLocked && micOn) setMic(false);
            if (camLocked && camOn) setCam(false);
            Popup.toast(this, notice);
        });
    }

    @Override public void onEnded(final String notice) {
        ui.post(() -> { Popup.toast(this, notice); teardown(); finish(); });
    }

    @Override public void onReconnecting(final boolean on) {
        ui.post(() -> { if (inCall) Popup.toast(this, on ? "Reconnecting…" : "Back online."); });
    }

    /* ───────────── MeetRtc.Events (WebRTC threads) ───────────── */
    @Override public void onRemote(final String peerId, final VideoTrack cam, final VideoTrack screen) {
        ui.post(() -> {
            if (cam == null && screen == null) remote.remove(peerId); else remote.put(peerId, new VideoTrack[]{cam, screen});
            refreshStage();
        });
    }
    /** ICE progress and setup errors per peer; shown next to the person's name until the connection is up. */
    private final java.util.Map<String, String> conn = new java.util.concurrent.ConcurrentHashMap<>();
    @Override public void onConnection(final String peerId, final String state) {
        final String old = conn.put(peerId, state);
        ui.post(() -> {
            if ("FAILED".equals(state) && !state.equals(old)) Popup.toast(this, "Couldn't connect directly to the other person. Their network may block it.");
            refreshStage();
        });
    }
    private String connNote(String peerId) {
        String s = conn.get(peerId);
        if (s == null) return " \u00B7 connecting";
        if (s.startsWith("ERROR")) return " \u00B7 " + (s.length() > 60 ? s.substring(0, 60) : s).toLowerCase(java.util.Locale.US);
        switch (s) {
            case "CONNECTED": case "COMPLETED": return "";
            case "FAILED": return " \u00B7 connection failed";
            case "DISCONNECTED": return " \u00B7 reconnecting";
            default: return " \u00B7 connecting";
        }
    }

    /* ───────────── the call ───────────── */
    private void enterCall() {
        if (inCall) return;
        inCall = true;
        callStart = System.currentTimeMillis();
        if (am != null) {
            oldAudioMode = am.getMode(); oldSpeaker = am.isSpeakerphoneOn();
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            am.setSpeakerphoneOn(true);
        }
        if (rtc != null) { rtc.setMic(micOn); rtc.setCam(camOn); }
        buildCallUi();
        ui.post(tick);
        ui.postDelayed(tokenRefresh, 5 * 60 * 1000);
    }

    private void buildCallUi() {
        root.removeAllViews();
        root.setBackgroundColor(0xFF0B0F1A);
        stage = new FrameLayout(this);
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        localTile = new Tile(this, true);
        localTile.setName(userName + " (you)");

        // top bar
        LinearLayout top = Ui.hbox(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(6));
        TextView codeP = Ui.text(this, code, 13, Color.WHITE, true);
        codeP.setBackground(Ui.shape(0x80000000, 16, 0));
        codeP.setPadding(Ui.dp(12), Ui.dp(7), Ui.dp(12), Ui.dp(7));
        codeP.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Meeting code", code));
            Popup.toast(this, "Meeting code copied");
        });
        top.addView(codeP);
        timerText = Ui.text(this, "0:00", 13, Color.WHITE, false);
        timerText.setBackground(Ui.shape(0x80000000, 16, 0));
        timerText.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(10), Ui.dp(7));
        top.addView(timerText, Ui.lp(Ui.WRAP, Ui.WRAP, 8, 0, 0, 0));
        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        countText = Ui.text(this, "1", 13, Color.WHITE, true);
        countText.setBackground(Ui.shape(0x80000000, 16, 0));
        countText.setPadding(Ui.dp(12), Ui.dp(7), Ui.dp(12), Ui.dp(7));
        countText.setOnClickListener(v -> people());
        top.addView(countText);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // controls
        LinearLayout bar = Ui.hbox(this);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(18));
        ImageView[] mh = new ImageView[1], ch = new ImageView[1];
        FrameLayout mic = roundBtn(micOn ? "mic" : "mic_off", micOn ? 0x66000000 : Ui.BAD, mh);
        micIcon = mh[0];
        mic.setOnClickListener(v -> setMic(!micOn));
        bar.addView(mic);
        if (mode.equals("video") && camAvailable) {
            FrameLayout cam = roundBtn(camOn ? "video" : "video_off", camOn ? 0x66000000 : Ui.BAD, ch);
            camIcon = ch[0];
            cam.setOnClickListener(v -> setCam(!camOn));
            bar.addView(cam);
            FrameLayout flip = roundBtn("swap", 0x66000000, null);
            flip.setOnClickListener(v -> rtc.switchCamera());
            bar.addView(flip);
        }
        FrameLayout chat = roundBtn("chat", 0x66000000, null);
        chat.setOnClickListener(v -> toggleChat());
        chatBadge = Ui.text(this, "", 10, Color.WHITE, true);
        chatBadge.setBackground(Ui.shape(Ui.BAD, 9, 0));
        chatBadge.setGravity(Gravity.CENTER);
        chatBadge.setVisibility(View.GONE);
        chat.addView(chatBadge, new FrameLayout.LayoutParams(Ui.dp(18), Ui.dp(18), Gravity.TOP | Gravity.END));
        bar.addView(chat);
        if (hosting) {
            FrameLayout host = roundBtn("sliders", 0x66000000, null);
            host.setOnClickListener(v -> hostMenu());
            bar.addView(host);
        }
        FrameLayout leave = roundBtn("hangup", Ui.BAD, null);
        leave.setOnClickListener(v -> confirmLeave());
        bar.addView(leave);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        buildChatPanel();
        refreshStage();
    }

    private void setMic(boolean on) {
        if (on && session != null && session.micLocked) { Popup.toast(this, "The host has muted the microphone for everyone."); return; }
        micOn = on;
        if (rtc != null) rtc.setMic(on);
        if (session != null) session.setMic(on);
        if (micIcon != null) { micIcon.setImageDrawable(Icons.drawable(this, on ? "mic" : "mic_off", Color.WHITE)); ((View) micIcon.getParent()).setBackground(Ui.shape(on ? 0x66000000 : Ui.BAD, 28, 0)); }
        refreshStage();
    }
    private void setCam(boolean on) {
        if (!camAvailable) return;
        if (on && session != null && session.camLocked) { Popup.toast(this, "The host has turned off cameras for everyone."); return; }
        camOn = on;
        if (rtc != null) rtc.setCam(on);
        if (session != null) session.setCam(on);
        if (camIcon != null) { camIcon.setImageDrawable(Icons.drawable(this, on ? "video" : "video_off", Color.WHITE)); ((View) camIcon.getParent()).setBackground(Ui.shape(on ? 0x66000000 : Ui.BAD, 28, 0)); }
        refreshStage();
    }

    /* ── stage ── */
    private void refreshStage() {
        if (!inCall || stage == null || session == null) return;
        List<MeetSession.Peer> peers = session.peers();
        countText.setText(String.valueOf(peers.size() + 1));
        localTile.setName(userName + " (you)");
        localTile.setMuted(!micOn);
        localTile.bind(rtc == null ? null : rtc.localVideo(), camOn && camAvailable && mode.equals("video"), true);

        // tiles per peer (+ a screen tile when they share)
        java.util.Set<String> want = new java.util.HashSet<>();
        String shareKey = null;
        List<Tile> camTiles = new ArrayList<>();
        for (MeetSession.Peer p : peers) {
            VideoTrack[] tr = remote.get(p.id);
            Tile t = tiles.get(p.id);
            if (t == null) { t = new Tile(this, false); tiles.put(p.id, t); }
            want.add(p.id);
            t.setName(p.name + (p.isHost ? " (host)" : "") + connNote(p.id));
            t.setMuted(!p.audio);
            t.bind(tr == null ? null : tr[0], p.video, false);
            camTiles.add(t);
            if (p.screenSharing && tr != null && tr[1] != null) {
                Tile st = tiles.get(p.id + ":screen");
                if (st == null) { st = new Tile(this, false); tiles.put(p.id + ":screen", st); }
                st.setName(p.name + " is sharing");
                st.setMuted(false);
                st.bind(tr[1], true, false);
                st.fit = true;
                want.add(p.id + ":screen");
                shareKey = p.id + ":screen";
            }
        }
        for (String k : new ArrayList<>(tiles.keySet())) if (!want.contains(k)) { tiles.remove(k).release(); }
        layout(camTiles, shareKey == null ? null : tiles.get(shareKey));
    }

    private void layout(List<Tile> camTiles, Tile screen) {
        stage.removeAllViews();
        for (Tile t : camTiles) detach(t);
        detach(localTile);
        if (screen != null) detach(screen);
        int top = Ui.dp(52), bottom = Ui.dp(92);
        if (screen != null) {
            stage.addView(screen, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout strip = Ui.hbox(this);
            strip.setPadding(Ui.dp(8), top, Ui.dp(8), 0);
            List<Tile> all = new ArrayList<>(camTiles); all.add(0, localTile);
            for (Tile t : all) strip.addView(t, Ui.lp(Ui.dp(96), Ui.dp(128), 0, 0, 6, 0));
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.addView(strip);
            stage.addView(hs, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
            return;
        }
        if (camTiles.isEmpty()) {
            stage.addView(localTile, new FrameLayout.LayoutParams(-1, -1));
            TextView w = Ui.text(this, "Waiting for others to join…\nShare the code " + code, 14, Color.WHITE, false);
            w.setGravity(Gravity.CENTER);
            w.setBackground(Ui.shape(0x99000000, 14, 0));
            w.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            lp.bottomMargin = bottom + Ui.dp(24);
            stage.addView(w, lp);
        } else if (camTiles.size() == 1) {
            stage.addView(camTiles.get(0), new FrameLayout.LayoutParams(-1, -1));
            boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(land ? 160 : 108), Ui.dp(land ? 100 : 150), Gravity.BOTTOM | Gravity.END);
            lp.rightMargin = Ui.dp(12); lp.bottomMargin = bottom + Ui.dp(8);
            stage.addView(localTile, lp);
            localTile.bringToFront();
        } else {
            List<Tile> all = new ArrayList<>(camTiles); all.add(localTile);
            boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int cols = land ? Math.min(4, (int) Math.ceil(Math.sqrt(all.size() * 1.8))) : 2;
            int rows = (int) Math.ceil(all.size() / (double) cols);
            LinearLayout grid = Ui.vbox(this);
            grid.setPadding(Ui.dp(4), top, Ui.dp(4), bottom);
            int i = 0;
            for (int r = 0; r < rows; r++) {
                LinearLayout row = Ui.hbox(this);
                for (int c = 0; c < cols; c++) {
                    if (i < all.size()) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f); lp.setMargins(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3)); row.addView(all.get(i++), lp); }
                    else { row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1f)); }
                }
                grid.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
            }
            stage.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        }
    }
    private static void detach(View v) { if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v); }

    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); refreshStage(); }

    /* ── chat ── */
    private void buildChatPanel() {
        chatPanel = new FrameLayout(this);
        chatPanel.setVisibility(View.GONE);
        chatPanel.setBackgroundColor(0xE60B0F1A);
        LinearLayout col = Ui.vbox(this);
        col.setPadding(Ui.dp(14), Ui.dp(56), Ui.dp(14), Ui.dp(14));
        LinearLayout head = Ui.hbox(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "In-call chat", 17, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(Ui.iconButton(this, "x", v -> toggleChat()));
        col.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        chatScroll = new ScrollView(this);
        chatList = Ui.vbox(this);
        chatScroll.addView(chatList);
        col.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout in = Ui.hbox(this);
        final EditText e = Ui.input(this, "Message");
        in.addView(e, new LinearLayout.LayoutParams(0, -2, 1f));
        in.addView(Ui.iconButton(this, "send", v -> { String t = e.getText().toString(); if (!t.trim().isEmpty() && session != null) { session.sendChat(t); e.setText(""); } }));
        col.addView(in, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        chatPanel.addView(col, new FrameLayout.LayoutParams(-1, -1));
        root.addView(chatPanel, new FrameLayout.LayoutParams(-1, -1));
    }
    private void toggleChat() {
        chatOpen = !chatOpen;
        chatPanel.setVisibility(chatOpen ? View.VISIBLE : View.GONE);
        if (chatOpen) { unread = 0; chatBadge.setVisibility(View.GONE); chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN)); }
    }
    private void addChat(String name, String text, boolean mine) {
        if (chatList == null) return;
        LinearLayout m = Ui.vbox(this);
        m.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(10), Ui.dp(7));
        m.setBackground(Ui.shape(mine ? 0x553B82F6 : 0x33FFFFFF, 12, 0));
        m.addView(Ui.text(this, mine ? "You" : name, 11.5f, 0xFFB5C0D8, true));
        m.addView(Ui.text(this, McText.format(text, Color.WHITE), 14.5f, Color.WHITE, false));
        LinearLayout.LayoutParams lp = Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 6);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        chatList.addView(m, lp);
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
        if (!chatOpen && !mine) { unread++; chatBadge.setText(unread > 9 ? "9+" : String.valueOf(unread)); chatBadge.setVisibility(View.VISIBLE); }
    }

    /* ── people + host controls ── */
    private void people() {
        if (session == null) return;
        final List<MeetSession.Peer> ps = session.peers();
        List<String> names = new ArrayList<>();
        names.add(userName + " (you)" + (hosting ? " · host" : "") + (micOn ? "" : " · muted"));
        for (MeetSession.Peer p : ps) names.add(p.name + (p.isHost ? " · host" : "") + (p.audio ? "" : " · muted"));
        new Popup.Builder(this).setTitle("Participants (" + names.size() + ")").setItems(names.toArray(new String[0]), (d, i) -> {
            if (!hosting || i == 0) return;
            final MeetSession.Peer p = ps.get(i - 1);
            new Popup.Builder(this).setTitle("Remove " + p.name + "?").setMessage("They'll be removed from the meeting.")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (d2, w) -> session.kick(p.id)).show();
        }).setNegativeButton("Close", null).show();
    }

    private void hostMenu() {
        if (session == null) return;
        String[] items = {session.hostMicLocked ? "Unmute everyone (unlock mics)" : "Mute everyone and lock mics",
            session.hostCamLocked ? "Allow cameras again" : "Turn off all cameras and lock", "End meeting for everyone"};
        new Popup.Builder(this).setTitle("Host controls").setItems(items, (d, i) -> {
            if (i == 0) Popup.toast(this, session.hostMuteAll() ? "Everyone muted and locked." : "Microphones unlocked.");
            else if (i == 1) Popup.toast(this, session.hostCamsOff() ? "Cameras off and locked." : "Cameras unlocked.");
            else confirmLeave();
        }).setNegativeButton("Close", null).show();
    }

    private void confirmLeave() {
        new Popup.Builder(this).setTitle(hosting ? "End the meeting?" : "Leave the meeting?")
            .setMessage(hosting ? "This ends the meeting for everyone." : "You can rejoin with the same code.")
            .setNegativeButton("Stay", null).setPositiveButton(hosting ? "End" : "Leave", (d, w) -> leaveNow()).show();
    }
    private void leaveNow() {
        ending = true;
        final MeetSession s = session;
        session = null;
        inCall = false;
        Http.POOL.execute(() -> { if (s != null) s.leave(); });
        teardown();
        finish();
    }

    /* ── lifecycle ── */
    private void teardown() {
        ui.removeCallbacks(tick);
        ui.removeCallbacks(tokenRefresh);
        MeetSession s = session; session = null;
        if (s != null) Http.POOL.execute(s::close);
        for (Tile t : tiles.values()) t.release();
        tiles.clear();
        if (localTile != null) { localTile.release(); localTile = null; }
        remote.clear();
        if (rtc != null) { final MeetRtc r = rtc; rtc = null; Http.POOL.execute(r::release); }
        if (am != null && inCall) { am.setMode(oldAudioMode); am.setSpeakerphoneOn(oldSpeaker); }
        inCall = false;
        stage = null; chatPanel = null; chatList = null;
    }

    @Override protected void onPause() { super.onPause(); if (rtc != null && !isFinishing()) rtc.pauseCamera(); }
    @Override protected void onResume() { super.onResume(); if (rtc != null) rtc.resumeCamera(); }

    @Override public void onBackPressed() {
        if (chatOpen) { toggleChat(); return; }
        if (inCall) { confirmLeave(); return; }
        teardown();
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (session != null || rtc != null) teardown();
        super.onDestroy();
    }

    /* ───────────── a participant tile: video, or an avatar when the camera is off ───────────── */
    private final class Tile extends FrameLayout {
        private SurfaceViewRenderer r;
        private VideoTrack bound;
        private final TextView initials, label;
        private final ImageView mic;
        private final boolean local;
        boolean fit;
        private boolean rendererInited;

        Tile(Context c, boolean local) {
            super(c);
            this.local = local;
            setBackground(Ui.shape(0xFF182033, 14, 0));
            setClipToOutline(true);
            initials = Ui.text(c, "", 30, Color.WHITE, true);
            initials.setGravity(Gravity.CENTER);
            initials.setBackground(Ui.shape(Ui.ACC, 40, 0));
            addView(initials, new FrameLayout.LayoutParams(Ui.dp(80), Ui.dp(80), Gravity.CENTER));
            label = Ui.text(c, "", 12, Color.WHITE, true);
            label.setBackground(Ui.shape(0x99000000, 10, 0));
            label.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
            label.setSingleLine(true);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            lp.setMargins(Ui.dp(8), 0, 0, Ui.dp(8));
            addView(label, lp);
            mic = Icons.view(c, "mic_off", 16, Color.WHITE);
            mic.setBackground(Ui.shape(Ui.BAD, 12, 0));
            mic.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
            FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(Ui.dp(24), Ui.dp(24), Gravity.TOP | Gravity.END);
            mp.setMargins(0, Ui.dp(8), Ui.dp(8), 0);
            mic.setVisibility(GONE);
            addView(mic, mp);
        }

        void setName(String n) {
            label.setText(n);
            String t = n.replace("(you)", "").replace("(host)", "").replace("is sharing", "").trim();
            initials.setText(t.isEmpty() ? "?" : t.substring(0, Math.min(2, t.length())).toUpperCase(java.util.Locale.US));
        }
        void setMuted(boolean m) { mic.setVisibility(m ? VISIBLE : GONE); }

        void bind(VideoTrack t, boolean showVideo, boolean mirror) {
            boolean visible = t != null && showVideo;
            if (visible && r == null) {
                r = new SurfaceViewRenderer(getContext());
                r.setEnableHardwareScaler(true);
                if (local) r.setZOrderMediaOverlay(true);   // the small self-view must draw over the other person's video
                if (rtc != null) { try { r.init(rtc.egl.getEglBaseContext(), null); rendererInited = true; } catch (Exception ignored) { } }
                r.setScalingType(fit ? RendererCommon.ScalingType.SCALE_ASPECT_FIT : RendererCommon.ScalingType.SCALE_ASPECT_FILL);
                r.setMirror(local && mirror);
                addView(r, 0, new FrameLayout.LayoutParams(-1, -1));
            }
            if (r != null && rendererInited) {
                r.setScalingType(fit ? RendererCommon.ScalingType.SCALE_ASPECT_FIT : RendererCommon.ScalingType.SCALE_ASPECT_FILL);
                if (bound != t) {
                    if (bound != null) try { bound.removeSink(r); } catch (Exception ignored) { }
                    bound = t;
                    if (t != null) { try { t.addSink(r); } catch (Exception ignored) { bound = null; } }   // the track may already be disposed
                }
                r.setVisibility(visible ? VISIBLE : INVISIBLE);
            }
            initials.setVisibility(visible ? GONE : VISIBLE);
        }

        void release() {
            if (r != null) {
                try { if (bound != null) bound.removeSink(r); } catch (Exception ignored) { }
                bound = null;
                try { r.release(); } catch (Exception ignored) { }
                removeView(r);
                r = null; rendererInited = false;
            }
        }
    }
}
