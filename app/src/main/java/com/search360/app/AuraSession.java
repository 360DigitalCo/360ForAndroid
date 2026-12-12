package com.search360.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.media.MediaPlayer;
import android.media.audiofx.Visualizer;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/**
 * The AURA popup. Plain views with their own colours, because the app's Ui and Store statics are set up by MainActivity,
 * which may not be running when the assistant is invoked. The orb reacts to your voice while you speak and to AURA's voice
 * while it answers.
 */
public class AuraSession extends VoiceInteractionSession {
    private static final int BG1 = Color.rgb(26, 26, 40), BG2 = Color.rgb(14, 14, 22), TXT = Color.rgb(241, 245, 249), MUT = Color.rgb(148, 163, 184), ACC = Color.rgb(59, 130, 246), PILL = Color.rgb(38, 38, 56);

    private final Context c;
    private final float d;
    private Bitmap shot;          // what Android handed us when the popup opened; only used if the person taps Screen
    private Bitmap src;           // what AURA is looking at right now (screen or front camera), or null for web answers
    private boolean srcIsCamera;
    private LinearLayout btnScreen, btnCam, srcBox;
    private TextView lblScreen, lblCam;
    private String pendingQ, pendingMode;
    private boolean hasPending;
    private AuraCam camJob;
    private String webMode = "auto";   // auto: search only when a question needs fresh facts; on; off (AI only)
    private TextView webChip;
    private FrameLayout root;
    private View scrim;
    private LinearLayout panel, chips;
    private AuraOrb orb;
    private ImageView thumb;
    private TextView status, title, body;
    private LinearLayout actions;
    private EditText input;
    private ImageView mic;
    private ValueAnimator typer, micPulse;
    private SpeechRecognizer rec;
    private MediaPlayer player;
    private Visualizer viz;
    private TextToSpeech tts;
    private boolean listening, speaking, closing;
    private int req;
    private String lastSpoken = "";

    AuraSession(Context ctx) { super(ctx); c = ctx; d = ctx.getResources().getDisplayMetrics().density; }

    private int dp(int v) { return Math.round(v * d); }

    private GradientDrawable shape(int color, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }

