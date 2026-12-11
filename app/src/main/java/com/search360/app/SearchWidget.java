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

/** A search bar on the home screen: tap to search with 360. */
public class SearchWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_search);
        v.setOnClickPendingIntent(R.id.ws_bar, AppWidgets.open(c, "search", -1, 21));
        v.setOnClickPendingIntent(R.id.ws_lens, AppWidgets.open(c, "aura", -1, 22));
        for (int id : ids) m.updateAppWidget(id, v);
    }
}
