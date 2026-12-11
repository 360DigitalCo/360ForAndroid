package com.search360.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Current weather and a three-day outlook for the place chosen in the app. Refreshes about every 30 minutes, or on tap of the refresh icon. */
public class WeatherWidget extends AppWidgetProvider {
    private static final int[] DAY_L = {R.id.d1l, R.id.d2l, R.id.d3l}, DAY_I = {R.id.d1i, R.id.d2i, R.id.d3i}, DAY_T = {R.id.d1t, R.id.d2t, R.id.d3t};

    @Override public void onUpdate(final Context c, final AppWidgetManager m, final int[] ids) {
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { for (int id : ids) m.updateAppWidget(id, build(c, m, id)); }
            catch (Throwable t) { /* keep the previous widget on screen */ }
            finally { pr.finish(); }
        }, "weather-widget").start();
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { onUpdate(c, m, new int[]{id}); }

    private static int icon(int code) {
        if (code == 0 || code == 1) return R.drawable.w_sun;
        if (code >= 95) return R.drawable.w_bolt;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return R.drawable.w_snow;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) return R.drawable.w_rain;
        return R.drawable.w_cloud;
    }

    private static RemoteViews build(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_weather);
        v.setOnClickPendingIntent(R.id.ww_root, AppWidgets.open(c, "tool", 0, 41));
        Intent re = new Intent(c, WeatherWidget.class).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[]{id});
        v.setOnClickPendingIntent(R.id.ww_refresh, PendingIntent.getBroadcast(c, 42 + id, re, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // hide the outlook row when the widget is short
        Bundle o = m.getAppWidgetOptions(id);
        boolean tall = o == null || o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160) >= 130;
        v.setViewVisibility(R.id.ww_days, tall ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.ww_time, tall ? View.VISIBLE : View.GONE);

        SharedPreferences sp = c.getSharedPreferences("360", Context.MODE_PRIVATE);
        String la = sp.getString("wx_lat", null), lo = sp.getString("wx_lon", null);
        if (la == null || lo == null) {
            v.setTextViewText(R.id.ww_place, "");
            v.setTextViewText(R.id.ww_temp, "--");
            v.setTextViewText(R.id.ww_desc, "No place yet");
            v.setTextViewText(R.id.ww_sub, "Tap to open Weather and pick one");
            v.setViewVisibility(R.id.ww_days, View.GONE);
            return v;
        }
        String place = sp.getString("wx_name", sp.getString("wx_devname", ""));
        String u = sp.getString("unit", Locale.getDefault().getCountry().equals("US") ? "F" : "C");
        v.setTextViewText(R.id.ww_place, place == null ? "" : place);
        try {
            Http.Resp r = Http.request("GET", "https://api.open-meteo.com/v1/forecast?latitude=" + la + "&longitude=" + lo
                + "&current=temperature_2m,apparent_temperature,weather_code&daily=temperature_2m_max,temperature_2m_min,weather_code&forecast_days=4&timezone=auto", null, null);
            if (r.code != 200) throw new Exception("http " + r.code);
            JSONObject j = new JSONObject(r.body), cur = j.getJSONObject("current"), dy = j.getJSONObject("daily");
            int code = cur.optInt("weather_code");
            v.setTextViewText(R.id.ww_temp, Math.round(Weather.conv(cur.getDouble("temperature_2m"), u)) + "\u00B0");
            v.setTextViewText(R.id.ww_desc, Weather.descFor(code));
            v.setImageViewResource(R.id.ww_icon, icon(code));
            JSONArray hi = dy.getJSONArray("temperature_2m_max"), lw = dy.getJSONArray("temperature_2m_min"), cd = dy.getJSONArray("weather_code"), tm = dy.getJSONArray("time");
            v.setTextViewText(R.id.ww_sub, "Feels " + Math.round(Weather.conv(cur.optDouble("apparent_temperature"), u)) + "\u00B0  \u00B7  H " + Math.round(Weather.conv(hi.getDouble(0), u)) + "\u00B0  L " + Math.round(Weather.conv(lw.getDouble(0), u)) + "\u00B0");
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US), out = new SimpleDateFormat("EEE", Locale.getDefault());
            for (int i = 1; i <= 3 && i < tm.length(); i++) {
                String lab; try { lab = out.format(in.parse(tm.getString(i))); } catch (Exception e) { lab = ""; }
                v.setTextViewText(DAY_L[i - 1], lab);
                v.setImageViewResource(DAY_I[i - 1], icon(cd.optInt(i)));
                v.setTextViewText(DAY_T[i - 1], Math.round(Weather.conv(hi.getDouble(i), u)) + "\u00B0 / " + Math.round(Weather.conv(lw.getDouble(i), u)) + "\u00B0");
            }
            v.setTextViewText(R.id.ww_time, "Updated " + new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()));
        } catch (Exception e) {
            v.setTextViewText(R.id.ww_desc, "Weather unavailable");
            v.setTextViewText(R.id.ww_sub, "Tap refresh to try again");
            v.setViewVisibility(R.id.ww_days, View.GONE);
        }
        return v;
    }
}
