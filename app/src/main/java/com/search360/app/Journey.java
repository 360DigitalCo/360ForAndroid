package com.search360.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Small shared helpers for the screens in this file. */
final class JTools {
    static final String SITE = "https://360-search.com";

    static void openUrl(Context c, String url) {
        String sc = Uri.parse(url).getScheme();
        if (sc == null || sc.equals("intent") || sc.equals("file") || sc.equals("content") || sc.equals("javascript")) return;
        try { c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { android.widget.Toast.makeText(c, "No app can open this link.", android.widget.Toast.LENGTH_SHORT).show(); }
    }

    static TextView para(Context c, String s, boolean muted) {
        TextView t = Ui.text(c, s, 14.5f, muted ? Ui.MUT : Ui.TXT, false);
        t.setLineSpacing(0, 1.18f);
        t.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
        return t;
    }

    static LinearLayout switchRow(Context c, String title, String sub, boolean on, final android.widget.CompoundButton.OnCheckedChangeListener l) {
        LinearLayout r = Ui.hbox(c);
        r.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
        LinearLayout txt = Ui.vbox(c);
        txt.addView(Ui.text(c, title, 15, Ui.TXT, true));
        if (sub != null && !sub.isEmpty()) txt.addView(Ui.text(c, sub, 12.5f, Ui.MUT, false));
        r.addView(txt, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        Switch sw = new Switch(c);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener(l);
        r.addView(sw);
        return r;
    }

    static String timeAgo(String iso) {
        if (iso == null || iso.length() < 16) return "";
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            long t = f.parse(iso.substring(0, 19)).getTime();
            long s = Math.max(0, (System.currentTimeMillis() - t) / 1000);
            if (s < 60) return "just now";
            if (s < 3600) return (s / 60) + " min ago";
            if (s < 86400) return (s / 3600) + " h ago";
            if (s < 7 * 86400) return (s / 86400) + " d ago";
            return new java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(new java.util.Date(t));
        } catch (Exception e) { return ""; }
    }
}

/* ───────────────────────── First run: welcome, tools, privacy and terms ───────────────────────── */

final class FirstRunScreen extends Screen {
    static final String KEY = "first_run_done";
    private FrameLayout holder;
    private int page = 0;
    private boolean agreed;

    static boolean needed() { return !"1".equals(Store.get(KEY, "")); }

    @Override String title() { return "Welcome to 360"; }
    @Override View build() { holder = new FrameLayout(c); render(); return holder; }
    @Override boolean onBack() { if (page > 0) { page--; render(); } return true; }   // cannot be skipped without agreeing

    private void render() {
        holder.removeAllViews();
        LinearLayout l = col();
        LinearLayout dots = Ui.hbox(c);
        for (int i = 0; i < 3; i++) {
            View d = new View(c);
            d.setBackground(Ui.shape(i <= page ? Ui.ACC : Ui.LINE, 3, 0));
            dots.addView(d, Ui.lp(Ui.dp(i == page ? 26 : 10), Ui.dp(6), 0, 0, 6, 0));
        }
        l.addView(dots, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 18));
        if (page == 0) welcome(l); else if (page == 1) tools(l); else privacy(l);
        holder.addView(scroll(l));
    }