    private android.graphics.drawable.Drawable ripple(int color, int r) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(color, r), null);
    }

    private TextView pill(String label, boolean primary, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(label); t.setTextSize(13); t.setTextColor(primary ? Color.WHITE : TXT); t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        t.setBackground(ripple(primary ? ACC : PILL, 18));
        t.setClickable(true); t.setOnClickListener(l);
        return t;
    }

    /* ───────────────────────── layout ───────────────────────── */

    @Override public View onCreateContentView() {
        root = new FrameLayout(c);
        scrim = new View(c);
        scrim.setBackgroundColor(Color.argb(150, 0, 0, 0));
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> close());
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pbg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BG1, BG2});
        pbg.setCornerRadius(dp(22));
        panel.setBackground(pbg);
        panel.setPadding(dp(12), dp(6), dp(12), dp(10));
        panel.setClickable(true);   // taps inside do not dismiss

        View grab = new View(c);
        grab.setBackground(shape(Color.argb(70, 255, 255, 255), 3));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(32), dp(3)); gl.gravity = Gravity.CENTER_HORIZONTAL;

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = new TextView(c);
        brand.setText("AURA"); brand.setTextColor(ACC); brand.setTextSize(13); brand.setLetterSpacing(0.25f); brand.setTypeface(null, android.graphics.Typeface.BOLD);
        head.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));
        thumb = new ImageView(c);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setOutlineProvider(new ViewOutlineProvider() { @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10)); } });
        thumb.setClipToOutline(true);
        thumb.setVisibility(View.GONE);
        thumb.setContentDescription("What AURA can see");
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(34), dp(34)); tl.rightMargin = dp(10);
        head.addView(thumb, tl);
        head.addView(pill("Close", false, v -> close()));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(0);
        panel.addView(head, hl);

        orb = new AuraOrb(c);
        orb.setContentDescription("Tap to talk to AURA");
        orb.setOnClickListener(v -> onOrb());
        btnScreen = sideButton(R.drawable.w_screen, "Screen", v -> tapScreen());
        btnCam = sideButton(R.drawable.w_camera, "Camera", v -> tapCamera());
        lblScreen = (TextView) btnScreen.getChildAt(1);
        lblCam = (TextView) btnCam.getChildAt(1);
        LinearLayout orbRow = new LinearLayout(c);
        orbRow.setGravity(Gravity.CENTER_VERTICAL);
        orbRow.addView(btnScreen, new LinearLayout.LayoutParams(dp(56), -2));
        orbRow.addView(orb, new LinearLayout.LayoutParams(0, dp(56), 1f));
        orbRow.addView(btnCam, new LinearLayout.LayoutParams(dp(56), -2));
        panel.addView(orbRow, new LinearLayout.LayoutParams(-1, dp(56)));

        status = new TextView(c);
        status.setTextColor(MUT); status.setTextSize(13); status.setGravity(Gravity.CENTER);
        panel.addView(status, new LinearLayout.LayoutParams(-1, -2));

        chips = new LinearLayout(c);
        String[][] cs = {{"Scan this", "identify", ""}, {"What is this?", "identify", "What is this? Answer in one or two sentences."}, {"Translate", "translate", ""}, {"Homework", "homework", ""}, {"Shop it", "shopping", ""}};
        for (int i = 0; i < cs.length; i++) {
            final String[] x = cs[i];
            TextView p = pill(x[0], i == 0, v -> run(x[2].isEmpty() ? null : x[2], x[1]));
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.rightMargin = dp(8);
            chips.addView(p, l);
        }
        webChip = pill("Web: auto", false, v -> {
            webMode = "auto".equals(webMode) ? "on" : "on".equals(webMode) ? "off" : "auto";
            webChip.setText("auto".equals(webMode) ? "Web: auto" : "on".equals(webMode) ? "Web: on" : "AI only");
        });
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2); wl.rightMargin = dp(8);
        chips.addView(webChip, wl);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(chips);
        LinearLayout.LayoutParams csl = new LinearLayout.LayoutParams(-1, -2); csl.topMargin = dp(4);
        panel.addView(hs, csl);

        LinearLayout out = new LinearLayout(c); out.setOrientation(LinearLayout.VERTICAL);
        title = new TextView(c); title.setTextColor(TXT); title.setTextSize(16); title.setTypeface(null, android.graphics.Typeface.BOLD);
        body = new TextView(c); body.setTextColor(TXT); body.setTextSize(14); body.setLineSpacing(0, 1.15f);
        body.setPadding(0, dp(4), 0, 0);
        actions = new LinearLayout(c); actions.setVisibility(View.GONE);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2); al.rightMargin = dp(8);
        actions.addView(pill("Copy", false, v -> copy()), al);
        actions.addView(pill("Open in AURA", false, v -> openApp(null)), al);
        actions.addView(pill("Say again", false, v -> speak(lastSpoken)), al);
        LinearLayout.LayoutParams acl = new LinearLayout.LayoutParams(-2, -2); acl.topMargin = dp(6);
        srcBox = new LinearLayout(c); srcBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sbl = new LinearLayout.LayoutParams(-1, -2); sbl.topMargin = dp(8);
        out.addView(title); out.addView(body); out.addView(srcBox, sbl); out.addView(actions, acl);
        ScrollView sv = new ScrollView(c) {
            @Override protected void onMeasure(int w, int h) {
                if (title.length() == 0 && body.length() == 0) { setMeasuredDimension(MeasureSpec.getSize(w), 0); return; }
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(dp(110), MeasureSpec.AT_MOST));
            }
        };
        sv.addView(out);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(4);
        panel.addView(sv, sl);

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(c);
        input.setHint("Ask a quick question"); input.setHintTextColor(MUT); input.setTextColor(TXT); input.setTextSize(14);
        input.setSingleLine(true); input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        input.setBackground(shape(PILL, 20)); input.setPadding(dp(14), dp(8), dp(14), dp(8));
        input.setOnEditorActionListener((v, a, e) -> { ask(); return true; });
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        mic = new ImageView(c);
        mic.setImageResource(R.drawable.ic_mic);
        mic.setColorFilter(Color.WHITE);
        mic.setPadding(dp(9), dp(9), dp(9), dp(9));
        mic.setBackground(ripple(ACC, 20));
        mic.setClickable(true);
        mic.setContentDescription("Talk");
        mic.setOnClickListener(v -> onOrb());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(40), dp(40)); ml.leftMargin = dp(8);
        row.addView(mic, ml);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(6);
        panel.addView(row, rl);

        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        pl.setMargins(dp(10), 0, dp(10), dp(6));
        root.addView(panel, pl);
        root.setOnApplyWindowInsetsListener((v, in) -> { ((FrameLayout.LayoutParams) panel.getLayoutParams()).bottomMargin = dp(6) + in.getSystemWindowInsetBottom(); panel.requestLayout(); return in; });
        return root;
    }

    /** A round icon button with a label under it, used on either side of the orb. */
    private LinearLayout sideButton(int icon, String label, View.OnClickListener l) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClickable(true); col.setOnClickListener(l);
        col.setContentDescription(label);
        ImageView iv = new ImageView(c);
        iv.setImageResource(icon);
        iv.setColorFilter(Color.WHITE);
        iv.setPadding(dp(8), dp(8), dp(8), dp(8));
        iv.setBackground(ripple(PILL, 22));
        col.addView(iv, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView t = new TextView(c);
        t.setText(label); t.setTextColor(MUT); t.setTextSize(11); t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2); tl.topMargin = dp(2);
        col.addView(t, tl);
        return col;
    }

    private void markSource(boolean screen, boolean camera) {
        ((ImageView) btnScreen.getChildAt(0)).setBackground(ripple(screen ? ACC : PILL, 22));
        ((ImageView) btnCam.getChildAt(0)).setBackground(ripple(camera ? ACC : PILL, 22));
        lblScreen.setTextColor(screen ? TXT : MUT); lblCam.setTextColor(camera ? TXT : MUT);
        input.setHint(screen || camera ? "Ask about this, or anything" : "Ask anything");
    }

    private void nudge() {   // gently shake both buttons to say "pick one"
        for (View v : new View[]{btnScreen, btnCam}) {
            v.animate().cancel();
            v.setScaleX(1f); v.setScaleY(1f);
            v.animate().scaleX(1.14f).scaleY(1.14f).setDuration(140).withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(new OvershootInterpolator(3f)).start()).start();
        }
    }

    private void useSource(Bitmap b, boolean camera) {
        src = b; srcIsCamera = camera;
        thumb.setImageBitmap(b);
        thumb.setVisibility(View.VISIBLE);
        thumb.setScaleX(0.6f); thumb.setScaleY(0.6f); thumb.setAlpha(0f);
        thumb.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).setInterpolator(new OvershootInterpolator(2f)).start();
        markSource(!camera, camera);
        if (hasPending) { hasPending = false; run(pendingQ, pendingMode); }
        else if (!listening && !speaking) setStatus((camera ? "Looking through the front camera." : "Looking at your screen.") + " Ask about it, or ask anything.");
    }

    private void tapScreen() {
        mic.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (src != null && !srcIsCamera) { clearSource(); return; }   // tap again to go back to web answers
        if (shot == null) { setStatus("No screen access. Turn on \"Use screenshot\" in your assistant settings. Camera and web answers still work."); return; }
        useSource(shot, false);
    }

    private void tapCamera() {
        mic.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (src != null && srcIsCamera) { clearSource(); return; }
        if (c.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            setStatus("Allow the camera for 360 in Settings, or tap Screen instead."); return;
        }
        stopAudio(); stopListening();
        if (camJob != null) camJob.cancel();
        orb.setState(AuraOrb.THINK);
        setStatus("Look at the front camera…");
        req++;
        final int my = ++camGen;
        camBusy = true;
        camJob = AuraCam.capture(c, (bm, err) -> {
            camBusy = false;
            if (my != camGen || closing) return;
            orb.setState(AuraOrb.IDLE);
            if (bm == null) { setStatus(err == null ? "Couldn't use the camera." : err); hasPending = false; return; }
            useSource(bm, true);
        });
    }

    private boolean camBusy;
    private int camGen;   // separate from req so answering a question never throws away the camera photo

    /** Opens on the front camera without interrupting listening; skipped with a hint if the camera isn't allowed. */
    private void autoCamera() {
        if (c.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (!listening) setStatus("Allow the camera for 360 in Settings to look at things. You can still ask questions."); return;
        }
        if (camJob != null) camJob.cancel();
        camBusy = true;
        final int my = ++camGen;
        camJob = AuraCam.capture(c, (bm, err) -> {
            camBusy = false;
            if (my != camGen || closing || src != null) return;
            if (bm == null) { if (!listening) setStatus(err == null ? "Couldn't use the camera." : err); return; }
            useSource(bm, true);
        });
    }

    private void clearSource() {
        src = null; hasPending = false;
        thumb.setVisibility(View.GONE);
        markSource(false, false);
        setStatus("Nothing selected. Questions go to the AI. Pick Screen or Camera to ask about what you see.");
    }

    /* ───────────────────────── lifecycle ───────────────────────── */

    @Override public void onShow(Bundle args, int flags) {
        super.onShow(args, flags);
        closing = false; shot = null; src = null; hasPending = false; req++;
        if (camJob != null) { camJob.cancel(); camJob = null; }
        camGen++; camBusy = false;
        try { getWindow().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); } catch (Throwable ignored) { /* default is fine */ }
        stopAudio(); stopListening();
        title.setText(""); body.setText(""); actions.setVisibility(View.GONE); thumb.setVisibility(View.GONE); srcBox.removeAllViews();
        input.setText("");
        markSource(false, false);
        btnScreen.setAlpha(0.45f);
        setStatus("Pick Screen or Camera, or just ask.");
        orb.setState(AuraOrb.IDLE);

        // slide the panel up, fade the scrim in, stagger the chips
        scrim.animate().cancel(); panel.animate().cancel();
        scrim.setAlpha(0f); scrim.animate().alpha(1f).setDuration(220).start();
        panel.setTranslationY(dp(300));
        panel.animate().translationY(0).setDuration(320).setInterpolator(new DecelerateInterpolator(2f)).start();
        for (int i = 0; i < chips.getChildCount(); i++) {
            View v = chips.getChildAt(i);
            v.animate().cancel(); v.setAlpha(0f); v.setTranslationY(dp(10));
            v.animate().alpha(1f).translationY(0).setStartDelay(160L + 50L * i).setDuration(240).start();
        }
        // Screen stays greyed out if Android doesn't send a screenshot; camera and web answers still work.
        // Default to the front camera: take the photo now so "what is this" works right away.
        status.postDelayed(() -> { if (!closing && src == null && !camBusy) autoCamera(); }, 250);
        // Like any assistant, start listening straight away.
        status.postDelayed(() -> { if (!closing && !listening && c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) listen(); }, 450);
    }

    @Override public void onHandleScreenshot(Bitmap screenshot) {
        super.onHandleScreenshot(screenshot);
        if (screenshot == null || thumb == null) return;
        shot = screenshot;   // kept in memory only; nothing is sent unless the person taps Screen
        btnScreen.animate().alpha(1f).setDuration(220).start();
        if (!listening && !speaking && src == null) setStatus("Screen ready. Tap Screen or Camera, or just ask.");
    }

    @Override public void onHide() {
        req++; closing = true;
        stopAudio(); stopListening();
        if (typer != null) typer.cancel();
        if (camJob != null) { camJob.cancel(); camJob = null; }
        super.onHide();
    }

    @Override public void onDestroy() {
        if (tts != null) { try { tts.shutdown(); } catch (Exception ignored) { /* ignore */ } tts = null; }
        super.onDestroy();
    }

    private void close() {
        if (closing) return;
        closing = true;
        stopAudio(); stopListening();
        scrim.animate().alpha(0f).setDuration(180).start();
        panel.animate().translationY(panel.getHeight() + dp(40)).setDuration(220).setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).withEndAction(this::hide).start();
    }

    private void setStatus(String s) {
        if (status == null) return;
        status.animate().cancel();
        status.setAlpha(0f); status.setText(s); status.animate().alpha(1f).setDuration(180).start();
    }

    /* ───────────────────────── asking ───────────────────────── */

    private void onOrb() {
        mic.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (speaking) { stopAudio(); setStatus("Tap the orb to talk"); return; }
        if (listening) { if (rec != null) rec.stopListening(); return; }
        listen();
    }

    private void ask() {
        String q = input.getText().toString().trim();
        if (q.isEmpty()) return;
        input.setText("");
        if (src != null && aboutPicture(q)) run(q, "identify"); else aiAsk(q);
    }

    /** Words that point at what the camera or screen shows; anything else is a general question for the AI. */
    private static boolean aboutPicture(String q) {
        return java.util.regex.Pattern.compile("\\b(this|that|these|those|it|here|there|picture|photo|image|screen|camera|see|seeing|look|looking|scan|read|translate|identify|homework|solve|shop|buy|worth|wearing|holding|in front)\\b", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(q).find();
    }

    private void run(final String question, final String mode) {
        if (src == null) {   // nothing chosen to look at yet: ask, then run as soon as a source is picked
            pendingQ = question; pendingMode = mode; hasPending = true;
            setStatus("Pick Screen or Camera for AURA to look at."); nudge(); return;
        }
        stopAudio(); stopListening();
        final int my = ++req;
        orb.setState(AuraOrb.THINK);
        setStatus("Thinking…");
        title.setText(""); body.setText(""); actions.setVisibility(View.GONE);
        final Bitmap b = src;
        new Thread(() -> {
            JSONObject j = null; String err = null;
            try { j = AuraCore.identify(b, question, mode); } catch (Exception e) { err = e.getMessage() == null ? "Something went wrong." : e.getMessage(); }
            final JSONObject fj = j; final String fe = err;
            status.post(() -> {
                if (my != req || closing) return;
                if (fj == null) { orb.setState(AuraOrb.IDLE); setStatus(fe); return; }
                orb.setState(AuraOrb.IDLE);
                setStatus("");
                show(fj);
            });
        }, "aura-assist").start();
    }

    /** A general question: answered by the AI, with web results only if asked for or clearly needed. */
    private void aiAsk(final String q) {
        stopAudio(); stopListening();
        final int my = ++req;
        orb.setState(AuraOrb.THINK);
        setStatus("on".equals(webMode) ? "Searching the web…" : "Thinking…");
        title.setText(""); body.setText(""); srcBox.removeAllViews(); actions.setVisibility(View.GONE);
        new Thread(() -> {
            JSONObject j = null; String err = null;
            try { j = AuraCore.ask(q, webMode); } catch (Exception e) { err = e.getMessage() == null ? "Something went wrong." : e.getMessage(); }
            final JSONObject fj = j; final String fe = err;
            status.post(() -> {
                if (my != req || closing) return;
                orb.setState(AuraOrb.IDLE);
                if (fj == null) { setStatus(fe); return; }
                setStatus("");
                showWeb(q, fj);
            });
        }, "aura-ask").start();
    }

    private void showWeb(String q, JSONObject j) {
        title.setText(q.length() > 70 ? q.substring(0, 67) + "…" : q);
        title.setTextSize(16); title.setTextColor(MUT);
        title.setAlpha(0f); title.animate().alpha(1f).setDuration(200).start();
        type(j.optString("answer", "").replaceAll("\\s?\\[\\d+\\]", "").trim());
        srcBox.removeAllViews();
        JSONArray sr = j.optBoolean("web", false) ? j.optJSONArray("sources") : null;
        for (int i = 0; sr != null && i < sr.length() && i < 4; i++) {
            JSONObject o = sr.optJSONObject(i); if (o == null) continue;
            final String url = o.optString("url", "");
            TextView t = new TextView(c);
            t.setText(o.optString("title", url)); t.setTextColor(ACC); t.setTextSize(13);
            t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(0, dp(5), 0, dp(5));
            t.setOnClickListener(v -> openUrl(url));
            t.setAlpha(0f); t.animate().alpha(1f).setStartDelay(250L + 70L * i).setDuration(220).start();
            srcBox.addView(t);
        }
        actions.setVisibility(View.VISIBLE);
        actions.setAlpha(0f); actions.animate().alpha(1f).setStartDelay(300).setDuration(240).start();
        speak(j.optString("spoken", ""));
    }

    private void openUrl(String url) {
        if (!url.startsWith("http")) return;
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startAssistantActivity(i); } catch (Exception e) { try { c.startActivity(i); } catch (Exception ignored) { /* no browser */ } }
        hide();
    }

    private void show(JSONObject j) {
        title.setTextSize(20); title.setTextColor(TXT); srcBox.removeAllViews();
        title.setText(j.optString("title", ""));
        title.setAlpha(0f); title.setTranslationY(dp(8)); title.animate().alpha(1f).translationY(0).setDuration(240).start();
        StringBuilder sb = new StringBuilder();
        String tr = j.optString("translation", ""), an = j.optString("answer", ""), sum = j.optString("summary", "");
        if (!tr.isEmpty()) sb.append(tr).append("\n\n");
        if (!an.isEmpty()) sb.append("Answer: ").append(an).append("\n\n");
        JSONArray st = j.optJSONArray("steps");
        for (int i = 0; st != null && i < st.length(); i++) sb.append(i + 1).append(". ").append(st.optString(i)).append("\n");
        if (st != null && st.length() > 0) sb.append("\n");
        if (!sum.isEmpty()) sb.append(sum);
        final String full = sb.toString().trim();
        type(full);
        actions.setVisibility(View.VISIBLE);
        actions.setAlpha(0f); actions.animate().alpha(1f).setStartDelay(300).setDuration(240).start();
        speak(AuraCore.line(j));
    }

    /** Text appears as if being written; long answers appear at once. */
    private void type(final String full) {
        if (typer != null) typer.cancel();
        if (full.length() > 600) { body.setText(full); return; }
        typer = ValueAnimator.ofInt(0, full.length());
        typer.setDuration(Math.max(250, Math.min(1100, full.length() * 14L)));
        typer.addUpdateListener(a -> body.setText(full.substring(0, (Integer) a.getAnimatedValue())));
        typer.start();
    }

    private void copy() {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("AURA", (title.getText() + "\n" + body.getText()).trim()));
            setStatus("Copied");
        } catch (Exception e) { setStatus("Couldn't copy"); }
    }

    /* ───────────────────────── voice out ───────────────────────── */

    private void stopAudio() {
        speaking = false;
        if (viz != null) { try { viz.setEnabled(false); viz.release(); } catch (Exception ignored) { /* ignore */ } viz = null; }
        if (player != null) { try { player.release(); } catch (Exception ignored) { /* ignore */ } player = null; }
        if (tts != null) { try { tts.stop(); } catch (Exception ignored) { /* ignore */ } }
        if (orb != null) { orb.setSynthetic(false); if (!listening) orb.setState(AuraOrb.IDLE); }
    }

    /** Cartesia voice first, the phone's own voice as the fallback. The orb follows the audio. */
    private void speak(final String text) {
        if (text == null || text.isEmpty()) return;
        lastSpoken = text;
        final int my = req;
        new Thread(() -> {
            byte[] mp3 = AuraCore.tts(text);
            if (my != req || closing) return;
            if (mp3 == null) { status.post(() -> phoneVoice(text, my)); return; }
            try {
                final File f = new File(c.getCacheDir(), "aura-say.mp3");
                FileOutputStream fo = new FileOutputStream(f); fo.write(mp3); fo.close();
                status.post(() -> {
                    if (my != req || closing) return;
                    try {
                        stopAudio();
                        final MediaPlayer mp = new MediaPlayer();
                        player = mp;
                        mp.setDataSource(f.getAbsolutePath());
                        mp.setOnPreparedListener(m -> { if (player != m) return; m.start(); startViz(m); });
                        mp.setOnCompletionListener(m -> { if (player == m) { stopAudio(); setStatus("Tap the orb to talk"); } });
                        mp.setOnErrorListener((m, w, x) -> { phoneVoice(text, my); return true; });
                        speaking = true; orb.setState(AuraOrb.SPEAK); setStatus("");
                        mp.prepareAsync();
                    } catch (Exception e) { phoneVoice(text, my); }
                });
            } catch (Exception e) { status.post(() -> phoneVoice(text, my)); }
        }, "aura-say").start();
    }

    /** Real loudness from the audio being played; if the phone won't allow it, a natural-looking rhythm instead. */
    private void startViz(MediaPlayer m) {
        try {
            viz = new Visualizer(m.getAudioSessionId());
            viz.setCaptureSize(Visualizer.getCaptureSizeRange()[0]);
            viz.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) {
                    float s = 0;
                    for (byte x : w) { int q = (x & 0xFF) - 128; s += q * q; }
                    orb.setLevel((float) Math.sqrt(s / w.length) / 38f);
                }
                @Override public void onFftDataCapture(Visualizer v, byte[] f, int rate) {}
            }, Visualizer.getMaxCaptureRate() / 2, true, false);
            viz.setEnabled(true);
            orb.setSynthetic(false);
        } catch (Throwable t) { viz = null; orb.setSynthetic(true); }
    }

    private void phoneVoice(final String text, final int my) {
        if (my != req || closing) return;
        speaking = true; orb.setSynthetic(true); orb.setState(AuraOrb.SPEAK); setStatus("");
        final Runnable go = () -> {
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { status.post(() -> { if (my == req) { stopAudio(); setStatus("Tap the orb to talk"); } }); }
                @Override public void onError(String id) { status.post(() -> { if (my == req) stopAudio(); }); }
            });
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aura");
        };
        if (tts == null) tts = new TextToSpeech(c, st -> { if (st == TextToSpeech.SUCCESS) go.run(); else stopAudio(); });
        else go.run();
    }

    /* ───────────────────────── voice in ───────────────────────── */

    private void stopListening() {
        listening = false;
        if (micPulse != null) { micPulse.cancel(); micPulse = null; }
        if (mic != null) { mic.setScaleX(1f); mic.setScaleY(1f); }
        if (rec != null) { try { rec.destroy(); } catch (Exception ignored) { /* ignore */ } rec = null; }
        if (orb != null && !speaking) orb.setState(AuraOrb.IDLE);
    }

    private void listen() {
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            setStatus("Allow the microphone for 360 in Settings to talk to AURA."); return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { setStatus("This phone has no speech recogniser. Type instead."); return; }
        stopAudio(); stopListening();
        try {
            rec = SpeechRecognizer.createSpeechRecognizer(c);
            rec.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { listening = true; orb.setState(AuraOrb.LISTEN); setStatus("Listening…"); startMicPulse(); }
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float db) { orb.setLevel((db + 2f) / 12f); }   // -2..10 dB
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() { listening = false; orb.setState(AuraOrb.THINK); setStatus("Got it…"); if (micPulse != null) micPulse.cancel(); mic.setScaleX(1f); mic.setScaleY(1f); }
                public void onError(int e) { stopListening(); setStatus(e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "Didn't catch that. Tap the orb to try again." : "Couldn't hear that. Tap the orb to try again."); }
                public void onPartialResults(Bundle b) {
                    ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (l != null && !l.isEmpty() && !l.get(0).isEmpty()) setStatus("“" + l.get(0) + "”");
                }
                public void onEvent(int t, Bundle b) {}
                public void onResults(Bundle r) {
                    ArrayList<String> l = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    stopListening();
                    if (l != null && !l.isEmpty()) command(l.get(0)); else setStatus("Didn't catch that. Tap the orb to try again.");
                }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            rec.startListening(i);
            orb.setState(AuraOrb.LISTEN);
        } catch (Exception e) { stopListening(); setStatus("Couldn't start the microphone."); }
    }

    private void startMicPulse() {
        if (micPulse != null) micPulse.cancel();
        micPulse = ValueAnimator.ofFloat(1f, 1.18f);
        micPulse.setDuration(650); micPulse.setRepeatMode(ValueAnimator.REVERSE); micPulse.setRepeatCount(ValueAnimator.INFINITE);
        micPulse.addUpdateListener(a -> { float v = (Float) a.getAnimatedValue(); mic.setScaleX(v); mic.setScaleY(v); });
        micPulse.start();
    }

    /** "Scan this", "translate this", "help with this homework" or any other question. */
    private void command(String said) {
        String s = said.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("close") || s.equals("cancel") || s.equals("never mind")) { close(); return; }
        if (s.contains("translate")) run(null, "translate");
        else if (s.contains("homework") || s.contains("solve")) run(null, "homework");
        else if (s.contains("buy") || s.contains("shop") || s.contains("price")) run(null, "shopping");
        else if (s.startsWith("scan") || s.contains("what is this") || s.contains("what's this") || s.contains("look at this")) run(s.startsWith("scan") ? null : said, "identify");
        else if (src != null && aboutPicture(said)) run(said, "identify");   // it points at what is selected
        else aiAsk(said);
    }

    private void openApp(String mode) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra("open", "aura");
        if (mode != null) i.putExtra("mode", mode);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startAssistantActivity(i); } catch (Exception e) { c.startActivity(i); }
        hide();
    }
}
