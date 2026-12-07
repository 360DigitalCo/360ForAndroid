package com.search360.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera1Enumerator;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraEnumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.DataChannel;
import org.webrtc.RtpReceiver;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The media half of Meet, on Google's WebRTC library (org.webrtc). It follows the website's connection plan so the
 * two interoperate: every pair of people gets one PeerConnection with three m-lines in a fixed order (audio, camera,
 * screen); the larger peer id offers first, the smaller ("polite") waits, adopts the transceivers that the incoming
 * offer created, and answers. ICE candidates travel as {candidate, sdpMid, sdpMLineIndex}.
 */
final class MeetRtc implements MeetSession.Media {
    interface Events {
        /** Remote camera and screen video for a peer (either may be null). Called on a WebRTC thread. */
        void onRemote(String peerId, VideoTrack camera, VideoTrack screen);
        void onConnection(String peerId, String state);
    }

    private static boolean inited;
    private final Context app;
    private final Events ev;
    final EglBase egl;
    private final PeerConnectionFactory factory;
    private AudioSource audioSource;
    private AudioTrack audioTrack;
    private VideoSource videoSource;
    private VideoTrack videoTrack;
    private CameraVideoCapturer capturer;
    private SurfaceTextureHelper helper;
    private final Map<String, Link> links = new ConcurrentHashMap<>();
    private final Timer timer = new Timer("rtc-timer", true);

