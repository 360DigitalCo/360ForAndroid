package com.search360.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * In-app updates. Checks version.json on the "latest" GitHub release (published by the build workflow), downloads the APK and
 * hands it to Android's installer. Android never lets an app silently replace itself, so the person confirms once on the
 * system sheet. An update only installs over the current app when both are signed with the same key.
 */
final class Updater {
    private Updater() {}

    static final String BASE = "https://github.com/360DigitalCo/360forandroid/releases/download/latest/";
    static final String INFO_URL = BASE + "version.json";
    static final String ACTION = "com.search360.app.INSTALL_RESULT";

    static final class Info { int code; String name = "", apk = BASE + "360.apk", notes = ""; }

    interface Progress { void update(String message, boolean busy); }

    /** Set by whichever screen is showing install status; called on the main thread when Android reports a failure. */
    static volatile Progress resultSink;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    static int currentCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    /** Blocking; run off the main thread. */
    static Info fetch() throws Exception {
        Http.Resp r = Http.request("GET", INFO_URL + "?t=" + System.currentTimeMillis(), null, null);
        if (r.code != 200) throw new Exception(r.code == 404 ? "No update has been published yet." : "Couldn't check for updates (" + r.code + ").");
        JSONObject j = new JSONObject(r.body);
        Info i = new Info();
        i.code = j.optInt("versionCode", 0);
        i.name = j.optString("versionName", "");
        i.apk = j.optString("apk", i.apk);
        i.notes = j.optString("notes", "");
        if (i.code <= 0) throw new Exception("The update information was unreadable.");
        return i;
    }

    /** Downloads to the app's cache, following GitHub's redirect to its file host. Blocking. */
    static File download(Context c, Info info, Progress p) throws Exception {
        File dir = new File(c.getCacheDir(), "updates");
        dir.mkdirs();
        File out = new File(dir, "360.apk"), tmp = new File(dir, "360.apk.part");
        String url = info.apk;
        HttpURLConnection con = null;
        for (int hop = 0; hop < 6; hop++) {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(20000); con.setReadTimeout(60000);
            con.setRequestProperty("Accept", "application/octet-stream");
            int code = con.getResponseCode();
            if (code >= 300 && code < 400) { url = new URL(new URL(url), con.getHeaderField("Location")).toString(); con.disconnect(); continue; }
            if (code != 200) { con.disconnect(); throw new Exception("The download failed (" + code + ")."); }
            break;
        }
        if (con == null) throw new Exception("The download failed.");
        long total = con.getContentLengthLong(), got = 0; int lastPct = -1;
        try (InputStream in = con.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
            byte[] buf = new byte[32768]; int n;
            while ((n = in.read(buf)) > 0) {
                fo.write(buf, 0, n); got += n;
                if (total > 0) { final int pct = (int) (got * 100 / total); if (pct != lastPct) { lastPct = pct; post(p, "Downloading… " + pct + "%", true); } }
            }
        } finally { con.disconnect(); }
        if (tmp.length() < 100_000) throw new Exception("The download was incomplete.");
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) throw new Exception("Couldn't save the download.");
        return out;
    }

    private static void post(final Progress p, final String m, final boolean busy) { if (p != null) UI.post(() -> p.update(m, busy)); }

    /** True when Android lets this app start installs; otherwise opens the setting that allows it. */
    static boolean mayInstall(Activity a) {
        if (Build.VERSION.SDK_INT < 26 || a.getPackageManager().canRequestPackageInstalls()) return true;
        try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) { /* no such screen */ }
        return false;
    }

    /** Streams the APK into a PackageInstaller session. Android then shows its own "Update" confirmation. */
    static void install(Context c, File apk) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("360.apk", 0, apk.length())) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(c, UpdateReceiver.class).setAction(ACTION).setPackage(c.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, id, i, flags).getIntentSender());
        } catch (Exception e) { s.abandon(); throw e; }
        finally { s.close(); }
    }

    /** Download, then install. Reports progress and errors through p; the system sheet takes over from there. */
    static void downloadAndInstall(final Activity a, final Info info, final Progress p) {
        if (!mayInstall(a)) { post(p, "Allow 360 to install apps in the screen that just opened, then tap Update again.", false); return; }
        post(p, "Downloading…", true);
        Http.async(() -> download(a, info, p), (file, e) -> {
            if (e != null || file == null) { if (p != null) p.update(e == null || e.getMessage() == null ? "The download failed." : e.getMessage(), false); return; }
            try { install(a, file); if (p != null) p.update("Almost done. Confirm the update on the Android screen.", true); }
            catch (Exception ex) { if (p != null) p.update("Couldn't start the install: " + (ex.getMessage() == null ? "unknown error" : ex.getMessage()), false); }
        });
    }

    /** What to tell the person when Android refuses the update because the signatures differ. */
    static final String SIGNATURE_HELP = "This copy of 360 was signed with a different key than the new build, so Android won't update it in place. "
        + "This only happens once. Uninstall 360, install the new APK, and updates will work from then on.";

    static void openApkDownload(Context c) {
        try { c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(BASE + "360.apk")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { /* no browser */ }
    }

    static void uninstallSelf(Context c) {
        try { c.startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { /* ignore */ }
    }

    /** On launch: at most every 12 hours, offer a newer build if there is one. Never blocks the UI. */
    static void promptIfNewer(final Activity a) {
        long last = 0; try { last = Long.parseLong(Store.get("upd_last", "0")); } catch (Exception ignored) { /* first run */ }
        if (System.currentTimeMillis() - last < 12L * 3600_000L) return;
        Store.put("upd_last", String.valueOf(System.currentTimeMillis()));
        Http.async(Updater::fetch, (info, e) -> {
            if (e != null || info == null || a.isFinishing() || info.code <= currentCode(a)) return;
            if (String.valueOf(info.code).equals(Store.get("upd_skip", ""))) return;
            new Popup.Builder(a).setTitle("Update available")
                .setMessage("360 " + info.name + " is ready." + (info.notes.isEmpty() ? "" : "\n\n" + info.notes))
                .setNegativeButton("Later", (d, w) -> Store.put("upd_skip", String.valueOf(info.code)))
                .setPositiveButton("Update", (d, w) -> downloadAndInstall(a, info, (m, busy) -> android.widget.Toast.makeText(a, m, android.widget.Toast.LENGTH_SHORT).show()))
                .show();
        });
    }
}
