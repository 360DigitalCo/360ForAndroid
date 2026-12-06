package com.search360.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

/**
 * Remembers how the app last died, so a crash can be reported without a computer. A Java crash is written to a file
 * as it happens; on Android 11+ a native crash (a library crashing inside WebRTC, say) is read back from the system's
 * exit history. The next time the app opens it shows the text in a dialog with a Copy button.
 */
final class CrashLog {
    private static boolean installed;

    private CrashLog() { }

    private static File file(Context c) { return new File(c.getFilesDir(), "last-crash.txt"); }

    static synchronized void install(Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("Time: " + new java.util.Date());
                    pw.println("Thread: " + t.getName());
                    pw.println("Device: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
                    pw.println();
                    e.printStackTrace(pw);
                    pw.flush();
                    FileOutputStream o = new FileOutputStream(file(app));
                    try { o.write(sw.toString().getBytes("UTF-8")); } finally { o.close(); }
                } catch (Throwable ignored) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    /** The text about the last crash, once, or null when there was none. */
    static String take(Context c) {
        try {
            File f = file(c);
            if (f.exists()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                FileInputStream in = new FileInputStream(f);
                try { byte[] buf = new byte[4096]; int n; while ((n = in.read(buf)) > 0) out.write(buf, 0, n); } finally { in.close(); }
                f.delete();
                String s = out.toString("UTF-8");
                return s.length() > 12000 ? s.substring(0, 12000) : s;
            }
        } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                List<ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 1);
                SharedPreferences sp = c.getSharedPreferences("crashlog", Context.MODE_PRIVATE);
                if (!l.isEmpty()) {
                    ApplicationExitInfo i = l.get(0);
                    if (i.getTimestamp() > sp.getLong("seen", 0) && i.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                        sp.edit().putLong("seen", i.getTimestamp()).apply();
                        return "Native crash (the app was killed by a signal inside a library, not by a Java exception).\n"
                            + "Time: " + new java.util.Date(i.getTimestamp()) + "\n"
                            + "Description: " + i.getDescription() + "\n"
                            + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
                    }
                }
            } catch (Exception ignored) { }
        }
        return null;
    }

    static void showIfAny(final Activity a) {
        if (a.isFinishing()) return;
        final String s = take(a);
        if (s == null) return;
        float d = a.getResources().getDisplayMetrics().density;
        TextView tv = new TextView(a);
        tv.setText(s);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (8 * d));
        ScrollView sv = new ScrollView(a);
        sv.addView(tv);
        new AlertDialog.Builder(a)
            .setTitle("The app crashed last time")
            .setView(sv)
            .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("crash", s));
                }
            })
            .setNegativeButton("Close", null)
            .show();
    }
}