    private TextView head(String s) { TextView t = Ui.text(c, s, 26, Ui.TXT, true); t.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10)); return t; }

    private void welcome(LinearLayout l) {
        l.addView(Ui.icon(c, "globe", 44, Ui.ACC), Ui.lp(Ui.dp(44), Ui.dp(44), 0, 8, 0, 14));
        l.addView(head("Everything 360, in your pocket"));
        l.addView(JTools.para(c, "Search without tracking, read the news, check the weather and stocks, chat, meet and use AURA to ask about anything you point your camera at. It all works with one 360 account.", true));
        l.addView(JTools.para(c, "This quick tour takes under a minute.", true));
        TextView next = Ui.button(c, "Continue", 0);
        next.setOnClickListener(v -> { page = 1; render(); });
        l.addView(next, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 16, 0, 0));
    }

    private void tools(LinearLayout l) {
        l.addView(head("What you can do"));
        String[][] rows = {
            {"search", "Search", "Web, news and shopping results with no tracking."},
            {"eye", "AURA", "Point at something, or press and hold the home button after choosing 360 as your assistant, and just ask."},
            {"video", "Meet and Chat", "Calls, direct messages and servers you can discover and join."},
            {"grid", "Tools", "Weather, stocks, notes, to-do lists, translate, timers, drawing and games."},
            {"bell", "Notifications", "Chat, stock and news updates, with a switch for each kind."},
        };
        for (String[] r : rows) {
            LinearLayout card = Ui.card(c);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(Ui.icon(c, r[0], 24, Ui.ACC), Ui.lp(Ui.dp(24), Ui.dp(24), 0, 0, 14, 0));
            LinearLayout t = Ui.vbox(c);
            t.addView(Ui.text(c, r[1], 15, Ui.TXT, true));
            t.addView(Ui.text(c, r[2], 12.5f, Ui.MUT, false));
            card.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            l.addView(card);
        }
        TextView next = Ui.button(c, "Continue", 0);
        next.setOnClickListener(v -> { page = 2; render(); });
        l.addView(next, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
    }

    private void privacy(LinearLayout l) {
        l.addView(head("Your privacy"));
        l.addView(JTools.para(c, "You decide what 360 can use. The camera and microphone are only used while you are using AURA or Meet, and Android asks you first. Searches are not tied to a profile, and you can use most tools without signing in.", true));
        LinearLayout card = Ui.card(c);
        card.addView(Ui.text(c, "What stays on your device", 14, Ui.TXT, true));
        card.addView(JTools.para(c, "Notes drafts, saved results and settings are stored on your phone until you sign in and sync them.", true));
        card.addView(Ui.text(c, "What leaves your device", 14, Ui.TXT, true));
        card.addView(JTools.para(c, "Only what a feature needs: a search or AURA question goes to 360's servers, and a picture is sent only when you choose Screen or Camera.", true));
        l.addView(card);

        LinearLayout links = Ui.hbox(c);
        TextView tos = Ui.chip(c, "Terms of Service", false);
        tos.setOnClickListener(v -> JTools.openUrl(c, JTools.SITE + "/tos"));
        TextView pp = Ui.chip(c, "Privacy Policy", false);
        pp.setOnClickListener(v -> JTools.openUrl(c, JTools.SITE + "/privacypolicy"));
        links.addView(tos); links.addView(pp);
        l.addView(links, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 10));

        final TextView go = Ui.button(c, "Get started", 0);
        CheckBox cb = new CheckBox(c);
        cb.setText("I have read and agree to the Terms of Service and Privacy Policy.");
        cb.setTextColor(Ui.TXT);
        cb.setChecked(agreed);
        cb.setOnCheckedChangeListener((b, on) -> { agreed = on; go.setAlpha(on ? 1f : 0.45f); });
        l.addView(cb, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 4, 0, 10));
        go.setAlpha(agreed ? 1f : 0.45f);
        go.setOnClickListener(v -> {
            if (!agreed) { toast("Please agree to continue."); return; }
            Store.put(KEY, "1");
            Store.put("first_run_consent_at", String.valueOf(System.currentTimeMillis()));
            a.popPage(true);
            if (!Auth.signedIn()) a.push(new AccountScreen());
        });
        l.addView(go);
        TextView sub = Ui.text(c, "You can sign in or create an account right after.", 12.5f, Ui.MUT, false);
        sub.setGravity(Gravity.CENTER);
        l.addView(sub);
    }
}

/* ───────────────────────── Server entry: onboarding when the server asks for it ───────────────────────── */

final class ServerFlow {
    /** Open a server, running its onboarding first if it has one the member has not finished. */
    static void enter(final MainActivity act, final String sid, final String sname) {
        Http.async(() -> {
            JSONArray sv = Api.rest("GET", "servers?select=id,name,slug,icon,description,onboarding_enabled,onboarding_rules,onboarding_roles,onboarding_welcome_text&id=eq." + Http.enc(sid), null, true);
            if (sv.length() == 0) return new Object[]{null, Boolean.TRUE};
            JSONObject s = sv.getJSONObject(0);
            boolean done = true;
            if (s.optBoolean("onboarding_enabled", false) && Auth.signedIn()) {
                JSONArray m = Api.rest("GET", "server_members?select=onboarding_done&server_id=eq." + Http.enc(sid) + "&user_id=eq." + Http.enc(Auth.userId), null, true);
                done = m.length() == 0 || m.getJSONObject(0).optBoolean("onboarding_done", false);
            }
            return new Object[]{s, done};
        }, (r, e) -> {
            // If the check fails for any reason, never block the person from the server.
            if (e != null || r == null || r[0] == null || (Boolean) r[1] || !((JSONObject) r[0]).optBoolean("onboarding_enabled", false)) act.push(new ServerScreen(sid, sname));
            else act.push(new ServerOnboardScreen((JSONObject) r[0]));
        });
    }
}

final class ServerOnboardScreen extends Screen {
    private final JSONObject srv;
    private final List<String> steps = new ArrayList<>();
    private final Set<String> roles = new LinkedHashSet<>();
    private FrameLayout holder;
    private int at = 0;
    private boolean rulesOk;
    private String err = "";

    ServerOnboardScreen(JSONObject srv) {
        this.srv = srv;
        steps.add("welcome");
        if (!J.s(srv, "onboarding_rules").isEmpty()) steps.add("rules");
        JSONArray r = srv.optJSONArray("onboarding_roles");
        if (r != null && r.length() > 0) steps.add("roles");
        steps.add("done");
    }

