package com.search360.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Gets the result of a PackageInstaller session: opens Android's confirm sheet, or explains a failure. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(final Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); try { c.startActivity(confirm); } catch (Exception ignored) { /* nothing to show */ } }
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) return;   // the app is replaced and restarted by Android
        final boolean signature = status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE || status == PackageInstaller.STATUS_FAILURE_CONFLICT;
        final String detail = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        final String msg = signature ? Updater.SIGNATURE_HELP : status == PackageInstaller.STATUS_FAILURE_ABORTED ? "The update was cancelled." : "The update failed" + (detail == null ? "." : ": " + detail);
        new Handler(Looper.getMainLooper()).post(() -> {
            Updater.Progress p = Updater.resultSink;
            if (p != null) p.update(msg, false); else Toast.makeText(c, msg, Toast.LENGTH_LONG).show();
            Store.put("upd_signature", signature ? "1" : "0");
        });
    }
}
