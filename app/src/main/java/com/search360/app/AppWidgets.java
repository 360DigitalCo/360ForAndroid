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

/** Shared helpers for the 360 home-screen widgets. */
final class AppWidgets {
    private AppWidgets() {}

    /** A tap that opens 360 on a tab ("search") or a tool (Tiles index) through MainActivity.handleIntent. */
    static PendingIntent open(Context c, String what, int tool, int code) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra("open", what);
        if (tool >= 0) i.putExtra("tool", tool);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