    @Override String title() { return J.s(srv, "name", "Server"); }
    @Override View build() { holder = new FrameLayout(c); render(); return holder; }
    @Override boolean onBack() { if (at > 0 && at < steps.size() - 1) { at--; render(); return true; } return false; }

    private String sname() { return J.s(srv, "name", "this server"); }

    private void render() {
        holder.removeAllViews();
        LinearLayout l = col();
        LinearLayout dots = Ui.hbox(c);
        for (int i = 0; i < steps.size(); i++) {
            View d = new View(c);
            d.setBackground(Ui.shape(i <= at ? Ui.ACC : Ui.LINE, 3, 0));
            dots.addView(d, Ui.lp(Ui.dp(i == at ? 26 : 10), Ui.dp(6), 0, 0, 6, 0));
        }
        l.addView(dots, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 18));
        String s = steps.get(at);
        TextView title = Ui.text(c, "", 24, Ui.TXT, true);
        title.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
        if (s.equals("welcome")) {
            title.setText("Welcome to " + sname());
            l.addView(title);
            String w = J.s(srv, "onboarding_welcome_text");
            l.addView(JTools.para(c, w.isEmpty() ? "We are glad you are here. Let us get you set up." : w, true));
            if (!J.s(srv, "description").isEmpty()) l.addView(JTools.para(c, J.s(srv, "description"), true));
            l.addView(next("Get started"), Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        } else if (s.equals("rules")) {
            title.setText("Server rules");
            l.addView(title);
            l.addView(JTools.para(c, "Please read and agree to the rules before continuing.", true));
            LinearLayout card = Ui.card(c);
            card.addView(JTools.para(c, J.s(srv, "onboarding_rules"), false));
            l.addView(card);
            final TextView btn = next("I agree");
            btn.setAlpha(rulesOk ? 1f : 0.45f);
            CheckBox cb = new CheckBox(c);
            cb.setText("I have read and agree to the server rules.");
            cb.setTextColor(Ui.TXT);
            cb.setChecked(rulesOk);
            cb.setOnCheckedChangeListener((b, on) -> { rulesOk = on; btn.setAlpha(on ? 1f : 0.45f); });
            l.addView(cb, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 4, 0, 10));
            btn.setOnClickListener(v -> { if (!rulesOk) { toast("Please agree to the rules to continue."); return; } at++; render(); });
            l.addView(btn);
        } else if (s.equals("roles")) {
            title.setText("Pick your roles");
            l.addView(title);
            l.addView(JTools.para(c, "Select the roles that describe you. You can change these later.", true));
            JSONArray ra = srv.optJSONArray("onboarding_roles");
            LinearLayout wrap = Ui.vbox(c);
            for (int i = 0; ra != null && i < ra.length(); i++) {
                Object o = ra.opt(i);
                final String key = o instanceof JSONObject ? (J.s((JSONObject) o, "name").isEmpty() ? J.s((JSONObject) o, "id") : J.s((JSONObject) o, "name")) : String.valueOf(o);
                if (key.isEmpty() || key.equals("null")) continue;
                final TextView chip = Ui.chip(c, key, roles.contains(key));
                chip.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
                chip.setOnClickListener(v -> { if (!roles.remove(key)) roles.add(key); render(); });
                wrap.addView(chip);
            }
            l.addView(wrap);
            l.addView(next("Continue"), Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
            TextView skip = Ui.button(c, "Skip", 1);
            skip.setOnClickListener(v -> { roles.clear(); at++; render(); });
            l.addView(skip);
        } else {
            title.setText("Finishing up");
            l.addView(title);
            l.addView(Ui.loading(c));
            holder.addView(scroll(l));
            finish();
            return;
        }
        holder.addView(scroll(l));
    }

    private TextView next(String label) {
        TextView b = Ui.button(c, label, 0);
        b.setOnClickListener(v -> { at++; render(); });
        return b;
    }

    private void finish() {
        final String id = J.s(srv, "id"), name = sname();
        final JSONArray rr = new JSONArray();
        for (String r : roles) rr.put(r);
        final MainActivity act = a;
        async(() -> { Api.rpc("complete_onboarding", new JSONObject().put("p_server_id", id).put("p_roles", rr)); return Boolean.TRUE; }, (v, e) -> {
            if (e != null) {
                holder.removeAllViews();
                LinearLayout l = col();
                l.addView(Ui.state(c, "alert", "Something went wrong", msg(e)));
                TextView retry = Ui.button(c, "Try again", 0);
                retry.setOnClickListener(x -> render());
                l.addView(retry);
                holder.addView(scroll(l));
                return;
            }
            act.popPage();
            act.push(new ServerScreen(id, name));
        });
    }
}

/* ───────────────────────── Invite links ───────────────────────── */

