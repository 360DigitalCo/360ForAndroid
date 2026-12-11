package com.search360.app;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * AURA: 360's visual search. Live camera (Camera2) or a photo from the gallery goes to the `aura` edge function, which
 * answers with what it is, objects with boxes, visible text and search queries. Results hand off to the app's search,
 * and the answer is read aloud with the Cartesia voice (`aura-tts`), falling back to the phone's own voice.
 * Framework-only: no Google libraries. On-device OCR / barcode / tracking from the web version are not ported.
 */
final class LensScreen extends Screen {
    /** Set by the widgets and the assistant popup before the screen opens. */
    static String mode = "identify";
    private FrameLayout stage;
    private TextureView tv;
    private ImageView pic;
    private BoxOverlay overlay;
    private View scanBar;
    private TextView empty, camBtn, snapBtn, talkBtn;
    private EditText ask;
    private LinearLayout results;

    private Bitmap frame;
    // crop: normalised x, y, w, h in frame coordinates, null for the whole picture
    private float[] crop;
    private boolean cropMode;
    private TextView cropBtn;
    private String[] localCode;
    private String localText = "";
    private boolean talk = true, busy, camOn;
    private int req, speechReq;

    // camera
    private CameraDevice cam;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HandlerThread th;
    private Handler bg;
    private int sensorOri = 90;
    private Size previewSize = new Size(1280, 960);
    private boolean opening;

    // result state
    private JSONObject last;
    private int selected = -1;

    // speech
    private android.media.MediaPlayer player;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady;
    private java.io.File audioFile;

    @Override String title() { return "AURA"; }

    @Override void onDestroy() { closeCamera(); stopSpeech(); if (tts != null) { tts.shutdown(); tts = null; } super.onDestroy(); }

    @Override boolean onBack() { if (camOn) { closeCamera(); return true; } return false; }

    /* ───────────────────────── UI ───────────────────────── */

