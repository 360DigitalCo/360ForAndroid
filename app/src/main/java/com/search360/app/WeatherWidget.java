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

/** Current weather for the place chosen in the app; refreshes about every 30 minutes. */
public class WeatherWidget extends AppWidgetProvider {
    @Override public void onUpdate(final Context c, final AppWidgetManager m, final int[] ids) {
        final PendingResult pr = goAsync();
        new Thread(() -> {
            String temp = "--", desc = "Open Weather to set a place", place = "";
            try {
                SharedPreferences sp = c.getSharedPreferences("360", Context.MODE_PRIVATE);
                String la = sp.getString("wx_lat", null), lo = sp.getString("wx_lon", null);
                if (la != null && lo != null) {
                    place = sp.getString("wx_name", sp.getString("wx_devname", ""));
                    String u = sp.getString("unit", Locale.getDefault().getCountry().equals("US") ? "F" : "C");
                    Http.Resp r = Http.request("GET", "https://api.open-meteo.com/v1/forecast?latitude=" + la + "&longitude=" + lo
                        + "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto", null, null);
                    if (r.code == 200) {
                        JSONObject j = new JSONObject(r.body), cur = j.getJSONObject("current"), dy = j.optJSONObject("daily");
                        temp = Math.round(Weather.conv(cur.getDouble("temperature_2m"), u)) + "\u00B0";
                        desc = Weather.descFor(cur.optInt("weather_code"));
                        if (dy != null) desc += "  \u00B7  H " + Math.round(Weather.conv(dy.getJSONArray("temperature_2m_max").getDouble(0), u)) + "\u00B0  L " + Math.round(Weather.conv(dy.getJSONArray("temperature_2m_min").getDouble(0), u)) + "\u00B0";
                    } else desc = "Weather unavailable";
                }
            } catch (Exception e) { desc = "Weather unavailable"; }
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_weather);
            v.setTextViewText(R.id.ww_temp, temp);
            v.setTextViewText(R.id.ww_desc, desc);
            v.setTextViewText(R.id.ww_place, place == null ? "" : place);
            v.setOnClickPendingIntent(R.id.ww_root, AppWidgets.open(c, "tool", 0, 41));
            for (int id : ids) m.updateAppWidget(id, v);
            pr.finish();
        }, "weather-widget").start();
    }
}
