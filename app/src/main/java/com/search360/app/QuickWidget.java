package com.search360.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.Locale;

/** One-tap shortcuts to the tools people use most. */
public class QuickWidget extends AppWidgetProvider {
    // label view id, Tiles index (-1 search tab, -2 AURA)
    private static final int[][] SLOTS = {
        {R.id.q1, -1}, {R.id.q2, -2}, {R.id.q3, 0}, {R.id.q4, 6},
        {R.id.q5, 10}, {R.id.q6, 8}, {R.id.q7, 4}, {R.id.q8, 13},
    };
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_quick);
        for (int i = 0; i < SLOTS.length; i++) {
            int t = SLOTS[i][1];
            v.setOnClickPendingIntent(SLOTS[i][0], t == -1 ? AppWidgets.open(c, "search", -1, 30 + i) : t == -2 ? AppWidgets.open(c, "aura", -1, 30 + i) : AppWidgets.open(c, "tool", t, 30 + i));
        }
        for (int id : ids) m.updateAppWidget(id, v);
    }
}
