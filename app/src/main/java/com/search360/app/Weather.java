package com.search360.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/* ═════════════════════════ Weather data ═════════════════════════ */
final class Weather {
    static final class Day { String label; int code; double hi, lo; }
    static final class Data {
        /** The Open-Meteo answer, always in metric (C, km/h, mm, hPa); the screen converts when it draws. */
        JSONObject raw;
        double lat, lon;
        double temp, feels, wind; int code, humidity;
        String unit, windUnit, desc, place;
        List<Day> days = new ArrayList<>();
    }

    static String unit() { return Store.get("unit", Locale.getDefault().getCountry().equals("US") ? "F" : "C"); }
    static double conv(double c, String u) { return u.equals("F") ? c * 9 / 5 + 32 : c; }

    static String iconFor(int c) {
        if (c == 0) return "sun";
        if (c <= 3) return "cloud";
        if (c == 45 || c == 48) return "fog";
        if ((c >= 51 && c <= 67) || (c >= 80 && c <= 82)) return "rain";
        if ((c >= 71 && c <= 77) || c == 85 || c == 86) return "snow";
        if (c >= 95) return "storm";
        return "cloud";
    }
    /** The website's WMO descriptions. */
    static String descFor(int c) {
        switch (c) {
            case 0: return "Clear sky"; case 1: return "Mainly clear"; case 2: return "Partly cloudy"; case 3: return "Overcast";
            case 45: return "Foggy"; case 48: return "Icy fog";
            case 51: return "Light drizzle"; case 53: return "Drizzle"; case 55: return "Heavy drizzle";
            case 61: return "Light rain"; case 63: return "Rain"; case 65: return "Heavy rain";
            case 71: return "Light snow"; case 73: return "Snowfall"; case 75: return "Heavy snow"; case 77: return "Snow grains";
            case 80: return "Rain showers"; case 81: return "Heavy showers"; case 82: return "Violent showers";
            case 85: return "Snow showers"; case 86: return "Heavy snow showers";
            case 95: return "Thunderstorm"; case 96: return "Thunderstorm w/ hail"; case 99: return "Thunderstorm w/ heavy hail";
            default: return c >= 95 ? "Thunderstorm" : "Mixed conditions";
        }
    }
    static String uvLabel(double v) { return v <= 2 ? "Low" : v <= 5 ? "Moderate" : v <= 7 ? "High" : v <= 10 ? "Very high" : "Extreme"; }
    static String windDir(double deg) { String[] d = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"}; return d[(int) Math.round(deg / 45) % 8]; }

    /** Stored place, else last known device location. Null if neither is available. */
    static double[] where(Context c) {
        String la = Store.get("wx_lat", null), lo = Store.get("wx_lon", null);
        if (la != null && lo != null) {
            try { return new double[]{Double.parseDouble(la), Double.parseDouble(lo)}; } catch (Exception ignored) { }
        }
        try {
            if (c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    && c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null;
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            return best == null ? null : new double[]{best.getLatitude(), best.getLongitude()};
        } catch (Exception e) { return null; }
    }

    static void load(final Screen s, Http.Cb<Data> cb) {
        final double[] loc = where(s.c);
        if (loc == null) { cb.done(null, null); return; }
        s.async(() -> fetch(loc[0], loc[1]), cb);
    }

    static Data fetch(double lat, double lon) throws Exception {
        String u = unit();
        // The same fields the website asks for, in metric; the screen converts so the unit pills work without a reload.
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,surface_pressure,visibility,cloud_cover,dew_point_2m,precipitation"
                + "&hourly=temperature_2m,apparent_temperature,weather_code,precipitation_probability,precipitation,wind_speed_10m,wind_gusts_10m,relative_humidity_2m,visibility,uv_index"
                + "&daily=temperature_2m_max,temperature_2m_min,weather_code,sunrise,sunset,uv_index_max,precipitation_sum,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max"
                + "&forecast_days=16&wind_speed_unit=kmh&timezone=auto";
        Http.Resp r = Http.request("GET", url, null, null);
        if (r.code != 200) throw new Exception("Weather service unavailable");
        JSONObject j = new JSONObject(r.body);
        JSONObject cur = j.getJSONObject("current");
        Data d = new Data();
        d.raw = j; d.lat = lat; d.lon = lon;
        d.unit = u; d.windUnit = u.equals("F") ? "mph" : "km/h";
        d.temp = conv(cur.optDouble("temperature_2m"), u); d.feels = conv(cur.optDouble("apparent_temperature"), u);
        d.humidity = cur.optInt("relative_humidity_2m");
        d.wind = u.equals("F") ? cur.optDouble("wind_speed_10m") * 0.621371 : cur.optDouble("wind_speed_10m");
        d.code = cur.optInt("weather_code"); d.desc = descFor(d.code);
        JSONObject dy = j.optJSONObject("daily");
        if (dy != null) {
            JSONArray t = dy.getJSONArray("time"), cd = dy.getJSONArray("weather_code"), hi = dy.getJSONArray("temperature_2m_max"), lo = dy.getJSONArray("temperature_2m_min");
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US), out = new SimpleDateFormat("EEE", Locale.getDefault());
            for (int i = 0; i < Math.min(7, t.length()); i++) {
                Day x = new Day();
                try { x.label = i == 0 ? "Today" : out.format(in.parse(t.getString(i))); } catch (Exception e) { x.label = t.getString(i); }
                x.code = cd.optInt(i); x.hi = conv(hi.optDouble(i), u); x.lo = conv(lo.optDouble(i), u);
                d.days.add(x);
            }
        }
        d.place = Store.get("wx_name", null);
        if (d.place == null) d.place = Store.get("wx_devname", null);
        if (d.place == null) {
            try {
                Http.Resp g = Http.request("GET", "https://nominatim.openstreetmap.org/reverse?format=json&zoom=10&lat=" + lat + "&lon=" + lon, null, null);
                JSONObject a = new JSONObject(g.body).optJSONObject("address");
                if (a != null) {
                    d.place = Auth.firstNonEmpty(J.s(a, "city"), J.s(a, "town"), J.s(a, "village"), J.s(a, "county"), J.s(a, "state"));
                    if (!d.place.isEmpty()) Store.put("wx_devname", d.place);
                }
            } catch (Exception ignored) { }
        }
        if (d.place == null) d.place = "";
        return d;
    }

    /** Index of the first hourly slot at or after the current time (the API gives local ISO strings, which sort as text). */
    static int hourNow(JSONObject raw) {
        JSONObject h = raw.optJSONObject("hourly"), c = raw.optJSONObject("current");
        if (h == null || c == null) return 0;
        JSONArray t = h.optJSONArray("time");
        String now = c.optString("time", "");
        if (t == null) return 0;
        for (int i = 0; i < t.length(); i++) if (t.optString(i).compareTo(now) >= 0) return i;
        return 0;
    }
    static double dv(JSONArray a, int i) { return a == null || i < 0 || i >= a.length() || a.isNull(i) ? Double.NaN : a.optDouble(i, Double.NaN); }

    // saved places (this device only, newest last, at most six - like the website)
    static List<Object[]> saved() {
        List<Object[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Store.get("wx_saved", "[]"));
            for (int i = 0; i < a.length() && out.size() < 6; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !J.s(o, "name").isEmpty()) out.add(new Object[]{J.s(o, "name"), o.optDouble("lat"), o.optDouble("lon")});
            }
        } catch (Exception ignored) { }
        return out;
    }
    static void putSaved(List<Object[]> l) {
        JSONArray a = new JSONArray();
        try { for (Object[] p : l) a.put(new JSONObject().put("name", p[0]).put("lat", p[1]).put("lon", p[2])); } catch (Exception ignored) { }
        Store.put("wx_saved", a.toString());
    }
}