final class InviteScreen extends Screen {
    private final String code;
    private FrameLayout holder;
    private JSONObject pv;
    private String error = "";
    private boolean loading = true, joining;

    InviteScreen(String code) { this.code = code; }
    @Override String title() { return "Server invite"; }
    @Override View build() {
        holder = new FrameLayout(c);
        render();
        async(() -> {
            String raw = Api.rpc("get_invite_preview", new JSONObject().put("p_code", code));
            return raw.startsWith("{") ? new JSONObject(raw) : null;
        }, (o, e) -> {
            loading = false;
            if (e != null || o == null) error = e != null && !(e instanceof Api.ApiError) ? msg(e) : "This invite does not exist, has expired or has reached its limit.";
            else pv = o;
            render();
        });
        return holder;
    }
    @Override void onAuth() { if (holder != null) render(); }

    private void render() {
        holder.removeAllViews();
        LinearLayout l = col();
        if (loading) { l.addView(Ui.loading(c)); holder.addView(scroll(l)); return; }
        if (pv == null) {
            l.addView(Ui.state(c, "alert", "Invite unavailable", error));
            TextView b = Ui.button(c, "Browse servers", 1);
            b.setOnClickListener(v -> { a.popPage(); a.push(new ServerBrowseScreen()); });
            l.addView(b);
            holder.addView(scroll(l));
            return;
        }
        final String name = J.s(pv, "name", "Server"), sid = J.s(pv, "server_id");
        LinearLayout card = Ui.card(c);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(Ui.icon(c, "users", 40, Ui.ACC), Ui.lp(Ui.dp(40), Ui.dp(40), 0, 4, 0, 10));
        TextView t = Ui.text(c, name, 22, Ui.TXT, true);
        t.setGravity(Gravity.CENTER);
        card.addView(t);
        if (!J.s(pv, "description").isEmpty()) { TextView d = JTools.para(c, J.s(pv, "description"), true); d.setGravity(Gravity.CENTER); card.addView(d); }
        TextView meta = Ui.text(c, pv.optLong("member_count", 0) + " members" + (pv.optBoolean("verified", false) ? "  ·  Verified" : ""), 13, Ui.MUT, false);
        meta.setGravity(Gravity.CENTER);
        card.addView(meta, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));
        l.addView(card);
        JSONArray ch = pv.optJSONArray("channels");
        if (ch != null && ch.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < ch.length() && i < 8; i++) { if (i > 0) sb.append("   "); sb.append("# ").append(ch.optString(i)); }
            l.addView(Ui.label(c, "Channels"));
            l.addView(JTools.para(c, sb.toString(), true));
        }
        if (!J.s(pv, "rules").isEmpty()) { l.addView(Ui.label(c, "Server rules")); l.addView(JTools.para(c, J.s(pv, "rules"), true)); }

        if (!Auth.signedIn()) {
            l.addView(AuthView.build(this, "Sign in to join " + name + "."));
        } else if (pv.optBoolean("is_member", false)) {
            TextView open = Ui.button(c, "Open server", 0);
            open.setOnClickListener(v -> { MainActivity act = a; act.popPage(); ServerFlow.enter(act, sid, name); });
            l.addView(open);
        } else {
            final TextView join = Ui.button(c, joining ? "Joining…" : "Accept invite", 0);
            join.setOnClickListener(v -> {
                if (joining) return;
                joining = true; join.setText("Joining…");
                final MainActivity act = a;
                async(() -> {
                    String raw = Api.rpc("join_server_by_invite", new JSONObject().put("p_code", code));
                    return raw.startsWith("{") ? new JSONObject(raw) : new JSONObject();
                }, (r, e) -> {
                    joining = false;
                    if (e != null) { join.setText("Accept invite"); toast(msg(e)); return; }
                    String id = J.s(r, "server_id", sid);
                    act.popPage();
                    ServerFlow.enter(act, id, name);
                });
            });
            l.addView(join);
        }
        holder.addView(scroll(l));
    }
}

/* ───────────────────────── Discover servers ───────────────────────── */

final class ServerBrowseScreen extends Screen {
    private String query = "", category = "";
    private LinearLayout list, cats;
    private final List<String> catNames = new ArrayList<>();
    private int req;

    @Override String title() { return "Discover"; }

    @Override View build() {
        LinearLayout l = col();
        final EditText q = Ui.input(c, "Search servers");
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        q.setOnEditorActionListener((v, id, ev) -> { query = q.getText().toString().trim(); load(); return true; });
        l.addView(q);
        cats = Ui.hbox(c);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(cats);
        l.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        TextView inv = Ui.button(c, "Have an invite code?", 3);
        inv.setOnClickListener(v -> askInvite());
        l.addView(inv);
        list = Ui.vbox(c);
        l.addView(list);
        load();
        return scroll(l);
    }

