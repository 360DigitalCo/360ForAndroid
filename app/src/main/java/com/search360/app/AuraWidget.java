package com.search360.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen widget: Scan, Translate, Homework and Shop buttons that open AURA in that mode. */
public class AuraWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_aura);
        v.setOnClickPendingIntent(R.id.w_scan, pi(c, "identify", 1));
        v.setOnClickPendingIntent(R.id.w_translate, pi(c, "translate", 2));
        v.setOnClickPendingIntent(R.id.w_homework, pi(c, "homework", 3));
        v.setOnClickPendingIntent(R.id.w_shop, pi(c, "shopping", 4));
        for (int id : ids) mgr.updateAppWidget(id, v);
    }

    private static PendingIntent pi(Context c, String mode, int code) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra("open", "aura").putExtra("mode", mode);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