/* ═════════════════════════ Weather screen ═════════════════════════ */
final class WeatherScreen extends Screen {
    private LinearLayout body, pills;
    private Weather.Data data;
    private String metric = "temperature";
    private long loadedAt;
    @Override String title() { return "Weather"; }

    private static final String[] QUICK = {"New York", "London", "Tokyo", "Dubai"};

    @Override View build() {
        LinearLayout l = col();
        final EditText q = Ui.input(c, "Enter a city or location");
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        q.setOnEditorActionListener((v, id, e) -> { search(q.getText().toString().trim()); return true; });
        l.addView(q);

        LinearLayout chips = Ui.hbox(c);
        for (final String city : QUICK) {
            TextView ch = Ui.chip(c, city, false);
            ch.setOnClickListener(v -> search(city));
            chips.addView(ch);
        }
        TextView me = Ui.chip(c, "My location", false);
        me.setOnClickListener(v -> a.requestLocation(() -> {
            Store.remove("wx_lat"); Store.remove("wx_lon"); Store.remove("wx_name"); Store.remove("wx_devname");
            refresh();
        }));
        chips.addView(me);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(chips);
        l.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));

        pills = Ui.hbox(c);
        l.addView(pills, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        drawPills();

        body = Ui.vbox(c);
        l.addView(body);
        refresh();
        return scroll(l);
    }

    private void drawPills() {
        pills.removeAllViews();
        final String cur = Weather.unit();
        for (final String u : new String[]{"C", "F"}) {
            TextView t = Ui.chip(c, "°" + u, u.equals(cur));
            t.setOnClickListener(v -> { Store.put("unit", u); drawPills(); if (data != null) render(); });
            pills.addView(t);
        }
    }

    private void search(final String q) {
        if (q.isEmpty()) return;
        a.hideKeyboard();
        body.removeAllViews(); body.addView(Ui.loading(c));
        async(() -> {
            Http.Resp r = Http.request("GET", "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=" + Http.enc(q), null, null);
            JSONArray arr = new JSONArray(r.body);
            if (arr.length() == 0) throw new Exception("City \"" + q + "\" not found.");
            return arr.getJSONObject(0);
        }, (o, e) -> {
            if (e != null) { body.removeAllViews(); body.addView(Ui.state(c, "alert", "Not found", msg(e))); return; }
            setPlace(o.optDouble("lat"), o.optDouble("lon"), shortName(J.s(o, "display_name")));
            refresh();
        });
    }
    private static String shortName(String display) {
        String[] p = display.split(",");
        return p.length >= 2 ? p[0].trim() + ", " + p[1].trim() : display.trim();
    }
    private void setPlace(double lat, double lon, String name) { Store.put("wx_lat", String.valueOf(lat)); Store.put("wx_lon", String.valueOf(lon)); Store.put("wx_name", name); }

    private void refresh() {
        body.removeAllViews(); body.addView(Ui.loading(c));
        if (Weather.where(c) == null) {
            body.removeAllViews();
            body.addView(Ui.state(c, "pin", "Choose a location", "Search a city above or allow location access."));
            body.addView(savedCard());
            return;
        }
        Weather.load(this, (d, e) -> {
            body.removeAllViews();
            if (d == null) { body.addView(Ui.state(c, "alert", "Weather unavailable", msg(e))); return; }
            data = d; loadedAt = System.currentTimeMillis();
            render();
        });
    }

    private String tmp(double celsius) { return Math.round(Weather.conv(celsius, Weather.unit())) + "°"; }
    private static String n(double v, int dec) { return Double.isNaN(v) ? "—" : String.format(Locale.US, "%." + dec + "f", v); }

    private LinearLayout card(String title, String right) {
        LinearLayout cd = Ui.card(c);
        LinearLayout h = Ui.hbox(c);
        h.addView(Ui.text(c, title.toUpperCase(Locale.US), 11, Ui.MUT, true), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        if (right != null) h.addView(Ui.text(c, right, 11, Ui.MUT, false));
        cd.addView(h, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        return cd;
    }
    private View stat(String label, String value) {
        LinearLayout s = Ui.vbox(c);
        s.setGravity(Gravity.CENTER_HORIZONTAL);
        s.setPadding(Ui.dp(4), Ui.dp(10), Ui.dp(4), Ui.dp(10));
        s.addView(Ui.text(c, label, 11, Ui.MUT, false));
        s.addView(Ui.text(c, value, 15, Ui.TXT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 0));
        s.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        return s;
    }
    private void openUrl(String u) { try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception ex) { toast("Couldn't open that link."); } }
    private static String hhmm(String iso) { return iso != null && iso.length() >= 16 ? iso.substring(11, 16) : "—"; }
    private String clock(String iso) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).parse(iso);
            return android.text.format.DateFormat.getTimeFormat(c).format(d);
        } catch (Exception e) { return hhmm(iso); }
    }

    private void render() {
        body.removeAllViews();
        final Weather.Data d = data;
        JSONObject raw = d.raw, cur = raw.optJSONObject("current"), hr = raw.optJSONObject("hourly"), dy = raw.optJSONObject("daily");
        if (cur == null || hr == null || dy == null) { body.addView(Ui.state(c, "alert", "Weather unavailable", "The forecast came back incomplete.")); return; }
        final String u = Weather.unit();
        int code = cur.optInt("weather_code");

        // hero: place, temperature, description, feels like, low / high
        LinearLayout hero = Ui.vbox(c);
        hero.setBackground(Ui.gradient(18));
        hero.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(20));
        LinearLayout top = Ui.hbox(c);
        LinearLayout left = Ui.vbox(c);
        left.addView(Ui.text(c, d.place, 14, 0xE6FFFFFF, true));
        left.addView(Ui.text(c, Math.round(Weather.conv(cur.optDouble("temperature_2m"), u)) + "°" + u, 52, 0xFFFFFFFF, true));
        left.addView(Ui.text(c, Weather.descFor(code), 15, 0xFFFFFFFF, false));
        left.addView(Ui.text(c, "Feels like " + tmp(cur.optDouble("apparent_temperature")), 13, 0xE6FFFFFF, false));
        left.addView(Ui.text(c, tmp(Weather.dv(dy.optJSONArray("temperature_2m_min"), 0)) + " / " + tmp(Weather.dv(dy.optJSONArray("temperature_2m_max"), 0)), 13, 0xE6FFFFFF, false));
        top.addView(left, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        top.addView(Ui.icon(c, Weather.iconFor(code), 64, 0xFFFFFFFF), new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
        hero.addView(top);
        hero.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 4, 0, 10));
        body.addView(hero);

        // stats strip: humidity, wind, visibility / dew point, pressure, cloud cover
        boolean mph = u.equals("F");
        double wind = cur.optDouble("wind_speed_10m"), vis = cur.isNull("visibility") ? Double.NaN : cur.optDouble("visibility");
        LinearLayout st = Ui.card(c);
        st.setPadding(Ui.dp(6), Ui.dp(4), Ui.dp(6), Ui.dp(4));
        LinearLayout r1 = Ui.hbox(c), r2 = Ui.hbox(c);
        r1.addView(stat("Humidity", cur.optInt("relative_humidity_2m") + "%"));
        r1.addView(stat("Wind", Math.round(mph ? wind * 0.621371 : wind) + (mph ? " mph" : " km/h")));
        r1.addView(stat("Visibility", Double.isNaN(vis) ? "N/A" : mph ? n(vis / 1609.34, 1) + " mi" : n(vis / 1000, 1) + " km"));
        r2.addView(stat("Dew point", tmp(cur.optDouble("dew_point_2m"))));
        r2.addView(stat("Pressure", Math.round(cur.optDouble("surface_pressure")) + " hPa"));
        r2.addView(stat("Cloud cover", cur.optInt("cloud_cover") + "%"));
        st.addView(r1); st.addView(r2);
        body.addView(st);

        // UV, sunrise / sunset, wind direction, precipitation today
        double uv = Weather.dv(dy.optJSONArray("uv_index_max"), 0);
        if (Double.isNaN(uv)) uv = 0;
        LinearLayout e1 = Ui.hbox(c), e2 = Ui.hbox(c);
        LinearLayout uvc = Ui.card(c);
        uvc.addView(Ui.text(c, "UV INDEX", 11, Ui.MUT, true));
        uvc.addView(Ui.text(c, n(uv, 1), 22, Ui.TXT, true));
        uvc.addView(Ui.text(c, Weather.uvLabel(uv), 12, Ui.MUT, false));
        UvBarView bar = new UvBarView(c); bar.value = (float) Math.min(1, uv / 12);
        uvc.addView(bar, Ui.lp(Ui.MATCH, Ui.dp(14), 0, 6, 0, 0));
        JSONArray sr = dy.optJSONArray("sunrise"), ss = dy.optJSONArray("sunset");
        LinearLayout sun = Ui.card(c);
        sun.addView(Ui.text(c, "SUNRISE", 11, Ui.MUT, true));
        sun.addView(Ui.text(c, sr == null ? "—" : clock(sr.optString(0)), 18, Ui.TXT, true));
        sun.addView(Ui.text(c, "SUNSET", 11, Ui.MUT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 0));
        sun.addView(Ui.text(c, ss == null ? "—" : clock(ss.optString(0)), 18, Ui.TXT, true));
        double deg = cur.optDouble("wind_direction_10m", 0);
        LinearLayout wd = Ui.card(c);
        wd.addView(Ui.text(c, "WIND DIRECTION", 11, Ui.MUT, true));
        wd.addView(Ui.text(c, Weather.windDir(deg) + "  " + Math.round(deg) + "°", 18, Ui.TXT, true));
        CompassView cv = new CompassView(c); cv.deg = (float) deg;
        wd.addView(cv, Ui.lp(Ui.dp(64), Ui.dp(64), 0, 6, 0, 0));
        double pr = Weather.dv(dy.optJSONArray("precipitation_sum"), 0);
        LinearLayout pc = Ui.card(c);
        pc.addView(Ui.text(c, "PRECIPITATION", 11, Ui.MUT, true));
        pc.addView(Ui.text(c, mph ? n((Double.isNaN(pr) ? 0 : pr) / 25.4, 2) : n(Double.isNaN(pr) ? 0 : pr, 1), 22, Ui.TXT, true));
        pc.addView(Ui.text(c, (mph ? "in" : "mm") + " today", 12, Ui.MUT, false));
        for (LinearLayout x : new LinearLayout[]{uvc, sun, wd, pc}) { x.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.WRAP, 1f)); ((LinearLayout.LayoutParams) x.getLayoutParams()).setMargins(0, 0, Ui.dp(6), Ui.dp(6)); x.setGravity(Gravity.TOP); }
        e1.setGravity(Gravity.TOP); e2.setGravity(Gravity.TOP);
        e1.addView(uvc); e1.addView(sun); e2.addView(wd); e2.addView(pc);
        body.addView(e1); body.addView(e2);

        // desk: updated / refresh / save
        LinearLayout desk = Ui.hbox(c);
        final TextView upd = Ui.text(c, "Updated " + android.text.format.DateFormat.getTimeFormat(c).format(new Date(loadedAt)), 12, Ui.MUT, false);
        desk.addView(upd, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView rf = Ui.chip(c, "Refresh", false); rf.setOnClickListener(v -> refresh());
        final TextView sv = Ui.chip(c, "Save place", false);
        sv.setOnClickListener(v -> { savePlace(); sv.setText("Saved"); });
        desk.addView(rf); desk.addView(sv);
        body.addView(desk, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 2, 0, 8));

        brief(hr, cur, dy);

        // hourly strip: now + 24 hours
        int s0 = Weather.hourNow(raw);
        JSONArray ht = hr.optJSONArray("time"), hc = hr.optJSONArray("weather_code"), htm = hr.optJSONArray("temperature_2m"), hp = hr.optJSONArray("precipitation_probability");
        body.addView(Ui.label(c, "Hourly"));
        LinearLayout strip = Ui.hbox(c);
        strip.setGravity(Gravity.TOP);
        for (int i = s0; ht != null && i < Math.min(s0 + 25, ht.length()); i++) {
            LinearLayout cell = Ui.vbox(c);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setBackground(Ui.shape(i == s0 ? Ui.ACC : Ui.CARD, 12, i == s0 ? 0 : Ui.LINE));
            cell.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
            int fg = i == s0 ? 0xFFFFFFFF : Ui.TXT;
            cell.addView(Ui.text(c, i == s0 ? "Now" : hhmm(ht.optString(i)), 12, i == s0 ? 0xFFFFFFFF : Ui.MUT, false));
            cell.addView(Ui.icon(c, Weather.iconFor(hc == null ? 0 : hc.optInt(i)), 22, i == s0 ? 0xFFFFFFFF : Ui.ACC), Ui.lp(Ui.dp(22), Ui.dp(22), 0, 6, 0, 6));
            cell.addView(Ui.text(c, tmp(Weather.dv(htm, i)), 14, fg, true));
            double p = Weather.dv(hp, i);
            cell.addView(Ui.text(c, !Double.isNaN(p) && p > 10 ? Math.round(p) + "%" : " ", 11, i == s0 ? 0xFFFFFFFF : Ui.ACC, false));
            strip.addView(cell, Ui.lp(Ui.dp(64), Ui.WRAP, 0, 0, 8, 0));
        }
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(strip);
        body.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));

        chart(s0);
        airCard(d);
        alertsCard(d);
        body.addView(savedCard());

        // 16-day list
        body.addView(Ui.label(c, "16-day forecast"));
        JSONArray dt = dy.optJSONArray("time"), dc = dy.optJSONArray("weather_code"), dhi = dy.optJSONArray("temperature_2m_max"), dlo = dy.optJSONArray("temperature_2m_min"), dp = dy.optJSONArray("precipitation_sum");
        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US), out = new SimpleDateFormat("EEE", Locale.getDefault());
        for (int i = 0; dt != null && i < Math.min(16, dt.length()); i++) {
            String label;
            try { label = i == 0 ? "Today" : i == 1 ? "Tomorrow" : out.format(in.parse(dt.optString(i))); } catch (Exception ex) { label = dt.optString(i); }
            LinearLayout row = Ui.hbox(c);
            row.setBackground(Ui.shape(Ui.CARD, 12, Ui.LINE));
            row.setPadding(Ui.dp(14), Ui.dp(11), Ui.dp(14), Ui.dp(11));
            row.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
            row.addView(Ui.text(c, label, 14, Ui.TXT, true), new LinearLayout.LayoutParams(Ui.dp(82), Ui.WRAP));
            row.addView(Ui.icon(c, Weather.iconFor(dc == null ? 0 : dc.optInt(i)), 22, Ui.ACC), Ui.lp(Ui.dp(22), Ui.dp(22), 0, 0, 10, 0));
            LinearLayout mid = Ui.vbox(c);
            mid.addView(Ui.text(c, Weather.descFor(dc == null ? 0 : dc.optInt(i)), 13, Ui.MUT, false));
            double ps = Weather.dv(dp, i);
            if (!Double.isNaN(ps) && ps > 0) mid.addView(Ui.text(c, mph ? n(ps / 25.4, 2) + " in" : n(ps, 1) + " mm", 11, Ui.ACC, false));
            row.addView(mid, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            row.addView(Ui.text(c, tmp(Weather.dv(dhi, i)) + " / " + tmp(Weather.dv(dlo, i)), 14, Ui.TXT, true));
            body.addView(row);
        }

        // NOAA Weather Radio (an internet relay, like the website's card)
        LinearLayout nr = card("NOAA Weather Radio", "Internet feed");
        nr.addView(Ui.text(c, "New York City  KWO35", 15, Ui.TXT, true));
        nr.addView(Ui.text(c, "162.550 MHz • NOAA Weather Radio All Hazards", 12.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 6));
        nr.addView(Ui.text(c, "Listen to the local Weather Radio audio relay in a separate player. This is an internet stream, not a direct radio receiver.", 12.5f, Ui.MUT, false));
        TextView listen = Ui.button(c, "Listen to KWO35", 0);
        listen.setOnClickListener(v -> openUrl("https://www.broadcastify.com/webPlayer/25412"));
        nr.addView(listen, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        TextView find = Ui.button(c, "Find a transmitter near you", 1);
        find.setOnClickListener(v -> openUrl("https://www.weather.gov/nwr/station_search"));
        nr.addView(find);
        nr.addView(Ui.text(c, "Stream availability is maintained separately from the NOAA transmitter. For emergency alerts, keep official NWS warnings enabled.", 11.5f, Ui.MUT, false));
        body.addView(nr);

        body.addView(Ui.text(c, "Forecast and air-quality model data by Open-Meteo. Official U.S. watches and warnings from the National Weather Service. Model guidance is not a substitute for official warnings.", 11.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
    }

    // the "weather brief": one sentence about the next 12 hours plus tags
    private void brief(JSONObject hr, JSONObject cur, JSONObject dy) {
        JSONArray t = hr.optJSONArray("time"), pp = hr.optJSONArray("precipitation_probability"), gust = hr.optJSONArray("wind_gusts_10m"), ws = hr.optJSONArray("wind_speed_10m"), tm = hr.optJSONArray("temperature_2m");
        int s0 = Weather.hourNow(data.raw), end = Math.min(s0 + 12, t == null ? 0 : t.length());
        String rainAt = null; double rainMax = 0, maxWind = 0, maxT = -1e9, minT = 1e9;
        for (int i = s0; i < end; i++) {
            double p = Weather.dv(pp, i); if (Double.isNaN(p)) p = 0;
            double w = Weather.dv(gust, i); if (Double.isNaN(w)) w = Weather.dv(ws, i); if (Double.isNaN(w)) w = 0;
            double v = Weather.dv(tm, i);
            if (p >= 40) { if (rainAt == null) rainAt = hhmm(t.optString(i)); rainMax = Math.max(rainMax, p); }
            maxWind = Math.max(maxWind, w);
            if (!Double.isNaN(v)) { maxT = Math.max(maxT, v); minT = Math.min(minT, v); }
        }
        boolean f = Weather.unit().equals("F");
        int wc = cur.optInt("weather_code");
        String head = "Conditions look fairly steady over the next several hours.";
        if (rainAt != null) head = "Rain is possible around " + rainAt + ", with the highest near-term chance at " + Math.round(rainMax) + "%.";
        else if (maxWind >= 45) head = "Gusty conditions are expected, with forecast gusts reaching about " + Math.round(f ? maxWind * 0.621371 : maxWind) + (f ? " mph." : " km/h.");
        else if (maxT - minT >= 7) head = "Temperatures may swing by about " + Math.round((maxT - minT) * (f ? 9.0 / 5 : 1)) + "°" + Weather.unit() + " through the next 12 hours.";
        else if (wc >= 95) head = "Thunderstorms are currently being reported in the forecast. Check the alert panel before heading out.";
        else if (wc >= 61 && wc <= 82) head = "Wet weather is in the current forecast. Keep rain gear nearby.";
        LinearLayout cd = card("Weather brief", null);
        cd.addView(Ui.text(c, head, 15, Ui.TXT, true));
        StringBuilder tags = new StringBuilder("Now " + tmp(cur.optDouble("temperature_2m")));
        tags.append("   •   Peak gust ").append(Math.round(f ? maxWind * 0.621371 : maxWind)).append(f ? " mph" : " km/h");
        if (rainAt != null) tags.append("   •   Rain chance ").append(Math.round(rainMax)).append('%');
        double uv = Weather.dv(dy.optJSONArray("uv_index_max"), 0);
        if (!Double.isNaN(uv)) tags.append("   •   UV ").append(n(uv, 1));
        cd.addView(Ui.text(c, tags.toString(), 12, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 0));
        body.addView(cd);
    }

    // 24-hour chart with Temperature / Rain / Wind tabs
    private LinearLayout chartHolder;
    private void chart(int s0) {
        LinearLayout cd = card("Next 24 hours", null);
        LinearLayout tabs = Ui.hbox(c);
        final String[][] T = {{"temperature", "Temperature"}, {"rain", "Rain"}, {"wind", "Wind"}};
        for (final String[] tb : T) {
            TextView ch = Ui.chip(c, tb[1], tb[0].equals(metric));
            ch.setOnClickListener(v -> { metric = tb[0]; render(); });
            tabs.addView(ch);
        }
        cd.addView(tabs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        JSONObject hr = data.raw.optJSONObject("hourly");
        JSONArray t = hr.optJSONArray("time");
        int count = Math.min(24, (t == null ? 0 : t.length()) - s0);
        if (count < 2) { body.addView(cd); return; }
        double[] v = new double[count];
        boolean f = Weather.unit().equals("F");
        String suffix, label;
        JSONArray src;
        if (metric.equals("rain")) { src = hr.optJSONArray("precipitation_probability"); label = "Rain chance"; suffix = "%"; }
        else if (metric.equals("wind")) { src = hr.optJSONArray("wind_speed_10m"); label = "Wind speed"; suffix = f ? " mph" : " km/h"; }
        else { src = hr.optJSONArray("temperature_2m"); label = "Temperature"; suffix = "°"; }
        double lo = 1e9, hi = -1e9;
        for (int i = 0; i < count; i++) {
            double x = Weather.dv(src, s0 + i); if (Double.isNaN(x)) x = 0;
            if (metric.equals("temperature")) x = Weather.conv(x, Weather.unit());
            else if (metric.equals("wind") && f) x *= 0.621371;
            v[i] = x; lo = Math.min(lo, x); hi = Math.max(hi, x);
        }
        LineChartView lc = new LineChartView(c);
        lc.bars = metric.equals("rain");
        lc.set(new double[][]{v}, new int[]{Ui.ACC}, new String[]{hhmm(t.optString(s0)), hhmm(t.optString(s0 + count / 2)), hhmm(t.optString(s0 + count - 1))});
        cd.addView(lc, Ui.lp(Ui.MATCH, Ui.dp(190), 0, 0, 0, 4));
        cd.addView(Ui.text(c, label + ": " + Math.round(lo) + suffix + " to " + Math.round(hi) + suffix, 12, Ui.MUT, false));
        body.addView(cd);
    }

    // air quality (Open-Meteo air-quality API, U.S. AQI)
    private void airCard(Weather.Data d) {
        final LinearLayout cd = card("Air quality", "U.S. AQI");
        final TextView val = Ui.text(c, "—", 30, Ui.TXT, true), lab = Ui.text(c, "Loading air quality…", 14, Ui.TXT, true), copy = Ui.text(c, "", 12.5f, Ui.MUT, false);
        final LinearLayout pol = Ui.vbox(c);
        LinearLayout row = Ui.hbox(c);
        row.addView(val, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 14, 0));
        LinearLayout tx = Ui.vbox(c); tx.addView(lab); tx.addView(copy);
        row.addView(tx, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        cd.addView(row); cd.addView(pol, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        body.addView(cd);
        final double la = d.lat, lo = d.lon;
        async(() -> {
            Http.Resp r = Http.request("GET", "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + la + "&longitude=" + lo + "&current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide&timezone=auto", null, null);
            if (r.code != 200) throw new Exception("Air quality service returned " + r.code);
            JSONObject cu = new JSONObject(r.body).optJSONObject("current");
            if (cu == null || cu.isNull("us_aqi")) throw new Exception("AQI not available for this location");
            return cu;
        }, (cu, e) -> {
            if (e != null || cu == null) { lab.setText("Air quality unavailable"); copy.setText("The air-quality feed could not be loaded for this location."); return; }
            double aqi = cu.optDouble("us_aqi");
            String[] band; int col;
            if (aqi <= 50) { band = new String[]{"Good", "Air quality is considered satisfactory."}; col = Ui.OK; }
            else if (aqi <= 100) { band = new String[]{"Moderate", "Unusually sensitive people may want to reduce prolonged outdoor exertion."}; col = 0xFFCA8A04; }
            else if (aqi <= 150) { band = new String[]{"Unhealthy for sensitive groups", "Sensitive groups may experience effects. Consider shorter outdoor activity."}; col = 0xFFF97316; }
            else if (aqi <= 200) { band = new String[]{"Unhealthy", "Consider reducing prolonged outdoor exertion."}; col = Ui.BAD; }
            else if (aqi <= 300) { band = new String[]{"Very unhealthy", "Health alert: reduce outdoor exertion."}; col = 0xFFA21CAF; }
            else { band = new String[]{"Hazardous", "Health warning: avoid prolonged outdoor exertion."}; col = 0xFF991B1B; }
            val.setText(String.valueOf(Math.round(aqi))); val.setTextColor(col);
            lab.setText(band[0]); copy.setText(band[1]);
            String[][] P = {{"PM2.5", "pm2_5"}, {"PM10", "pm10"}, {"Ozone", "ozone"}, {"Nitrogen dioxide", "nitrogen_dioxide"}};
            for (String[] p : P) {
                LinearLayout pr = Ui.hbox(c);
                pr.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
                pr.addView(Ui.text(c, p[0], 13, Ui.MUT, false), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
                pr.addView(Ui.text(c, cu.isNull(p[1]) ? "—" : n(cu.optDouble(p[1]), 1) + " µg/m³", 13, Ui.TXT, true));
                pol.addView(pr);
            }
        });
    }

    // official U.S. alerts (api.weather.gov covers the U.S. only, so the card is skipped elsewhere)
    private static boolean nwsCovers(double lat, double lon) {
        return (lat >= 24 && lat <= 50 && lon >= -126 && lon <= -66) || (lat >= 51 && lat <= 72 && lon >= -180 && lon <= -129) || (lat >= 18 && lat <= 23 && lon >= -161 && lon <= -154);
    }
    private void alertsCard(Weather.Data d) {
        if (!nwsCovers(d.lat, d.lon)) return;
        final LinearLayout cd = card("Official weather alerts", "NWS");
        final TextView msg = Ui.text(c, "Checking official National Weather Service alerts…", 13, Ui.MUT, false);
        cd.addView(msg);
        body.addView(cd);
        final double la = d.lat, lo = d.lon;
        async(() -> {
            Map<String, String> h = new HashMap<>();
            h.put("Accept", "application/geo+json");
            h.put("User-Agent", "360-android (https://360-search.com)");
            Http.Resp r = Http.request("GET", "https://api.weather.gov/alerts/active?point=" + String.format(Locale.US, "%.4f,%.4f", la, lo), h, null);
            if (r.code != 200) throw new Exception("NWS returned " + r.code);
            return new JSONObject(r.body).optJSONArray("features");
        }, (arr, e) -> {
            if (e != null) { msg.setText("Official alerts could not be retrieved right now. Check weather.gov for current notices."); return; }
            if (arr == null || arr.length() == 0) { msg.setText("No active NWS watches, warnings, or advisories are listed for this point."); return; }
            cd.removeView(msg);
            for (int i = 0; i < Math.min(5, arr.length()); i++) {
                JSONObject p = arr.optJSONObject(i) == null ? null : arr.optJSONObject(i).optJSONObject("properties");
                if (p == null) continue;
                String sev = J.s(p, "severity").toLowerCase(Locale.US);
                LinearLayout al = Ui.vbox(c);
                al.setBackground(Ui.shape(sev.equals("extreme") ? 0x22EF4444 : sev.equals("severe") ? 0x22F97316 : 0x14808080, 10, 0));
                al.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
                al.addView(Ui.text(c, J.s(p, "event", "Weather alert"), 14, Ui.TXT, true));
                String head = J.s(p, "headline");
                if (head.isEmpty()) { String ds = J.s(p, "description"); head = ds.length() > 220 ? ds.substring(0, 220) : ds; }
                al.addView(Ui.text(c, head.isEmpty() ? "See the official alert for details." : head, 12.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 0));
                String ends = J.s(p, "ends");
                if (!ends.isEmpty()) al.addView(Ui.text(c, "Expires " + ends.replace('T', ' ').substring(0, Math.min(16, ends.replace('T', ' ').length())), 12, Ui.MUT, false));
                al.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
                cd.addView(al);
            }
        });
    }

    // saved places
    private View savedCard() {
        LinearLayout cd = card("Saved places", "This device");
        final List<Object[]> places = Weather.saved();
        if (places.isEmpty()) { cd.addView(Ui.text(c, "Save a location to keep it here for quick access.", 12.5f, Ui.MUT, false)); return cd; }
        for (int i = 0; i < places.size(); i++) {
            final int idx = i; final Object[] p = places.get(i);
            LinearLayout row = Ui.hbox(c);
            row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
            TextView nm = Ui.text(c, (String) p[0], 14, Ui.TXT, true);
            nm.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
            nm.setClickable(true);
            nm.setOnClickListener(v -> { setPlace((Double) p[1], (Double) p[2], (String) p[0]); refresh(); });
            row.addView(nm, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            TextView rm = Ui.text(c, "Remove", 12, Ui.BAD, true);
            rm.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(4), Ui.dp(6));
            rm.setClickable(true);
            rm.setOnClickListener(v -> { List<Object[]> l = Weather.saved(); if (idx < l.size()) l.remove(idx); Weather.putSaved(l); if (data != null) render(); else refresh(); });
            row.addView(rm);
            cd.addView(row);
        }
        return cd;
    }
    private void savePlace() {
        if (data == null) return;
        List<Object[]> l = Weather.saved();
        String key = String.format(Locale.US, "%.3f,%.3f", data.lat, data.lon);
        for (Object[] p : l) if (String.format(Locale.US, "%.3f,%.3f", (Double) p[1], (Double) p[2]).equals(key)) return;
        if (l.size() >= 6) l.remove(0);
        l.add(new Object[]{data.place.isEmpty() ? key : data.place, data.lat, data.lon});
        Weather.putSaved(l);
    }
}

/** UV scale: green to violet bar with a dot. */
final class UvBarView extends View {
    float value;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    UvBarView(Context c) { super(c); }
    @Override protected void onDraw(Canvas cv) {
        float h = Ui.dp(6), y = getHeight() / 2f, w = getWidth();
        p.setShader(new LinearGradient(0, 0, w, 0, new int[]{0xFF22C55E, 0xFFEAB308, 0xFFF97316, 0xFFEF4444, 0xFFA21CAF}, null, Shader.TileMode.CLAMP));
        cv.drawRoundRect(0, y - h / 2, w, y + h / 2, h, h, p);
        p.setShader(null); p.setColor(0xFFFFFFFF);
        float x = Math.max(Ui.dp(6), Math.min(w - Ui.dp(6), w * value));
        cv.drawCircle(x, y, Ui.dp(6), p);
        p.setColor(0xFF111827); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(2));
        cv.drawCircle(x, y, Ui.dp(6), p);
        p.setStyle(Paint.Style.FILL);
    }
}

/** Wind compass: ring with an arrow pointing the way the wind blows from, as on the website. */
final class CompassView extends View {
    float deg;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    CompassView(Context c) { super(c); }
    @Override protected void onDraw(Canvas cv) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - Ui.dp(2);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(2)); p.setColor(Ui.LINE);
        cv.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL); p.setColor(Ui.MUT); p.setTextSize(Ui.dp(9)); p.setTextAlign(Paint.Align.CENTER);
        cv.drawText("N", cx, cy - r + Ui.dp(10), p);
        cv.save();
        cv.rotate(deg, cx, cy);
        p.setColor(Ui.ACC);
        Path a = new Path();
        a.moveTo(cx, cy - r + Ui.dp(14)); a.lineTo(cx - Ui.dp(6), cy + Ui.dp(8)); a.lineTo(cx, cy + Ui.dp(3)); a.lineTo(cx + Ui.dp(6), cy + Ui.dp(8)); a.close();
        cv.drawPath(a, p);
        cv.restore();
    }
}