    private void drawCats() {
        cats.removeAllViews();
        TextView all = Ui.chip(c, "All", category.isEmpty());
        all.setOnClickListener(v -> { category = ""; drawCats(); load(); });
        cats.addView(all);
        for (final String n : catNames) {
            TextView ch = Ui.chip(c, n, n.equals(category));
            ch.setOnClickListener(v -> { category = n; drawCats(); load(); });
            cats.addView(ch);
        }
    }

    private void load() {
        final int my = ++req;
        list.removeAllViews();
        list.addView(Ui.loading(c));
        final String qq = query, cc = category;
        async(() -> {
            JSONObject args = new JSONObject().put("p_query", qq.isEmpty() ? JSONObject.NULL : qq).put("p_category", cc.isEmpty() ? JSONObject.NULL : cc).put("p_limit", 100).put("p_offset", 0);
            String raw = Api.rpc("discover_servers", args);
            return raw.startsWith("[") ? new JSONArray(raw) : new JSONArray();
        }, (rows, e) -> {
            if (my != req) return;
            list.removeAllViews();
            if (e != null) { list.addView(Ui.state(c, "alert", "Couldn't load servers", msg(e))); return; }
            if (catNames.isEmpty() && category.isEmpty() && query.isEmpty()) {
                for (int i = 0; i < rows.length(); i++) { String n = J.s(rows.optJSONObject(i), "category"); if (!n.isEmpty() && !catNames.contains(n)) catNames.add(n); }
                java.util.Collections.sort(catNames);
                drawCats();
            } else if (cats.getChildCount() == 0) drawCats();
            if (rows.length() == 0) { list.addView(Ui.state(c, "compass", "No servers found", "Try a different search or category.")); return; }
            for (int i = 0; i < rows.length(); i++) {
                final JSONObject o = rows.optJSONObject(i);
                if (o == null) continue;
                final String sname = J.s(o, "name", "Server"), sid = J.s(o, "id");
                final boolean member = o.optBoolean("is_member", false), pass = o.optBoolean("has_passcode", false);
                LinearLayout r = Ui.vbox(c);
                r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
                r.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
                r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 9));
                String badge = (o.optBoolean("featured", false) ? "  ·  Featured" : "") + (o.optBoolean("verified", false) ? "  ·  Verified" : "");
                r.addView(Ui.text(c, sname, 15.5f, Ui.TXT, true));
                if (!J.s(o, "description").isEmpty()) r.addView(Rows.clamp(Ui.text(c, J.s(o, "description"), 12.5f, Ui.MUT, false), 2));
                String state = member ? "Joined" : pass ? "Passcode needed" : "Open to join";
                r.addView(Ui.text(c, o.optLong("member_count", 0) + " members  ·  " + state + badge, 12, member ? Ui.OK : Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 5, 0, 0));
                r.setClickable(true);
                r.setOnClickListener(v -> open(sid, sname, member, pass));
                list.addView(r);
            }
        });
    }

    private void askInvite() {
        final EditText code = Ui.input(c, "Invite code or link");
        LinearLayout w = Ui.vbox(c); w.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0); w.addView(code);
        new Popup.Builder(a).setTitle("Join with an invite").setView(w).setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", (d, x) -> {
                String v = code.getText().toString().trim();
                int i = v.lastIndexOf("/invite/");
                if (i >= 0) v = v.substring(i + 8);
                int q = v.indexOf('?'); if (q >= 0) v = v.substring(0, q);
                if (v.endsWith("/")) v = v.substring(0, v.length() - 1);
                if (v.isEmpty()) { toast("Enter an invite code."); return; }
                a.push(new InviteScreen(v));
            }).show();
    }

    private void open(final String sid, final String sname, boolean member, boolean pass) {
        if (!Auth.signedIn()) { toast("Sign in to join servers."); return; }
        if (member) { ServerFlow.enter(a, sid, sname); return; }
        if (!pass) { join(sid, sname, null); return; }
        final EditText code = Ui.input(c, "Passcode");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout w = Ui.vbox(c); w.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0); w.addView(code);
        new Popup.Builder(a).setTitle("Join " + sname).setView(w).setNegativeButton("Cancel", null)
            .setPositiveButton("Join", (d, x) -> join(sid, sname, code.getText().toString().trim())).show();
    }

    private void join(final String sid, final String sname, final String passcode) {
        final MainActivity act = a;
        async(() -> {
            if (passcode == null) { Api.rpc("join_server", new JSONObject().put("p_server_id", sid)); return Boolean.TRUE; }
            String r = Api.rpc("join_server_with_passcode", new JSONObject().put("p_server_id", sid).put("p_passcode", passcode));
            if (r.equals("false")) throw new Exception("That passcode isn't right.");
            return Boolean.TRUE;
        }, (r, e) -> {
            if (e != null) { toast(msg(e)); return; }
            toast("Joined " + sname);
            act.popPage();
            ServerFlow.enter(act, sid, sname);
        });
    }
}

