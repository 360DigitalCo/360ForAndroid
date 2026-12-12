package com.search360.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Size;
import android.view.Surface;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * One still from the back camera (front if the phone has none) with no preview window: open, let exposure settle for a moment, take a JPEG, close.
 * Used by the assistant popup, which has nowhere to put a live preview.
 */
final class AuraCam {
    interface Done { void done(Bitmap bm, String error); }

    private final Context c;
    private final Done cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler bg;
    private CameraDevice cam;
    private CameraCaptureSession session;
    private ImageReader jpeg, warm;
    private boolean finished;

    private AuraCam(Context c, Done cb) { this.c = c; this.cb = cb; }

    static AuraCam capture(Context c, Done cb) { AuraCam a = new AuraCam(c, cb); a.start(); return a; }

    void cancel() { finished = true; closeAll(); }

    private void fail(String m) { if (finished) return; finished = true; closeAll(); ui.post(() -> cb.done(null, m)); }

    private void start() {
        thread = new HandlerThread("aura-cam"); thread.start();
        bg = new Handler(thread.getLooper());
        // a hard stop so a stuck camera never leaves the popup waiting
        bg.postDelayed(() -> fail("The camera didn't respond. Try again."), 8000);
        try {
            final CameraManager m = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            String id = null, frontId = null;
            for (String s : m.getCameraIdList()) {
                Integer f = m.getCameraCharacteristics(s).get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraCharacteristics.LENS_FACING_BACK && id == null) id = s;
                else if (f != null && f == CameraCharacteristics.LENS_FACING_FRONT && frontId == null) frontId = s;
            }
            if (id == null) id = frontId;
            if (id == null) { fail("This phone has no camera."); return; }
            final CameraCharacteristics ch = m.getCameraCharacteristics(id);
            final int sensorOri = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) == null ? 90 : ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) { fail("The camera isn't available."); return; }
            Size js = pick(map.getOutputSizes(ImageFormat.JPEG), 1280);
            Size ws = pick(map.getOutputSizes(ImageFormat.YUV_420_888), 480);
            jpeg = ImageReader.newInstance(js.getWidth(), js.getHeight(), ImageFormat.JPEG, 1);
            warm = ImageReader.newInstance(ws.getWidth(), ws.getHeight(), ImageFormat.YUV_420_888, 2);
            warm.setOnImageAvailableListener(r -> { Image i = r.acquireLatestImage(); if (i != null) i.close(); }, bg);
            jpeg.setOnImageAvailableListener(r -> {
                Image i = r.acquireLatestImage();
                if (i == null || finished) { if (i != null) i.close(); return; }
                ByteBuffer b = i.getPlanes()[0].getBuffer(); byte[] bytes = new byte[b.remaining()]; b.get(bytes); i.close();
                Bitmap bm = decode(bytes);
                if (finished) return;
                finished = true; closeAll();
                ui.post(() -> cb.done(bm, bm == null ? "Couldn't read the photo." : null));
            }, bg);
            m.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { cam = d; if (finished) { closeAll(); return; } startSession(sensorOri); }
                @Override public void onDisconnected(CameraDevice d) { fail("The camera was taken by another app."); }
                @Override public void onError(CameraDevice d, int e) { fail("The camera couldn't start."); }
            }, bg);
        } catch (SecurityException e) { fail("Allow the camera for 360 in Settings."); }
        catch (CameraAccessException e) { fail("The camera is busy right now."); }
        catch (Exception e) { fail("The camera couldn't start."); }
    }

    private void startSession(final int sensorOri) {
        try {
            cam.createCaptureSession(Arrays.asList(warm.getSurface(), jpeg.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (finished) { closeAll(); return; }
                    session = s;
                    try {
                        CaptureRequest.Builder w = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        w.addTarget(warm.getSurface());
                        w.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        s.setRepeatingRequest(w.build(), null, bg);
                        // give auto-exposure about a second, then take the picture
                        bg.postDelayed(() -> {
                            if (finished || session == null) return;
                            try {
                                CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                b.addTarget(jpeg.getSurface());
                                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                b.set(CaptureRequest.JPEG_ORIENTATION, sensorOri);
                                s.capture(b.build(), null, bg);
                            } catch (Exception e) { fail("The camera couldn't take the photo."); }
                        }, 1300);
                    } catch (Exception e) { fail("The camera couldn't start."); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { fail("The camera couldn't start."); }
            }, bg);
        } catch (Exception e) { fail("The camera couldn't start."); }
    }

    private static Size pick(Size[] sizes, int target) {
        if (sizes == null || sizes.length == 0) return new Size(640, 480);
        Size best = sizes[0];
        long bd = Long.MAX_VALUE;
        for (Size s : sizes) {
            long d = Math.abs((long) Math.max(s.getWidth(), s.getHeight()) - target);
            if (d < bd) { bd = d; best = s; }
        }
        return best;
    }

    private static Bitmap decode(byte[] data) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int k = 1; while (Math.max(o.outWidth, o.outHeight) / k > 2400) k *= 2;
            o.inJustDecodeBounds = false; o.inSampleSize = k;
            Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (bm == null) return null;
            int deg = 0;
            try (InputStream in = new ByteArrayInputStream(data)) {
                int ori = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                deg = ori == 6 ? 90 : ori == 3 ? 180 : ori == 8 ? 270 : 0;
            } catch (Exception ignored) { /* no EXIF */ }
            if (deg == 0) return bm;
            Matrix mx = new Matrix(); mx.postRotate(deg);
            return Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), mx, true);
        } catch (Throwable t) { return null; }
    }

    private void closeAll() {
        try { if (session != null) session.close(); } catch (Exception ignored) { /* ignore */ }
        try { if (cam != null) cam.close(); } catch (Exception ignored) { /* ignore */ }
        try { if (jpeg != null) jpeg.close(); } catch (Exception ignored) { /* ignore */ }
        try { if (warm != null) warm.close(); } catch (Exception ignored) { /* ignore */ }
        session = null; cam = null; jpeg = null; warm = null;
        if (thread != null) { thread.quitSafely(); thread = null; }
    }
}