    MeetRtc(Context c, Events ev) {
        this.app = c.getApplicationContext();
        this.ev = ev;
        synchronized (MeetRtc.class) {
            if (!inited) {
                PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions());
                inited = true;
            }
        }
        egl = EglBase.create();
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(), true, true))
            .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext()))
            .createPeerConnectionFactory();
    }

    /* ── local media ── */
    /** Starts the microphone, and the front camera when {@code video}. Returns false if the camera could not start. */
    boolean startLocal(boolean video) {
        if (audioTrack == null) {
            audioSource = factory.createAudioSource(new MediaConstraints());
            audioTrack = factory.createAudioTrack("meet-audio", audioSource);
        }
        if (video && videoTrack == null) {
            try {
                CameraEnumerator en = Camera2Enumerator.isSupported(app) ? new Camera2Enumerator(app) : new Camera1Enumerator(true);
                String pick = null;
                for (String d : en.getDeviceNames()) if (en.isFrontFacing(d)) { pick = d; break; }
                if (pick == null && en.getDeviceNames().length > 0) pick = en.getDeviceNames()[0];
                if (pick == null) return false;
                capturer = en.createCapturer(pick, null);
                if (capturer == null) return false;
                helper = SurfaceTextureHelper.create("meet-capture", egl.getEglBaseContext());
                videoSource = factory.createVideoSource(false);
                capturer.initialize(helper, app, videoSource.getCapturerObserver());
                capturer.startCapture(640, 360, 30);
                videoTrack = factory.createVideoTrack("meet-video", videoSource);
            } catch (Exception e) { return false; }
        }
        return true;
    }
    VideoTrack localVideo() { return videoTrack; }
    boolean hasCamera() { return videoTrack != null; }
    void setMic(boolean on) { if (audioTrack != null) audioTrack.setEnabled(on); }
    void setCam(boolean on) { if (videoTrack != null) videoTrack.setEnabled(on); }
    void pauseCamera() { try { if (capturer != null) capturer.stopCapture(); } catch (Exception ignored) { } }
    void resumeCamera() { try { if (capturer != null) capturer.startCapture(640, 360, 30); } catch (Exception ignored) { } }
    void switchCamera() { if (capturer != null) capturer.switchCamera(null); }

    void release() {
        timer.cancel();
        for (Link l : new ArrayList<>(links.values())) l.close();
        links.clear();
        try { if (capturer != null) { capturer.stopCapture(); capturer.dispose(); } } catch (Exception ignored) { }
        capturer = null;
        if (videoTrack != null) { videoTrack.dispose(); videoTrack = null; }
        if (videoSource != null) { videoSource.dispose(); videoSource = null; }
        if (helper != null) { helper.dispose(); helper = null; }
        if (audioTrack != null) { audioTrack.dispose(); audioTrack = null; }
        if (audioSource != null) { audioSource.dispose(); audioSource = null; }
        factory.dispose();
        egl.release();
    }

    /* ── Media ── */
    @Override public MeetSession.Link open(String peerId, boolean polite, MeetSession.SignalOut out) {
        Link l = new Link(peerId, polite, out);
        links.put(peerId, l);
        return l;
    }

    private abstract static class Sdp implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription d) { }
        @Override public void onSetSuccess() { }
        @Override public void onCreateFailure(String e) { fail(e); }
        @Override public void onSetFailure(String e) { fail(e); }
        void fail(String e) { }
    }

    private interface Task { void run(Runnable done); }

    private final class Link implements MeetSession.Link, PeerConnection.Observer {
        final String peerId; final boolean polite; final MeetSession.SignalOut out;
        PeerConnection pc;
        private final ArrayDeque<Task> queue = new ArrayDeque<>();
        private boolean busy, closed, makingOffer, started, initialDone, ignoreOffer;
        private final List<IceCandidate> pendingIce = new ArrayList<>();
        private TimerTask fallback;

        Link(String peerId, boolean polite, MeetSession.SignalOut out) {
            this.peerId = peerId; this.polite = polite; this.out = out;
            List<PeerConnection.IceServer> servers = new ArrayList<>();
            servers.add(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer());
            PeerConnection.RTCConfiguration cfg = new PeerConnection.RTCConfiguration(servers);
            cfg.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
            pc = factory.createPeerConnection(cfg, this);
            if (pc == null) { closed = true; return; }   // the library could not create a connection: leave this peer without media instead of crashing
            if (!polite) enqueue(this::makeOffer);
            else {
                // Safety net, same as the website: if no offer arrives in 4 s, offer anyway.
                fallback = new TimerTask() { @Override public void run() { enqueue(d -> { if (!closed && !started && pc.getRemoteDescription() == null) makeOffer(d); else d.run(); }); } };
                try { timer.schedule(fallback, 4000); } catch (IllegalStateException ignored) { }
            }
        }

        /** Setup problems used to be swallowed silently; report them (logcat + the person's tile) so a stalled call can be diagnosed. */
        private void err(String where, String e) {
            Log.w("MeetRtc", peerId + " " + where + ": " + e);
            ev.onConnection(peerId, "ERROR " + where + ": " + e);
        }

        /* serialised processing, like the website's per-peer promise chain */
        private void enqueue(Task t) {
            synchronized (queue) { queue.add(t); if (busy) return; busy = true; }
            next();
        }
        private void next() {
            Task t;
            synchronized (queue) { t = queue.poll(); if (t == null) { busy = false; return; } }
            if (closed) { next(); return; }
            final boolean[] once = {false};
            try {
                t.run(() -> { synchronized (once) { if (once[0]) return; once[0] = true; } next(); });
            } catch (Exception e) { synchronized (once) { if (!once[0]) { once[0] = true; next(); } } }
        }

        private void addSlots() {
            RtpTransceiver.RtpTransceiverInit both = new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV);
            RtpTransceiver.RtpTransceiverInit recv = new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY);
            RtpTransceiver a = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, both);
            RtpTransceiver v = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, both);
            pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, recv);
            if (audioTrack != null) a.getSender().setTrack(audioTrack, false);
            if (videoTrack != null) v.getSender().setTrack(videoTrack, false);
        }

        private void makeOffer(final Runnable done) {
            if (closed) { done.run(); return; }
            if (!started) { started = true; addSlots(); }
            makingOffer = true;
            pc.createOffer(new Sdp() {
                @Override public void onCreateSuccess(final SessionDescription d) {
                    pc.setLocalDescription(new Sdp() {
                        @Override public void onSetSuccess() { sendDesc("offer", d); initialDone = true; makingOffer = false; done.run(); }
                        @Override void fail(String e) { err("set local offer", e); makingOffer = false; done.run(); }
                    }, d);
                }
                @Override void fail(String e) { err("create offer", e); makingOffer = false; done.run(); }
            }, new MediaConstraints());
        }

        private void sendDesc(String type, SessionDescription d) {
            try { out.send(type, new JSONObject().put("type", type).put("sdp", d.description)); } catch (Exception ignored) { }
        }

        /** The answering side uses the transceivers the offer created, by m-line order: audio, camera, screen. */
        private void adopt() {
            try { adoptNow(); } catch (Exception ignored) { }
        }

        private void adoptNow() {
            List<RtpTransceiver> all = sortedByMid();
            RtpTransceiver audio = null, cam = null, screen = null;
            for (RtpTransceiver t : all) {
                if (t.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) { if (audio == null) audio = t; }
                else if (cam == null) cam = t; else if (screen == null) screen = t;
            }
            if (audio != null) { audio.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV); if (audioTrack != null) audio.getSender().setTrack(audioTrack, false); }
            if (cam != null) { cam.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV); if (videoTrack != null) cam.getSender().setTrack(videoTrack, false); }
            if (screen != null) screen.setDirection(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY);
            started = true;
        }

        private List<RtpTransceiver> sortedByMid() {
            List<RtpTransceiver> l = new ArrayList<>();
            // copy first: the library's own list is changed on another thread while we read it
            for (RtpTransceiver t : new ArrayList<>(pc.getTransceivers())) if (t.getMid() != null) l.add(t);
            Collections.sort(l, (x, y) -> mid(x) - mid(y));
            return l;
        }
        private int mid(RtpTransceiver t) { try { return Integer.parseInt(t.getMid()); } catch (Exception e) { return 1 << 20; } }

        private void refreshRemote() {
            try { refreshRemoteNow(); } catch (Exception ignored) { }   // a peer that is closing can make the library throw; not worth a crash
        }

        private void refreshRemoteNow() {
            VideoTrack cam = null, screen = null;
            int vi = 0;
            for (RtpTransceiver t : sortedByMid()) {
                MediaStreamTrack tr = t.getReceiver().track();
                if (t.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) { if (tr != null) tr.setEnabled(true); continue; }
                if (tr instanceof VideoTrack) { if (vi == 0) cam = (VideoTrack) tr; else if (vi == 1) screen = (VideoTrack) tr; }
                vi++;
            }
            ev.onRemote(peerId, cam, screen);
        }

        @Override public void onSignal(final String type, final JSONObject data) {
            enqueue(done -> process(type, data, done));
        }

        private void process(String type, JSONObject data, final Runnable done) {
            if (closed) { done.run(); return; }
            if (type.equals("offer") || type.equals("answer")) {
                final boolean isOffer = type.equals("offer");
                final SessionDescription desc = new SessionDescription(isOffer ? SessionDescription.Type.OFFER : SessionDescription.Type.ANSWER, data.optString("sdp"));
                boolean collision = isOffer && (makingOffer || pc.signalingState() != PeerConnection.SignalingState.STABLE);
                ignoreOffer = !polite && collision;
                if (ignoreOffer) { done.run(); return; }
                if (isOffer && pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                    // polite side yields: roll back our own offer, then take theirs
                    pc.setLocalDescription(new Sdp() {
                        @Override public void onSetSuccess() { applyRemote(desc, true, done); }
                        @Override void fail(String e) { err("rollback", e); applyRemote(desc, true, done); }
                    }, new SessionDescription(SessionDescription.Type.ROLLBACK, ""));
                } else applyRemote(desc, isOffer, done);
            } else if (type.equals("ice")) {
                IceCandidate c = new IceCandidate(data.optString("sdpMid", null), data.optInt("sdpMLineIndex", 0), data.optString("candidate"));
                if (pc.getRemoteDescription() == null) pendingIce.add(c); else pc.addIceCandidate(c);
                done.run();
            } else done.run();
        }

        private void applyRemote(final SessionDescription desc, final boolean isOffer, final Runnable done) {
            final boolean firstOffer = isOffer && !started;
            pc.setRemoteDescription(new Sdp() {
                @Override public void onSetSuccess() {
                    if (firstOffer) adopt();
                    for (IceCandidate c : pendingIce) pc.addIceCandidate(c);
                    pendingIce.clear();
                    refreshRemote();
                    if (!isOffer) { initialDone = true; done.run(); return; }
                    pc.createAnswer(new Sdp() {
                        @Override public void onCreateSuccess(final SessionDescription a) {
                            pc.setLocalDescription(new Sdp() {
                                @Override public void onSetSuccess() { sendDesc("answer", a); initialDone = true; done.run(); }
                                @Override void fail(String e) { err("set local answer", e); done.run(); }
                            }, a);
                        }
                        @Override void fail(String e) { err("create answer", e); done.run(); }
                    }, new MediaConstraints());
                }
                @Override void fail(String e) { err("set remote " + (isOffer ? "offer" : "answer"), e); done.run(); }
            }, desc);
        }

        @Override public void close() {
            closed = true;
            links.remove(peerId);
            if (fallback != null) fallback.cancel();
            try { pc.close(); pc.dispose(); } catch (Exception ignored) { }
            ev.onRemote(peerId, null, null);
        }

        /* ── PeerConnection.Observer ── */
        @Override public void onIceCandidate(IceCandidate c) {
            try { out.send("ice", new JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex)); } catch (Exception ignored) { }
        }
        @Override public void onTrack(RtpTransceiver t) { if (!closed) refreshRemote(); }
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) {
            Log.i("MeetRtc", peerId + " ice " + s.name());
            ev.onConnection(peerId, s.name());
            if (s == PeerConnection.IceConnectionState.FAILED && !closed && initialDone) { try { pc.restartIce(); } catch (Exception ignored) { } }
        }
        @Override public void onRenegotiationNeeded() {
            if (closed || !initialDone) return;
            enqueue(d -> { if (!closed && pc.signalingState() == PeerConnection.SignalingState.STABLE) makeOffer(d); else d.run(); });
        }
        @Override public void onSignalingChange(PeerConnection.SignalingState s) { Log.i("MeetRtc", peerId + " signaling " + s.name()); }
        @Override public void onIceConnectionReceivingChange(boolean b) { }
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) { }
        @Override public void onIceCandidatesRemoved(IceCandidate[] c) { }
        @Override public void onAddStream(MediaStream m) { }
        @Override public void onRemoveStream(MediaStream m) { }
        @Override public void onDataChannel(DataChannel d) { }
        @Override public void onAddTrack(RtpReceiver r, MediaStream[] m) { }
    }
}