/* ───────────────────────── Notifications ───────────────────────── */

final class NotificationsScreen extends Screen {
    private FrameLayout holder;
    private final List<JSONObject> rows = new ArrayList<>();
    private JSONObject settings = new JSONObject();
    private String filter = "all";
    private boolean loaded, failed;
    private String failMsg = "";

    @Override String title() { return "Notifications"; }
    @Override View build() { holder = new FrameLayout(c); render(); if (Auth.signedIn()) load(); return holder; }
    @Override void onAuth() { loaded = false; if (holder != null) { render(); if (Auth.signedIn()) load(); } }
    @Override void onShow() { if (Auth.signedIn() && loaded) load(); }

    private static String cat(JSONObject o) {
        String t = J.s(o, "room_type");
        return t.equals("stock") ? "stocks" : t.equals("news") ? "news" : "chat";
    }
    private static boolean unread(JSONObject o) { return o.optInt("count", 0) > 0 || !o.optBoolean("is_read", true); }
    private boolean enabled(String category) {
        if (!settings.optBoolean("enabled", true)) return false;
        if (category.equals("stocks")) return settings.optBoolean("stocks_enabled", true);
        if (category.equals("news")) return settings.optBoolean("news_enabled", true);
        return settings.optBoolean("chat_enabled", true);
    }

    private void load() {
        async(() -> {
            JSONArray sset = Api.rest("GET", "user_notification_settings?select=enabled,chat_enabled,stocks_enabled,news_enabled,stock_threshold&user_id=eq." + Http.enc(Auth.userId), null, true);
            JSONArray n = Api.rest("GET", "chat_notifications?select=id,room_type,room_id,count,updated_at,notif_type,title,body,link,is_read&user_id=eq." + Http.enc(Auth.userId) + "&order=updated_at.desc&limit=100", null, true);
            return new Object[]{sset.length() > 0 ? sset.getJSONObject(0) : new JSONObject(), n};
        }, (r, e) -> {
            loaded = true;
            if (e != null) { failed = true; failMsg = msg(e); render(); return; }
            failed = false;
            settings = (JSONObject) r[0];
            rows.clear();
            JSONArray n = (JSONArray) r[1];
            for (int i = 0; i < n.length(); i++) { JSONObject o = n.optJSONObject(i); if (o != null) rows.add(o); }
            render();
        });
    }