    @Override View build() {
        LinearLayout l = col();

        int w = c.getResources().getDisplayMetrics().widthPixels - Ui.dp(28);
        int h = Math.min(w * 4 / 3, (int) (c.getResources().getDisplayMetrics().heightPixels * 0.5f));
        stage = new FrameLayout(c);
        stage.setBackground(Ui.shape(0xFF07070B, 18, Ui.LINE));
        stage.setClipToOutline(true);
        pic = new ImageView(c);
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pic.setVisibility(View.GONE);
        stage.addView(pic, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        overlay = new BoxOverlay();
        stage.addView(overlay, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        scanBar = new View(c);
        scanBar.setBackground(Ui.gradient(0));
        scanBar.setVisibility(View.GONE);
        stage.addView(scanBar, new FrameLayout.LayoutParams(Ui.MATCH, Ui.dp(3)));
        empty = Ui.text(c, "Search with your camera.\nOpen it, or add a photo.", 15, 0xFFC9CCD6, false);
        empty.setGravity(Gravity.CENTER);
        stage.addView(empty, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        l.addView(stage, Ui.lp(Ui.MATCH, h, 0, 0, 0, 12));

        LinearLayout row = Ui.hbox(c);
        camBtn = Ui.chip(c, "Open camera", true);
        camBtn.setOnClickListener(v -> { if (camOn) closeCamera(); else a.requestCamera(this::openCamera); });
        snapBtn = Ui.chip(c, "Identify", false);
        snapBtn.setOnClickListener(v -> onIdentify(null));
        TextView photo = Ui.chip(c, "Photo", false);
        photo.setOnClickListener(v -> a.pickFile("image/*", this::loadPhoto));
        cropBtn = Ui.chip(c, "Crop", false);
        cropBtn.setOnClickListener(v -> {
            if (frame == null) { toast("Take or add a picture first."); return; }
            if (cropMode || crop != null) { cropMode = false; crop = null; cropBtn.setText("Crop"); }
            else { cropMode = true; cropBtn.setText("Crop: drag"); toast("Drag over the part you want to look at."); }
            overlay.invalidate();
        });
        talkBtn = Ui.chip(c, "Talk: on", false);
        talkBtn.setOnClickListener(v -> {
            talk = !talk; talkBtn.setText(talk ? "Talk: on" : "Talk: off");
            if (!talk) stopSpeech();
        });
        row.addView(camBtn); row.addView(snapBtn); row.addView(photo); row.addView(cropBtn); row.addView(talkBtn);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        l.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));

        LinearLayout modeRow = Ui.hbox(c);
        final String[][] modes = {{"identify", "Identify"}, {"translate", "Translate"}, {"homework", "Homework"}, {"shopping", "Shopping"}};
        final List<TextView> modeChips = new ArrayList<>();
        for (final String[] m : modes) {
            final TextView ch = Ui.chip(c, m[1], m[0].equals(mode));
            modeChips.add(ch);
            ch.setOnClickListener(v -> {
                mode = m[0];
                for (int k = 0; k < modeChips.size(); k++) { TextView o = modeChips.get(k); boolean on = modes[k][0].equals(mode); o.setTextColor(on ? 0xFFFFFFFF : Ui.TXT); o.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE))); }
            });
            modeRow.addView(ch, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        }
        android.widget.HorizontalScrollView modeScroll = new android.widget.HorizontalScrollView(c);
        modeScroll.setHorizontalScrollBarEnabled(false); modeScroll.addView(modeRow);
        l.addView(modeScroll, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));

        LinearLayout askRow = Ui.hbox(c);
        ask = Ui.input(c, "Ask about it: what is this?");
        ask.setSingleLine(true);
        askRow.addView(ask, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView go = Ui.chip(c, "Ask", true);
        go.setOnClickListener(v -> { String q = ask.getText().toString().trim(); if (!q.isEmpty()) onIdentify(q); });
        askRow.addView(go, Ui.lp(Ui.WRAP, Ui.WRAP, 8, 0, 0, 0));
        l.addView(askRow, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        results = Ui.vbox(c);
        l.addView(results, Ui.lp(Ui.MATCH, Ui.WRAP));
        say("Results show up here. Frames are sent to a free vision model to be identified and are not stored by 360. AURA does not identify people by face.");
        return scroll(l);
    }

    private void say(String s) {
        results.removeAllViews();
        TextView t = Ui.text(c, s, 14, Ui.MUT, false);
        t.setLineSpacing(0, 1.15f);
        results.addView(t);
    }

    /** Draws the selected object's box over the picture (boxes are normalised to the fitted image). */
    private final class BoxOverlay extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG), bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        BoxOverlay() { super(LensScreen.this.c); p.setStyle(Paint.Style.STROKE); tp.setColor(0xFFFFFFFF); tp.setTextSize(Ui.dp(12)); }
        private float dx, dy;
        private float[] map() {   // ox, oy, scale
            if (frame == null) return null;
            float W = getWidth(), H = getHeight(), fw = frame.getWidth(), fh = frame.getHeight(), k = Math.min(W / fw, H / fh);
            return new float[]{(W - fw * k) / 2f, (H - fh * k) / 2f, k};
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (!cropMode || frame == null) return false;
            float[] m = map(); if (m == null) return false;
            float fw = frame.getWidth(), fh = frame.getHeight();
            float nx = Math.max(0, Math.min(1, (e.getX() - m[0]) / (fw * m[2]))), ny = Math.max(0, Math.min(1, (e.getY() - m[1]) / (fh * m[2])));
            getParent().requestDisallowInterceptTouchEvent(true);
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: dx = nx; dy = ny; crop = null; last = null; invalidate(); return true;
                case android.view.MotionEvent.ACTION_MOVE: crop = new float[]{Math.min(dx, nx), Math.min(dy, ny), Math.abs(nx - dx), Math.abs(ny - dy)}; invalidate(); return true;
                case android.view.MotionEvent.ACTION_UP:
                    if (crop == null || crop[2] < 0.05f || crop[3] < 0.05f) { crop = null; cropMode = false; cropBtn.setText("Crop"); }
                    else { cropMode = false; cropBtn.setText("Crop: on (tap to clear)"); }
                    invalidate(); return true;
                default: return true;
            }
        }
        @Override protected void onDraw(Canvas cv) {
            float[] m = map();
            if (crop != null && m != null) {
                float fw = frame.getWidth() * m[2], fh = frame.getHeight() * m[2];
                RectF r = new RectF(m[0] + crop[0] * fw, m[1] + crop[1] * fh, m[0] + (crop[0] + crop[2]) * fw, m[1] + (crop[1] + crop[3]) * fh);
                bp.setColor(0x88000000);
                cv.drawRect(m[0], m[1], m[0] + fw, r.top, bp); cv.drawRect(m[0], r.bottom, m[0] + fw, m[1] + fh, bp);
                cv.drawRect(m[0], r.top, r.left, r.bottom, bp); cv.drawRect(r.right, r.top, m[0] + fw, r.bottom, bp);
                p.setStrokeWidth(Ui.dp(2)); p.setColor(0xFFFFFFFF); cv.drawRect(r, p);
            }
            if (last == null || frame == null) return;
            JSONArray objs = last.optJSONArray("objects");
            if (objs == null) return;
            float W = getWidth(), H = getHeight(), fw = frame.getWidth(), fh = frame.getHeight(), k = Math.min(W / fw, H / fh);
            float ox = (W - fw * k) / 2f, oy = (H - fh * k) / 2f;
            for (int i = 0; i < objs.length(); i++) {
                JSONObject o = objs.optJSONObject(i); JSONArray b = o == null ? null : o.optJSONArray("box");
                if (b == null || b.length() < 4) continue;
                boolean sel = i == selected;
                RectF r = new RectF(ox + (float) b.optDouble(0) * fw * k, oy + (float) b.optDouble(1) * fh * k,
                        ox + (float) (b.optDouble(0) + b.optDouble(2)) * fw * k, oy + (float) (b.optDouble(1) + b.optDouble(3)) * fh * k);
                p.setStrokeWidth(Ui.dp(sel ? 3 : 1.5f)); p.setColor(sel ? Ui.ACC : 0xB3FFFFFF);
                cv.drawRoundRect(r, Ui.dp(8), Ui.dp(8), p);
                String lab = o.optString("label");
                float tw = tp.measureText(lab) + Ui.dp(12);
                bp.setColor(sel ? Ui.ACC : 0x99000000);
                float ty = Math.max(0, r.top - Ui.dp(20));
                cv.drawRect(r.left, ty, r.left + tw, ty + Ui.dp(20), bp);
                cv.drawText(lab, r.left + Ui.dp(6), ty + Ui.dp(14), tp);
            }
        }
    }

    /* ───────────────────────── camera ───────────────────────── */

    private void openCamera() {
        if (camOn || opening) return;
        opening = true;
        frame = null; crop = null; cropMode = false; last = null; selected = -1; pic.setVisibility(View.GONE); overlay.invalidate();
        tv = new TextureView(c);
        stage.addView(tv, 0, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        empty.setVisibility(View.GONE);
        th = new HandlerThread("aura-cam"); th.start(); bg = new Handler(th.getLooper());
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { openDevice(st); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        if (tv.isAvailable()) openDevice(tv.getSurfaceTexture());
        camOn = true; camBtn.setText("Close camera");
        say("Point at something and tap Identify.");
    }

    private Size pick(Size[] sizes, int maxLong, boolean fourThree) {
        Size best = null;
        for (Size s : sizes) {
            int lg = Math.max(s.getWidth(), s.getHeight());
            if (lg > maxLong) continue;
            if (fourThree && Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > 40) continue;
            if (best == null || s.getWidth() * s.getHeight() > best.getWidth() * best.getHeight()) best = s;
        }
        return best != null ? best : sizes[0];
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void openDevice(final SurfaceTexture st) {
        try {
            CameraManager m = (CameraManager) c.getSystemService(android.content.Context.CAMERA_SERVICE);
            String id = null;
            for (String s : m.getCameraIdList()) {
                Integer f = m.getCameraCharacteristics(s).get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraCharacteristics.LENS_FACING_BACK) { id = s; break; }
            }
            if (id == null && m.getCameraIdList().length > 0) id = m.getCameraIdList()[0];
            if (id == null) { fail("No camera found."); return; }
            CameraCharacteristics ch = m.getCameraCharacteristics(id);
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOri = so == null ? 90 : so;
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            previewSize = pick(map.getOutputSizes(SurfaceTexture.class), 1280, true);
            Size jpeg = pick(map.getOutputSizes(ImageFormat.JPEG), 1600, true);
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            reader = ImageReader.newInstance(jpeg.getWidth(), jpeg.getHeight(), ImageFormat.JPEG, 2);
            final boolean swap = sensorOri == 90 || sensorOri == 270;
            final float ar = swap ? (float) previewSize.getHeight() / previewSize.getWidth() : (float) previewSize.getWidth() / previewSize.getHeight();
            a.runOnUiThread(() -> fitPreview(ar));
            m.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { cam = d; startPreview(st); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); cam = null; }
                @Override public void onError(CameraDevice d, int e) { d.close(); cam = null; a.runOnUiThread(() -> fail("The camera couldn't start.")); }
            }, bg);
        } catch (Exception e) { fail("The camera couldn't start."); }
    }

    private void fitPreview(float ar) {
        if (tv == null) return;
        int sw = stage.getWidth(), sh = stage.getHeight();
        if (sw == 0 || sh == 0) { stage.post(() -> fitPreview(ar)); return; }
        int w, h;
        if ((float) sw / sh > ar) { h = sh; w = Math.round(sh * ar); } else { w = sw; h = Math.round(sw / ar); }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
        tv.setLayoutParams(lp);
    }

    private void startPreview(SurfaceTexture st) {
        try {
            final Surface ps = new Surface(st);
            final CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(ps);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            cam.createCaptureSession(Arrays.asList(ps, reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try { s.setRepeatingRequest(b.build(), null, bg); } catch (Exception e) { a.runOnUiThread(() -> fail("The preview couldn't start.")); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { a.runOnUiThread(() -> fail("The camera couldn't start.")); }
            }, bg);
            opening = false;
        } catch (Exception e) { a.runOnUiThread(() -> fail("The camera couldn't start.")); }
    }

    private void fail(String m) { closeCamera(); say(m); }

    private void closeCamera() {
        opening = false;
        try { if (session != null) session.close(); } catch (Exception ignored) { }
        try { if (cam != null) cam.close(); } catch (Exception ignored) { }
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        session = null; cam = null; reader = null;
        if (th != null) { th.quitSafely(); th = null; bg = null; }
        if (tv != null) { stage.removeView(tv); tv = null; }
        camOn = false;
        if (camBtn != null) camBtn.setText("Open camera");
        if (frame == null && empty != null) empty.setVisibility(View.VISIBLE);
    }

    /** Take one still, then identify it. */
    private void captureStill(final String question) {
        if (cam == null || session == null || reader == null) { toast("The camera isn't ready yet."); return; }
        try {
            reader.setOnImageAvailableListener(r -> {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img == null) return;
                    ByteBuffer buf = img.getPlanes()[0].getBuffer();
                    byte[] bytes = new byte[buf.remaining()];
                    buf.get(bytes);
                    img.close(); img = null;
                    final Bitmap bm = upright(bytes, decode(bytes, 1600));
                    a.runOnUiThread(() -> {
                        if (bm == null) { say("Couldn't read the photo."); return; }
                        frame = bm; crop = null; cropMode = false; if (cropBtn != null) cropBtn.setText("Crop"); pic.setImageBitmap(bm); pic.setVisibility(View.VISIBLE);
                        closeCamera();
                        empty.setVisibility(View.GONE);
                        identify(question);
                    });
                } catch (Exception e) { a.runOnUiThread(() -> say("Couldn't take the photo.")); }
                finally { if (img != null) img.close(); }
            }, bg);
            CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.JPEG_ORIENTATION, sensorOri);
            session.capture(b.build(), null, bg);
        } catch (CameraAccessException e) { say("Couldn't take the photo."); }
    }

    /** Decode JPEG bytes downsampled so the long side is at most `max`. */
    private static Bitmap decode(byte[] data, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2;
        o.inJustDecodeBounds = false; o.inSampleSize = s;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    /** Camera and gallery JPEGs carry their rotation in EXIF; BitmapFactory ignores it, so apply it here. */
    private static Bitmap upright(byte[] data, Bitmap bm) {
        if (bm == null) return null;
        int deg = 0;
        try (InputStream in = new java.io.ByteArrayInputStream(data)) {
            int o = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            deg = o == 6 ? 90 : o == 3 ? 180 : o == 8 ? 270 : 0;
        } catch (Exception ignored) { }
        if (deg == 0) return bm;
        Matrix m = new Matrix(); m.postRotate(deg);
        return Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
    }

    /* ───────────────────────── gallery ───────────────────────── */

    private void loadPhoto(final Uri uri) {
        async(() -> {
            byte[] data;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384]; int k;
                while ((k = in.read(buf)) > 0) { bo.write(buf, 0, k); if (bo.size() > 25_000_000) throw new Exception("That photo is too large."); }
                data = bo.toByteArray();
            }
            Bitmap bm = upright(data, decode(data, 1600));
            if (bm == null) throw new Exception("That file isn't a picture.");
            return bm;
        }, (bm, e) -> {
            if (e != null || bm == null) { say(msg(e)); return; }
            closeCamera();
            frame = bm; crop = null; cropMode = false; if (cropBtn != null) cropBtn.setText("Crop"); pic.setImageBitmap(bm); pic.setVisibility(View.VISIBLE); empty.setVisibility(View.GONE);
            identify(null);
        });
    }

    /* ───────────────────────── identify ───────────────────────── */

    private void onIdentify(String question) {
        if (busy) return;
        if (camOn) captureStill(question);
        else if (frame != null) identify(question);
        else toast("Open the camera or add a photo first.");
    }

    private void identify(final String question) {
        if (frame == null || busy) return;
        busy = true; last = null; selected = -1; localCode = null; localText = ""; overlay.invalidate();
        stopSpeech();
        say("Looking…");
        scanBar.setVisibility(View.VISIBLE);
        scanBar.animate().cancel();
        scanBar.setTranslationY(0);
        scanBar.animate().translationY(Math.max(0, stage.getHeight() - Ui.dp(3))).setDuration(1400).withEndAction(new Runnable() {
            @Override public void run() {
                if (!busy) return;
                boolean down = scanBar.getTranslationY() < 5;
                scanBar.animate().translationY(down ? Math.max(0, stage.getHeight() - Ui.dp(3)) : 0).setDuration(1400).withEndAction(this).start();
            }
        }).start();
        final int my = ++req;
        final Bitmap f = cropped();
        final float[] cr = crop == null ? null : crop.clone();
        final boolean plain = question == null && "identify".equals(mode);
        // On-device reading runs beside the model call and fills in when it finishes.
        async(() -> LensExtras.code(f), (cd, e) -> { if (my == req && cd != null) { localCode = cd; if (last != null) render(last); else if (busy) say("Found a " + cd[0].toLowerCase() + ": " + cd[1]); } });
        async(() -> LensExtras.ocr(c, f), (tx, e) -> { if (my == req && tx != null && !tx.isEmpty()) { localText = tx; if (last != null) render(last); } });
        if (plain) {
            final long hash = LensExtras.dhash(f);
            lastHash = hash;
            JSONObject hit = LensExtras.cacheGet(c, hash);
            if (hit != null) {
                busy = false; scanBar.animate().cancel(); scanBar.setVisibility(View.GONE);
                last = remap(hit, cr); cached = true; selected = pickSelected(last); render(last); overlay.invalidate();
                String sp = J.s(last, "spoken");
                if (talk && !sp.isEmpty()) speak(sp);
                return;
            }
        }
        cached = false;
        async(() -> {
            Bitmap send = f;
            int lg = Math.max(f.getWidth(), f.getHeight());
            if (lg > 1024) { float k = 1024f / lg; send = Bitmap.createScaledBitmap(f, Math.round(f.getWidth() * k), Math.round(f.getHeight() * k), true); }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            send.compress(Bitmap.CompressFormat.JPEG, 82, bo);
            JSONObject body = new JSONObject().put("image", "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
            if (question != null) body.put("ask", question);
            if (!"identify".equals(mode)) body.put("mode", mode).put("lang", java.util.Locale.getDefault().getDisplayLanguage(java.util.Locale.ENGLISH));
            // the model can take a while: allow two minutes (the shared helper's 30 s is too short)
            java.net.HttpURLConnection con = Http.open("POST", Api.SB + "/functions/v1/aura", Api.headers(true), body.toString(), 120000);
            try {
                int code = con.getResponseCode();
                InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream();
                JSONObject j = Api.parse(in == null ? "" : Http.readAll(in));
                String err = Api.errorOf(j);
                if (code >= 400 || err != null) throw new Exception(err != null ? err : "AURA is unavailable right now.");
                return j;
            } finally { con.disconnect(); }
        }, (j, e) -> {
            if (my != req) return;
            busy = false; scanBar.animate().cancel(); scanBar.setVisibility(View.GONE);
            if (e != null || j == null) { say(msg(e)); return; }
            if (plain) LensExtras.cachePut(c, lastHash, j);
            last = remap(j, cr); selected = pickSelected(last); render(last); overlay.invalidate();
            String sp = J.s(j, "spoken");
            if (talk && !sp.isEmpty()) speak(sp);
        });
    }

    private long lastHash;
    private boolean cached;

    /** The part of the picture to send: the crop if one is set, else everything. */
    private Bitmap cropped() {
        if (crop == null) return frame;
        int fw = frame.getWidth(), fh = frame.getHeight();
        int x = Math.max(0, Math.round(crop[0] * fw)), y = Math.max(0, Math.round(crop[1] * fh));
        int w = Math.max(1, Math.min(fw - x, Math.round(crop[2] * fw))), h = Math.max(1, Math.min(fh - y, Math.round(crop[3] * fh)));
        return Bitmap.createBitmap(frame, x, y, w, h);
    }

    /** Model boxes are relative to what was sent; move them back onto the full picture. */
    private static JSONObject remap(JSONObject j, float[] cr) {
        if (cr == null) return j;
        JSONArray objs = j.optJSONArray("objects");
        for (int i = 0; objs != null && i < objs.length(); i++) {
            JSONObject o = objs.optJSONObject(i); JSONArray b = o == null ? null : o.optJSONArray("box");
            if (b == null || b.length() < 4) continue;
            try {
                JSONArray nb = new JSONArray();
                nb.put(cr[0] + b.optDouble(0) * cr[2]).put(cr[1] + b.optDouble(1) * cr[3]).put(b.optDouble(2) * cr[2]).put(b.optDouble(3) * cr[3]);
                o.put("box", nb);
            } catch (Exception ignored) { /* keep the original box */ }
        }
        return j;
    }

    private static int pickSelected(JSONObject j) {
        JSONArray o = j.optJSONArray("objects");
        return o != null && o.length() > 0 ? 0 : -1;
    }

    /* ───────────────────────── results ───────────────────────── */

    private void render(JSONObject j) {
        results.removeAllViews();
        LinearLayout card = Ui.card(c);
        card.addView(Ui.text(c, J.s(j, "title", "Unknown"), 20, Ui.TXT, true));

        LinearLayout chips = Ui.hbox(c);
        chips.addView(smallChip(J.s(j, "kind", "other")));
        chips.addView(smallChip(Math.round(j.optDouble("confidence", 0) * 100) + "% sure"));
        String bs = J.s(j, "brand_or_species");
        if (!bs.isEmpty()) chips.addView(smallChip(bs));
        JSONArray at = j.optJSONArray("visual_attributes");
        for (int i = 0; at != null && i < at.length() && i < 4; i++) chips.addView(smallChip(at.optString(i)));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(chips);
        card.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 8));

        String tr = J.s(j, "translation");
        if (!tr.isEmpty()) { card.addView(Ui.label(c, J.s(j, "source_language", "Translation"))); card.addView(Ui.text(c, tr, 16, Ui.TXT, false), Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8)); }
        String an = J.s(j, "answer");
        if (!an.isEmpty()) { card.addView(Ui.label(c, "Answer")); card.addView(Ui.text(c, an, 20, Ui.TXT, true), Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8)); }
        JSONArray stp = j.optJSONArray("steps");
        for (int i = 0; stp != null && i < stp.length(); i++) card.addView(Ui.text(c, (i + 1) + ". " + stp.optString(i), 14, Ui.TXT, false), Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 4));
        String sum = J.s(j, "summary");
        if (!sum.isEmpty()) { TextView t = Ui.text(c, sum, 15, Ui.TXT, false); t.setLineSpacing(0, 1.15f); card.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8)); }

        JSONArray objs = j.optJSONArray("objects");
        if (objs != null && objs.length() > 1) {
            card.addView(Ui.label(c, "In the frame"));
            LinearLayout row = Ui.hbox(c);
            final List<TextView> cs = new ArrayList<>();
            for (int i = 0; i < objs.length(); i++) {
                final int idx = i;
                final TextView ch = Ui.chip(c, objs.optJSONObject(i).optString("label"), i == selected);
                cs.add(ch);
                ch.setOnClickListener(v -> { selected = idx; overlay.invalidate(); for (int k = 0; k < cs.size(); k++) { TextView o = cs.get(k); boolean on = k == idx; o.setTextColor(on ? 0xFFFFFFFF : Ui.TXT); o.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE))); } });
                row.addView(ch);
            }
            android.widget.HorizontalScrollView h2 = new android.widget.HorizontalScrollView(c);
            h2.setHorizontalScrollBarEnabled(false); h2.addView(row);
            card.addView(h2, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));
        }

        final List<String> qs = new ArrayList<>();
        JSONArray qa = j.optJSONArray("queries");
        for (int i = 0; qa != null && i < qa.length(); i++) if (!qa.optString(i).isEmpty()) qs.add(qa.optString(i));
        if (qs.isEmpty()) qs.add(J.s(j, "title"));
        card.addView(Ui.label(c, "Search"));
        for (final String q : qs) {
            TextView b = Ui.button(c, q, 1);
            b.setOnClickListener(v -> goSearch(q, "web"));
            card.addView(b);
        }
        TextView im = Ui.button(c, "Find images of “" + qs.get(0) + "”", 1);
        im.setOnClickListener(v -> goSearch(qs.get(0), "images"));
        card.addView(im);
        TextView shop = Ui.button(c, "Shop for it", 1);
        shop.setOnClickListener(v -> goSearch(qs.get(0), "shopping"));
        card.addView(shop);

        if (localCode != null) {
            card.addView(Ui.label(c, localCode[0]));
            TextView cv = Ui.text(c, localCode[1], 14, Ui.TXT, false);
            cv.setTextIsSelectable(true);
            card.addView(cv, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
            final String val = localCode[1];
            if (val.matches("(?i)^https?://.*")) {
                TextView open = Ui.button(c, "Open link", 0);
                open.setOnClickListener(v -> { try { Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse(val)); in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(in); } catch (Exception ex) { toast("Couldn't open that link."); } });
                card.addView(open, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
            }
            TextView sc = Ui.button(c, "Search this code", 1);
            sc.setOnClickListener(v -> goSearch(val, "web"));
            card.addView(sc, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        }

        String text = J.s(j, "text");
        if (text.isEmpty()) text = localText;
        if (!text.isEmpty()) {
            card.addView(Ui.label(c, "Text in the picture"));
            TextView t = Ui.text(c, text, 14, Ui.TXT, false);
            t.setTextIsSelectable(true);
            card.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
            TextView copy = Ui.button(c, "Copy text", 1);
            final String tx = text;
            copy.setOnClickListener(v -> { TranslatorScreen.copyText(c, tx); toast("Copied"); });
            card.addView(copy);
        }

        String place = J.s(j, "place");
        if (!place.isEmpty()) {
            card.addView(Ui.label(c, "Place"));
            final TextView pt = Ui.text(c, place + "\nLooking it up on OpenStreetMap…", 14, Ui.TXT, false);
            card.addView(pt, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
            lookupPlace(place, pt);
        }
        // dining and shopping "near me"
        String kind = J.s(j, "kind"), ttl = J.s(j, "title");
        if (!ttl.isEmpty() && ("food".equals(kind) || "product".equals(kind) || !place.isEmpty())) {
            final String nq = "food".equals(kind) ? "restaurants serving " + ttl + " near me" : !place.isEmpty() ? place + " near me" : "buy " + ttl + " near me";
            TextView near = Ui.button(c, "food".equals(kind) ? "Restaurants near me" : !place.isEmpty() ? "More like this nearby" : "Stores near me", 1);
            near.setOnClickListener(v -> goSearch(nq, "web"));
            card.addView(near, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 4, 0, 0));
        }
        if (cached) card.addView(Ui.text(c, "Saved result, no new lookup.", 12, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 0));
        results.addView(card);
    }

    private TextView smallChip(String s) {
        TextView t = Ui.text(c, s, 12, Ui.TXT, false);
        t.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(4));
        t.setBackground(Ui.shape(Ui.CARD, 20, Ui.LINE));
        t.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 6, 0));
        return t;
    }

    private void goSearch(String q, String tab) {
        SearchScreen.pendingQuery = q;
        SearchScreen.pendingTab = tab;
        a.selectTab(1);
    }

    /** Photon (OpenStreetMap data, no Google) turns the place name into an address. */
    private void lookupPlace(final String name, final TextView out) {
        async(() -> {
            Http.Resp r = Http.request("GET", "https://photon.komoot.io/api/?limit=1&lang=en&q=" + J.enc(name), null, null);
            JSONObject root = new JSONObject(r.body);
            JSONArray feats = root.optJSONArray("features");
            if (feats == null || feats.length() == 0) return "";
            JSONObject p = feats.getJSONObject(0).optJSONObject("properties");
            if (p == null) return "";
            String street = (J.s(p, "housenumber") + " " + J.s(p, "street")).trim();
            String[] parts = {J.s(p, "name"), street, Auth.firstNonEmpty(J.s(p, "city"), J.s(p, "town"), J.s(p, "village")), J.s(p, "state"), J.s(p, "country")};
            StringBuilder sb = new StringBuilder();
            for (String s : parts) if (!s.isEmpty() && sb.indexOf(s) < 0) sb.append(sb.length() > 0 ? ", " : "").append(s);
            return sb.toString();
        }, (s, e) -> out.setText(name + (s == null || s.isEmpty() ? "\nNot found on the map." : "\n" + s)));
    }

    /* ───────────────────────── speech ───────────────────────── */

    private void stopSpeech() {
        speechReq++;
        if (player != null) { try { player.stop(); } catch (Exception ignored) { } try { player.release(); } catch (Exception ignored) { } player = null; }
        if (audioFile != null) { audioFile.delete(); audioFile = null; }
        if (tts != null) { try { tts.stop(); } catch (Exception ignored) { } }
    }

    /** Cartesia voice through `aura-tts`; the phone's own voice if that fails. */
    private void speak(final String text) {
        final int my = ++speechReq;
        async(() -> {
            JSONObject body = new JSONObject().put("text", text);
            Http.Bin b = Http.binary("POST", Api.SB + "/functions/v1/aura-tts", Api.headers(true), body.toString());
            if (b.code >= 400 || b.data.length == 0) throw new Exception("voice");
            java.io.File f = new java.io.File(c.getCacheDir(), "aura-" + System.nanoTime() + ".mp3");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(b.data); }
            return f;
        }, (f, e) -> {
            if (my != speechReq) { if (f != null) f.delete(); return; }
            if (e != null || f == null) { speakWithPhone(text); return; }
            try {
                audioFile = f;
                player = new android.media.MediaPlayer();
                player.setDataSource(f.getAbsolutePath());
                player.setOnCompletionListener(mp -> { try { mp.release(); } catch (Exception ignored) { } if (player == mp) player = null; if (audioFile != null) { audioFile.delete(); audioFile = null; } });
                player.setOnErrorListener((mp, w, x) -> { speakWithPhone(text); return true; });
                player.setOnPreparedListener(android.media.MediaPlayer::start);
                player.prepareAsync();
            } catch (Exception ex) { speakWithPhone(text); }
        });
    }

    private void speakWithPhone(final String text) {
        if (tts == null) {
            tts = new android.speech.tts.TextToSpeech(c.getApplicationContext(), status -> {
                ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS;
                if (ttsReady) speakWithPhone(text);
            });
            return;
        }
        if (ttsReady) tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "aura");
    }
}