    private void render() {
        holder.removeAllViews();
        LinearLayout l = col();
        if (!Auth.signedIn()) {
            l.addView(Ui.state(c, "bell", "Sign in to see notifications", "Chat, stock and news updates show up here once you sign in."));
            l.addView(AuthView.build(this, "Sign in to view notifications."));
            holder.addView(scroll(l));
            return;
        }
        if (!loaded) { l.addView(Ui.loading(c)); holder.addView(scroll(l)); return; }
        if (failed) {
            l.addView(Ui.state(c, "alert", "Couldn't load notifications", failMsg));
            TextView retry = Ui.button(c, "Try again", 1);
            retry.setOnClickListener(v -> { loaded = false; render(); load(); });
            l.addView(retry);
            holder.addView(scroll(l));
            return;
        }

        int unreadCount = 0;
        for (JSONObject o : rows) if (unread(o) && enabled(cat(o))) unreadCount++;
        LinearLayout top = Ui.hbox(c);
        top.addView(Ui.text(c, unreadCount + " unread", 14, Ui.MUT, true), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView all = Ui.chip(c, "Mark all read", false);
        all.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 0));
        all.setOnClickListener(v -> markAll());
        top.addView(all);
        l.addView(top, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));

        LinearLayout tabs = Ui.hbox(c);
        String[][] t = {{"all", "All"}, {"chat", "Chat"}, {"stocks", "Stocks"}, {"news", "News"}};
        for (final String[] x : t) {
            TextView ch = Ui.chip(c, x[1], filter.equals(x[0]));
            ch.setOnClickListener(v -> { filter = x[0]; render(); });
            tabs.addView(ch);
        }
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(tabs);
        l.addView(hs, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));

        int shown = 0;
        for (final JSONObject o : rows) {
            if (!filter.equals("all") && !cat(o).equals(filter)) continue;
            shown++;
            final boolean un = unread(o);
            LinearLayout r = Ui.vbox(c);
            r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, un ? Ui.ACC : Ui.LINE)));
            r.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
            String title = J.s(o, "title");
            if (title.isEmpty()) title = J.s(o, "notif_type").equals("dm_message") ? "New direct message" : "Notification";
            int n = o.optInt("count", 0);
            if (n > 1 && cat(o).equals("chat")) title += "  ·  " + n + " new messages";
            r.addView(Ui.text(c, title, 15, Ui.TXT, true));
            if (!J.s(o, "body").isEmpty()) r.addView(Rows.clamp(Ui.text(c, J.s(o, "body"), 13, Ui.MUT, false), 2));
            r.addView(Ui.text(c, JTools.timeAgo(J.s(o, "updated_at")) + (un ? "  ·  unread" : ""), 11.5f, un ? Ui.ACC : Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
            r.setClickable(true);
            r.setOnClickListener(v -> openNote(o));
            l.addView(r);
        }
        if (shown == 0) l.addView(Ui.state(c, "bell", "You're all caught up", "New chat, stock and news updates will show here."));

        l.addView(Ui.label(c, "Notification settings"));
        LinearLayout card = Ui.card(c);
        card.addView(JTools.switchRow(c, "Notifications", "Turn everything on or off", settings.optBoolean("enabled", true), (b, on) -> save("enabled", on)));
        card.addView(JTools.switchRow(c, "Chat", "Direct messages and server activity", settings.optBoolean("chat_enabled", true), (b, on) -> save("chat_enabled", on)));
        card.addView(JTools.switchRow(c, "Stocks", "Moves in your bookmarked stocks", settings.optBoolean("stocks_enabled", true), (b, on) -> save("stocks_enabled", on)));
        card.addView(JTools.switchRow(c, "News", "New stories from your feeds", settings.optBoolean("news_enabled", true), (b, on) -> save("news_enabled", on)));
        card.addView(Ui.text(c, "Stock alert threshold", 13, Ui.MUT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 6));
        LinearLayout th = Ui.hbox(c);
        double cur = settings.optDouble("stock_threshold", 3);
        for (final double v : new double[]{1, 2, 3, 5, 10}) {
            TextView ch = Ui.chip(c, ((int) v) + "%", Math.abs(cur - v) < 0.01);
            ch.setOnClickListener(x -> save("stock_threshold", v));
            th.addView(ch);
        }
        card.addView(th);
        l.addView(card);
        l.addView(JTools.para(c, "Alerts appear here and on 360.com while you use them. Your phone's own notification sound and banners are controlled in Android settings.", true));
        holder.addView(scroll(l));
    }

    private void save(final String key, final Object val) {
        try { settings.put(key, val); } catch (Exception ignored) { }
        async(() -> {
            JSONObject body = new JSONObject().put(key, val).put("updated_at", NoteTime.iso());
            JSONArray upd = Api.rest("PATCH", "user_notification_settings?user_id=eq." + Http.enc(Auth.userId), body, true);
            if (upd.length() == 0) {
                JSONObject ins = new JSONObject().put("user_id", Auth.userId).put("enabled", settings.optBoolean("enabled", true)).put("chat_enabled", settings.optBoolean("chat_enabled", true))
                    .put("stocks_enabled", settings.optBoolean("stocks_enabled", true)).put("news_enabled", settings.optBoolean("news_enabled", true)).put("stock_threshold", settings.optDouble("stock_threshold", 3));
                Api.rest("POST", "user_notification_settings", ins, false);
            }
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast("Couldn't save: " + msg(e)); render(); });
    }

    private void markAll() {
        async(() -> {
            Api.rest("PATCH", "chat_notifications?user_id=eq." + Http.enc(Auth.userId) + "&or=(is_read.eq.false,count.gt.0)", new JSONObject().put("is_read", true).put("count", 0).put("updated_at", NoteTime.iso()), false);
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast(msg(e)); else load(); });
    }

    private void openNote(final JSONObject o) {
        final String id = J.s(o, "id");
        if (!id.isEmpty() && unread(o)) {
            async(() -> { Api.rest("PATCH", "chat_notifications?id=eq." + Http.enc(id) + "&user_id=eq." + Http.enc(Auth.userId), new JSONObject().put("is_read", true).put("count", 0).put("updated_at", NoteTime.iso()), false); return Boolean.TRUE; }, (r, e) -> load());
        }
        String k = cat(o);
        if (k.equals("stocks")) a.push(Tiles.make(2));
        else if (k.equals("news")) { String link = J.s(o, "link"); if (link.startsWith("https://")) JTools.openUrl(c, link); else a.push(Tiles.make(1)); }
        else a.push(new ChatHomeScreen());
    }
}

/* ───────────────────────── "Sign in with 360" consent ───────────────────────── */

final class ConsentScreen extends Screen {
    private final Uri uri;
    private boolean busy;
    private String err = "";
    private FrameLayout holder;

    ConsentScreen(Uri uri) { this.uri = uri; }
    @Override String title() { return "Sign in with 360"; }
    @Override View build() { holder = new FrameLayout(c); render(); return holder; }
    @Override void onAuth() { if (holder != null) render(); }

    private String q(String k, String d) { String v = uri.getQueryParameter(k); return v == null || v.isEmpty() ? d : v; }

    private void render() {
        holder.removeAllViews();
        LinearLayout l = col();
        final String state = q("state", ""), client = q("client_id", ""), app = q("app_name", "An application");
        if (state.isEmpty() || client.isEmpty()) {
            l.addView(Ui.state(c, "alert", "Invalid request", "This link is missing information, so nothing was shared."));
            holder.addView(scroll(l));
            return;
        }
        LinearLayout head = Ui.card(c);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView badge = Ui.text(c, app.substring(0, 1).toUpperCase(), 26, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(Ui.shape(Ui.ACC, 16, 0));
        head.addView(badge, Ui.lp(Ui.dp(56), Ui.dp(56), 0, 4, 0, 10));
        TextView name = Ui.text(c, app, 20, Ui.TXT, true);
        name.setGravity(Gravity.CENTER);
        head.addView(name);
        String host = client;
        try { String h = q("homepage", ""); if (!h.isEmpty()) host = Uri.parse(h).getHost(); } catch (Exception ignored) { }
        TextView hs = Ui.text(c, host == null ? client : host, 12.5f, Ui.MUT, false);
        hs.setGravity(Gravity.CENTER);
        head.addView(hs);
        l.addView(head);

        if (!Auth.signedIn()) {
            l.addView(AuthView.build(this, "Sign in to 360 to continue."));
            holder.addView(scroll(l));
            return;
        }
        l.addView(JTools.para(c, app + " is asking to access:", false));
        String[] scopes = q("scope", "profile").split(" ");
        for (String s : scopes) {
            String[] m = meta(s);
            if (m == null) continue;
            LinearLayout card = Ui.card(c);
            card.addView(Ui.text(c, m[0], 14.5f, Ui.TXT, true));
            card.addView(Ui.text(c, m[1], 12.5f, Ui.MUT, false));
            l.addView(card);
        }
        l.addView(JTools.para(c, "By approving, you let " + app + " use these details from your 360 account. You can stop this later from your account settings.", true));
        if (!err.isEmpty()) { TextView e = Ui.text(c, err, 13, Ui.BAD, false); l.addView(e, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 8)); }
        TextView ok = Ui.button(c, busy ? "Approving…" : "Approve", 0);
        ok.setOnClickListener(v -> approve(state));
        TextView no = Ui.button(c, "Cancel", 1);
        no.setOnClickListener(v -> deny(state));
        l.addView(ok); l.addView(no);
        holder.addView(scroll(l));
    }

    private static String[] meta(String s) {
        switch (s) {
            case "openid": return new String[]{"Your identity", "A unique identifier for your account."};
            case "profile": return new String[]{"Your profile", "Username, display name and avatar."};
            case "email": return new String[]{"Email address", "Your primary email and verification status."};
            case "premium": return new String[]{"Membership tier", "Whether you have a 360 Premium subscription."};
            case "dev": return new String[]{"Dev Suite access", "Whether your account has Dev Suite enabled."};
            default: return null;
        }
    }

    private void deny(String state) {
        String ru = q("redirect_uri", "");
        if (ru.startsWith("https://")) {
            Uri.Builder b = Uri.parse(ru).buildUpon().appendQueryParameter("error", "access_denied").appendQueryParameter("error_description", "The user cancelled the request.");
            if (!state.isEmpty()) b.appendQueryParameter("state", state);
            JTools.openUrl(c, b.build().toString());
        }
        a.popPage(true);
    }

    private void approve(final String state) {
        if (busy) return;
        busy = true; err = ""; render();
        async(() -> {
            Auth.refreshIfNeeded();
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(JTools.SITE + "/oauth/consent/approve").openConnection();
            try {
                h.setRequestMethod("POST");
                h.setInstanceFollowRedirects(false);
                h.setConnectTimeout(15000); h.setReadTimeout(20000);
                h.setRequestProperty("Content-Type", "application/json");
                h.setDoOutput(true);
                byte[] body = new JSONObject().put("state", state).put("supabase_access_token", Auth.access).toString().getBytes("UTF-8");
                h.getOutputStream().write(body);
                int code = h.getResponseCode();
                String loc = h.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null) return loc;
                java.io.InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                String text = in == null ? "" : Http.readAll(in).trim();
                if (text.startsWith("{")) {
                    JSONObject j = new JSONObject(text);
                    String rt = J.s(j, "redirect_to");
                    if (!rt.isEmpty()) return rt;
                    String d = J.s(j, "error_description", J.s(j, "error"));
                    throw new Exception(d.isEmpty() ? "Approval failed." : d);
                }
                if (text.startsWith("http")) return text;
                throw new Exception("Approval failed. Unexpected response.");
            } finally { h.disconnect(); }
        }, (url, e) -> {
            busy = false;
            if (e != null) { err = msg(e); render(); return; }
            JTools.openUrl(c, url);
            a.popPage(true);
        });
    }
}
