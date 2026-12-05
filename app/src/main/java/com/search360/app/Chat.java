package com.search360.app;

import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Same profanity filter the website applies before a message is sent (word list + leetspeak + separators). */
final class ChatFilter {
    private static final Pattern[] PATTERNS;
    static {
        String[] words = {"fuck", "shit", "bitch", "cunt", "bastard"};
        String[] extra = {"\\bd[i1!][ck]+\\b", "\\bn[i1!][g9]{2}[e3]r\\b", "\\bn[i1!][g9]{2}[a4]\\b", "\\bf[a4][g9]{2}[o0][t7]\\b", "\\bputa\\b", "\\bkurwa\\b", "\\bmerda\\b", "\\bcazzo\\b"};
        PATTERNS = new Pattern[words.length + extra.length];
        int i = 0;
        for (String w : words) PATTERNS[i++] = Pattern.compile("(?<![a-z])" + leet(w) + "(?![a-z])", Pattern.CASE_INSENSITIVE);
        for (String e : extra) PATTERNS[i++] = Pattern.compile(e, Pattern.CASE_INSENSITIVE);
    }
    private static String leet(String w) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            String cls;
            switch (w.charAt(i)) {
                case 'a': cls = "[a4@]"; break; case 'b': cls = "[b8]"; break; case 'c': cls = "[ck(]"; break; case 'e': cls = "[e3]"; break;
                case 'g': cls = "[g9]"; break; case 'h': cls = "[h#]"; break; case 'i': cls = "[i1!|]"; break; case 'k': cls = "[kc]"; break;
                case 'l': cls = "[l1|]"; break; case 'o': cls = "[o0]"; break; case 's': cls = "[s5$]"; break; case 't': cls = "[t7+]"; break;
                case 'u': cls = "[uv]"; break; case 'v': cls = "[vu]"; break;
                default: cls = String.valueOf(w.charAt(i));
            }
            if (i > 0) sb.append("[\\s_.\\-*]*");
            sb.append(cls);
        }
        return sb.toString();
    }
    static String filter(String t) {
        if (t == null || t.isEmpty()) return t;
        String o = t;
        for (Pattern p : PATTERNS) {
            Matcher m = p.matcher(o);
            StringBuffer sb = new StringBuffer();
            while (m.find()) { StringBuilder st = new StringBuilder(); for (int i = 0; i < m.group().length(); i++) st.append('*'); m.appendReplacement(sb, Matcher.quoteReplacement(st.toString())); }
            m.appendTail(sb);
            o = sb.toString();
        }
        return o;
    }
}

final class Chat {
    static JSONObject me;           // cached profile row

    /** Null if the user may post, otherwise the reason (mirrors the website's checks). */
    static String blockReason(JSONObject p) {
        if (p == null) return null;
        if (p.optBoolean("banned")) return "Your account is banned from chat.";
        String mu = J.s(p, "muted_until");
        java.util.Date d = Fmt.parse(mu);
        if (d != null && d.getTime() > System.currentTimeMillis()) return "You are muted until " + Fmt.full(mu) + ".";
        if (p.has("age_verified") && !p.isNull("age_verified") && !p.optBoolean("age_verified", true)) return "Verify your age on the 360 website to use chat.";
        return null;
    }

    static void profile(final Screen s, final Http.Cb<JSONObject> cb) {
        if (me != null) { cb.done(me, null); return; }
        s.async(() -> {
            JSONArray r = Api.rest("GET", "profiles?select=*&id=eq." + Http.enc(Auth.userId) + "&limit=1", null, true);
            JSONObject p = r.length() > 0 ? r.getJSONObject(0) : new JSONObject();
            me = p;
            return p;
        }, cb);
    }

    static String displayName(JSONObject p) {
        String n = J.s(p, "username");
        if (n.isEmpty()) n = (J.s(p, "first_name") + " " + J.s(p, "last_name")).trim();
        if (n.isEmpty() && Auth.email != null) n = Auth.email.contains("@") ? Auth.email.substring(0, Auth.email.indexOf('@')) : Auth.email;
        return n.isEmpty() ? "user" : n;
    }

    /** The columns every message row carries (same as the website's insert). */
    static JSONObject base(JSONObject p, String text) throws Exception {
        String av = J.s(p, "avatar_url"), tag = J.s(p, "tag");
        return new JSONObject().put("user_id", Auth.userId).put("username", displayName(p))
            .put("avatar_url", av.isEmpty() ? JSONObject.NULL : av).put("tag", tag.isEmpty() ? JSONObject.NULL : tag)
            .put("role", J.s(p, "role", "user")).put("text", text);
    }

    /** What a room is and how its messages are scoped, exactly as on the website. */
    static final class Room {
        static final int PUBLIC = 0, SERVER = 1, CHANNEL = 2, DM = 3;
        final int kind; final String id, title;
        Room(int kind, String id, String title) { this.kind = kind; this.id = id; this.title = title; }
        String table() { return kind == DM ? "dm_messages" : "messages"; }
        /** Filter sets, most precise first; later ones drop columns an older database might not have. */
        String[] scopes() {
            switch (kind) {
                case DM: return new String[]{"dm_id=eq." + J.enc(id) + "&deleted_at=is.null", "dm_id=eq." + J.enc(id)};
                case CHANNEL: return new String[]{"channel_id=eq." + J.enc(id) + "&thread_id=is.null&deleted_at=is.null", "channel_id=eq." + J.enc(id) + "&deleted_at=is.null", "channel_id=eq." + J.enc(id)};
                case SERVER: return new String[]{"server_id=eq." + J.enc(id) + "&channel_id=is.null&thread_id=is.null&deleted_at=is.null", "server_id=eq." + J.enc(id) + "&channel_id=is.null&deleted_at=is.null", "server_id=eq." + J.enc(id) + "&channel_id=is.null"};
                default: return new String[]{"channel_id=is.null&server_id=is.null&dm_id=is.null&thread_id=is.null&deleted_at=is.null", "channel_id=is.null&server_id=is.null&thread_id=is.null&deleted_at=is.null", "channel_id=is.null&server_id=is.null&deleted_at=is.null", "channel_id=is.null&server_id=is.null"};
            }
        }
        void scope(JSONObject row) throws Exception {
            if (kind == DM) row.put("dm_id", id); else if (kind == CHANNEL) row.put("channel_id", id); else if (kind == SERVER) row.put("server_id", id);
        }
    }
}

final class ChatHomeScreen extends Screen {
    private FrameLayout holder;
    @Override String title() { return "Chat"; }
    @Override View build() { holder = new FrameLayout(c); render(); return holder; }
    @Override void onAuth() { Chat.me = null; if (holder != null) render(); }
    @Override void onShow() { if (Auth.signedIn() && holder != null && holder.getChildCount() > 0) render(); }

    private void render() {
        holder.removeAllViews();
        LinearLayout l = col();
        if (!Auth.signedIn()) { l.addView(AuthView.build(this, "Sign in to join conversations.")); holder.addView(scroll(l)); return; }

        LinearLayout head = Ui.hbox(c);
        head.addView(Ui.label(c, "Direct messages"), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView nu = Ui.chip(c, "New message", true);
        nu.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 0));
        nu.setOnClickListener(v -> newDm());
        head.addView(nu);
        l.addView(head);
        final LinearLayout dms = Ui.vbox(c);
        dms.addView(Ui.loading(c));
        l.addView(dms);

        LinearLayout rh = Ui.hbox(c);
        rh.addView(Ui.label(c, "Rooms"), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView disc = Ui.chip(c, "Discover", false);
        disc.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 6, 0));
        disc.setOnClickListener(v -> a.push(new ServerBrowseScreen()));
        rh.addView(disc);
        TextView mk = Ui.chip(c, "New server", true);
        mk.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 0, 0));
        mk.setOnClickListener(v -> createServer());
        rh.addView(mk);
        l.addView(rh);
        l.addView(roomRow("General", "Everyone on 360", "hash", () -> a.push(new ChatRoomScreen(new Chat.Room(Chat.Room.PUBLIC, null, "General")))));
        final LinearLayout servers = Ui.vbox(c);
        servers.addView(Ui.loading(c));
        l.addView(servers);
        holder.addView(scroll(l));
        loadDms(dms);
        loadServers(servers);
    }

    private void createServer() {
        final EditText name = Ui.input(c, "Server name"), desc = Ui.input(c, "Description (optional)");
        LinearLayout w = Ui.vbox(c); w.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        w.addView(name); w.addView(desc, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
        new android.app.AlertDialog.Builder(a).setTitle("New server").setView(w).setNegativeButton("Cancel", null).setPositiveButton("Create", (d, x) -> {
            final String n = name.getText().toString().trim();
            if (n.isEmpty()) { toast("Name required."); return; }
            final String ds = desc.getText().toString().trim();
            async(() -> {
                JSONObject args = new JSONObject().put("p_name", n).put("p_description", ds.isEmpty() ? JSONObject.NULL : ds)
                    .put("p_icon", "\uD83C\uDF10").put("p_passcode", JSONObject.NULL).put("p_is_public", false).put("p_category", "General").put("p_enable_carlos", false);
                String raw = Api.rpc("create_server", args);
                JSONObject made = raw.startsWith("{") ? new JSONObject(raw) : new JSONObject();
                return J.s(made, "id");
            }, (id, e) -> {
                if (e != null) { toast("Couldn't create server: " + msg(e)); return; }
                toast("Server created");
                if (!id.isEmpty()) a.push(new ServerScreen(id, n)); else render();
            });
        }).show();
    }

    private void loadServers(final LinearLayout list) {
        async(() -> {
            JSONArray mem = Api.rest("GET", "server_members?select=server_id&user_id=eq." + Http.enc(Auth.userId), null, true);
            if (mem.length() == 0) return new JSONArray();
            StringBuilder ids = new StringBuilder();
            for (int i = 0; i < mem.length(); i++) { if (i > 0) ids.append(','); ids.append(mem.getJSONObject(i).getString("server_id")); }
            return Api.rest("GET", "servers?select=*&id=in.(" + ids + ")", null, true);
        }, (rows, e) -> {
            list.removeAllViews();
            if (e != null) { list.addView(Ui.state(c, "alert", "Couldn't load servers", msg(e))); return; }
            if (rows.length() == 0) { list.addView(Ui.text(c, "You haven't joined any servers yet. Tap Discover to find public ones.", 12.5f, Ui.MUT, false)); return; }
            for (int i = 0; i < rows.length(); i++) {
                final JSONObject o = rows.optJSONObject(i);
                if (o == null) continue;
                final String name = J.s(o, "name", "Server"), id = J.s(o, "id");
                list.addView(roomRow(name, J.s(o, "description"), "users", () -> a.push(new ServerScreen(id, name))));
            }
        });
    }

    private void loadDms(final LinearLayout list) {
        async(() -> {
            JSONArray part = Api.rest("GET", "dm_participants?select=dm_id&user_id=eq." + Http.enc(Auth.userId), null, true);
            if (part.length() == 0) return new JSONArray[]{new JSONArray(), new JSONArray()};
            StringBuilder ids = new StringBuilder();
            for (int i = 0; i < part.length(); i++) { if (i > 0) ids.append(','); ids.append(part.getJSONObject(i).getString("dm_id")); }
            JSONArray dms = Api.rest("GET", "direct_messages?select=*&id=in.(" + ids + ")&order=updated_at.desc", null, true);
            Set<String> peers = new HashSet<>();
            for (int i = 0; i < dms.length(); i++) {
                JSONObject d = dms.getJSONObject(i);
                String other = Auth.userId.equals(J.s(d, "user_a")) ? J.s(d, "user_b") : J.s(d, "user_a");
                if (!other.isEmpty()) peers.add(other);
            }
            JSONArray profs = new JSONArray();
            if (!peers.isEmpty()) {
                StringBuilder pi = new StringBuilder();
                for (String p : peers) { if (pi.length() > 0) pi.append(','); pi.append(p); }
                profs = Api.rest("GET", "profiles?select=id,username,avatar_url,first_name,last_name&id=in.(" + pi + ")", null, true);
            }
            return new JSONArray[]{dms, profs};
        }, (res, e) -> {
            list.removeAllViews();
            if (e != null) { list.addView(Ui.state(c, "alert", "Couldn't load messages", msg(e))); return; }
            Map<String, String> names = new HashMap<>();
            for (int i = 0; i < res[1].length(); i++) { JSONObject p = res[1].optJSONObject(i); if (p != null) names.put(J.s(p, "id"), Chat.displayName(p)); }
            if (res[0].length() == 0) { list.addView(Ui.text(c, "No conversations yet. Tap New message to start one.", 12.5f, Ui.MUT, false)); return; }
            for (int i = 0; i < res[0].length(); i++) {
                final JSONObject d = res[0].optJSONObject(i);
                if (d == null) continue;
                String other = Auth.userId.equals(J.s(d, "user_a")) ? J.s(d, "user_b") : J.s(d, "user_a");
                final String title = !J.s(d, "name").isEmpty() ? J.s(d, "name") : other.isEmpty() ? "Group chat" : names.containsKey(other) ? names.get(other) : "Direct message";
                final String id = J.s(d, "id");
                list.addView(roomRow(title, "Updated " + Fmt.rel(J.s(d, "updated_at")) + " ago", "chat", () -> a.push(new ChatRoomScreen(new Chat.Room(Chat.Room.DM, id, title)))));
            }
        });
    }

    /** Same flow as the website: find the person by username or email, reuse an existing DM, otherwise create one. */
    private void newDm() {
        final EditText who = Ui.input(c, "Username or email");
        LinearLayout w = Ui.vbox(c); w.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0); w.addView(who);
        new android.app.AlertDialog.Builder(a).setTitle("New message").setView(w).setNegativeButton("Cancel", null).setPositiveButton("Start chat", (d, x) -> {
            final String q = who.getText().toString().trim();
            if (q.isEmpty()) return;
            async(() -> {
                String col = q.contains("@") ? "email" : "username";
                JSONArray r = Api.rest("GET", "profiles?select=id,username,first_name,last_name&" + col + "=ilike." + Http.enc(q) + "&limit=1", null, true);
                if (r.length() == 0) throw new Exception("No user found for \"" + q + "\".");
                JSONObject other = r.getJSONObject(0);
                String oid = J.s(other, "id");
                if (oid.equals(Auth.userId)) throw new Exception("You can't message yourself.");
                String me = Auth.userId;
                String cond = "(and(user_a.eq." + me + ",user_b.eq." + oid + "),and(user_a.eq." + oid + ",user_b.eq." + me + "))";
                JSONArray ex = Api.rest("GET", "direct_messages?select=id&or=" + Http.enc(cond) + "&limit=1", null, true);
                String dmId;
                if (ex.length() > 0) dmId = ex.getJSONObject(0).getString("id");
                else {
                    JSONArray created = Api.rest("POST", "direct_messages", new JSONObject().put("user_a", me).put("user_b", oid).put("created_by", me), true);
                    dmId = created.getJSONObject(0).getString("id");
                    JSONArray parts = new JSONArray().put(new JSONObject().put("dm_id", dmId).put("user_id", me)).put(new JSONObject().put("dm_id", dmId).put("user_id", oid));
                    Api.rest("POST", "dm_participants", parts, false);
                }
                return new String[]{dmId, Chat.displayName(other)};
            }, (res, e) -> {
                if (e != null) { toast(msg(e)); return; }
                a.push(new ChatRoomScreen(new Chat.Room(Chat.Room.DM, res[0], res[1])));
            });
        }).show();
    }

    private View roomRow(String name, String sub, String icon, final Runnable go) {
        LinearLayout r = Ui.hbox(c);
        r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
        r.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 9));
        r.setClickable(true);
        TextView av = Ui.text(c, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(java.util.Locale.US), 17, 0xFFFFFFFF, true);
        av.setGravity(Gravity.CENTER); av.setBackground(Ui.shape(ResultUi.avatarColor(name), 14, 0));
        r.addView(av, Ui.lp(Ui.dp(42), Ui.dp(42), 0, 0, 12, 0));
        LinearLayout t = Ui.vbox(c);
        t.addView(Ui.text(c, name, 15.5f, Ui.TXT, true));
        if (!sub.isEmpty()) t.addView(Rows.clamp(Ui.text(c, sub, 12.5f, Ui.MUT, false), 1));
        r.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        r.addView(Ui.icon(c, icon, 18, Ui.MUT));
        r.setOnClickListener(v -> go.run());
        return r;
    }
}

final class ServerScreen extends Screen {
    private final String id, name;
    ServerScreen(String id, String name) { this.id = id; this.name = name; }
    @Override String title() { return name; }
    @Override View[] actions() {
        return new View[]{ Ui.iconButton(a, "users", v -> members()), Ui.iconButton(a, "sliders", v -> menu()) };
    }

    private void members() {
        async(() -> {
            JSONArray mem = Api.rest("GET", "server_members?select=user_id&server_id=eq." + Http.enc(id), null, true);
            JSONArray srv = Api.rest("GET", "servers?select=owner_id&id=eq." + Http.enc(id), null, true);
            String owner = srv.length() > 0 ? J.s(srv.getJSONObject(0), "owner_id") : "";
            if (mem.length() == 0) return new Object[]{new JSONArray(), owner};
            StringBuilder ids = new StringBuilder();
            for (int i = 0; i < mem.length(); i++) { if (i > 0) ids.append(','); ids.append(mem.getJSONObject(i).getString("user_id")); }
            return new Object[]{Api.rest("GET", "profiles?select=id,username,first_name,last_name&id=in.(" + ids + ")", null, true), owner};
        }, (res, e) -> {
            if (e != null) { toast("Couldn't load members: " + msg(e)); return; }
            JSONArray ps = (JSONArray) res[0];
            LinearLayout box = Ui.vbox(c);
            box.setPadding(Ui.dp(18), Ui.dp(8), Ui.dp(18), Ui.dp(8));
            for (int i = 0; i < ps.length(); i++) {
                JSONObject p = ps.optJSONObject(i);
                if (p == null) continue;
                boolean owner = J.s(p, "id").equals(res[1]);
                box.addView(Ui.text(c, Chat.displayName(p) + (owner ? "  (owner)" : ""), 14.5f, Ui.TXT, owner), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 6, 0, 6));
            }
            if (ps.length() == 0) box.addView(Ui.text(c, "No members found.", 13, Ui.MUT, false));
            ScrollView sv = new ScrollView(c); sv.addView(box);
            new android.app.AlertDialog.Builder(a).setTitle(ps.length() + " members").setView(sv).setPositiveButton("Close", null).show();
        });
    }

    private void menu() {
        new android.app.AlertDialog.Builder(a).setItems(new String[]{"Leave server"}, (d, i) ->
            new android.app.AlertDialog.Builder(a).setMessage("Leave \"" + name + "\"?").setNegativeButton("Cancel", null).setPositiveButton("Leave", (d2, x) -> async(() -> {
                JSONArray srv = Api.rest("GET", "servers?select=owner_id&id=eq." + Http.enc(id), null, true);
                if (srv.length() > 0 && Auth.userId.equals(J.s(srv.getJSONObject(0), "owner_id"))) throw new Exception("Owners can't leave their own server. Delete or transfer it on the 360 website.");
                Api.rest("DELETE", "server_members?server_id=eq." + Http.enc(id) + "&user_id=eq." + Http.enc(Auth.userId), null, false);
                return Boolean.TRUE;
            }, (r, e) -> { if (e != null) toast(msg(e)); else { toast("Left server"); a.popPage(); } })).show()).show();
    }

    @Override View build() {
        LinearLayout l = col();
        final LinearLayout list = Ui.vbox(c);
        l.addView(list);
        list.addView(Ui.loading(c));
        async(() -> Api.rest("GET", "channels?select=*&server_id=eq." + Http.enc(id), null, true), (rows, e) -> {
            list.removeAllViews();
            if (e != null) { list.addView(Ui.state(c, "alert", "Couldn't load channels", msg(e))); return; }
            List<JSONObject> chans = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) { JSONObject o = rows.optJSONObject(i); if (o != null && !J.s(o, "type").equalsIgnoreCase("voice")) chans.add(o); }
            Collections.sort(chans, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject x, JSONObject y) {
                    int c1 = Double.compare(x.optDouble("position", 1e9), y.optDouble("position", 1e9));
                    return c1 != 0 ? c1 : J.s(x, "name").compareToIgnoreCase(J.s(y, "name"));
                }
            });
            if (chans.isEmpty()) { a.push(new ChatRoomScreen(new Chat.Room(Chat.Room.SERVER, id, name))); return; }   // servers without channels chat at server level
            for (final JSONObject o : chans) {
                LinearLayout r = Ui.hbox(c);
                r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
                r.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
                r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
                r.setClickable(true);
                r.addView(Ui.icon(c, "hash", 18, Ui.ACC), Ui.lp(Ui.dp(18), Ui.dp(18), 0, 0, 12, 0));
                r.addView(Ui.text(c, J.s(o, "name", "channel"), 15.5f, Ui.TXT, true));
                r.setOnClickListener(v -> a.push(new ChatRoomScreen(new Chat.Room(Chat.Room.CHANNEL, J.s(o, "id"), "#" + J.s(o, "name", "channel")))));
                list.addView(r);
            }
        });
        return scroll(l);
    }
}

final class ChatRoomScreen extends Screen {
    private final Chat.Room room;
    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout list, replyBar;
    private TextView replyText;
    private ScrollView sv;
    private EditText input;
    private final List<JSONObject> earlier = new ArrayList<>(), latest = new ArrayList<>();
    /** message id -> emoji -> user ids */
    private final Map<String, Map<String, List<String>>> rx = new HashMap<>();
    private String lastKey = "";
    private boolean first = true, sending, noMoreEarlier;
    private JSONObject profile, replyTo, editing;
    private final JSONObject threadRoot;
    private static final java.util.Set<String> UPLOAD_ALLOWED = new HashSet<>(java.util.Arrays.asList(
        "776cedd9-a9e9-468a-bbf4-da459b52754d", "1bd06a13-a75f-456c-8899-e8ac94ccaa15", "b78d93e5-2985-4862-ab4d-216173a94fd7",
        "0ec54d56-73d1-4d68-bf5f-f4462727d814", "3c05e61f-43ed-44f6-b79a-5a0316df166b", "343ac18d-b408-4502-b258-8c603ba644ac"));

    ChatRoomScreen(Chat.Room room) { this(room, null); }
    ChatRoomScreen(Chat.Room room, JSONObject threadRoot) { this.room = room; this.threadRoot = threadRoot; }
    @Override String title() { return threadRoot != null ? "Thread" : room.title; }

    static boolean sideLayout() { return "side".equals(Store.get("chat_layout", "normal")); }

    private void layoutDialog() {
        final String[] vals = {"normal", "side"};
        int cur = sideLayout() ? 1 : 0;
        new android.app.AlertDialog.Builder(a).setTitle("Message layout")
            .setSingleChoiceItems(new String[]{"Normal \u2013 everyone on the left", "Mine on the side \u2013 my messages on the right"}, cur, (d, w) -> {
                Store.put("chat_layout", vals[w]); d.dismiss(); paint(false);
            }).setNegativeButton("Cancel", null).show();
    }

    @Override View[] actions() {
        List<View> v = new ArrayList<>();
        v.add(Ui.iconButton(a, "sliders", x -> layoutDialog()));
        if (threadRoot == null && (room.kind == Chat.Room.CHANNEL || room.kind == Chat.Room.DM)) v.add(Ui.iconButton(a, "pin", x -> showPins()));
        return v.toArray(new View[0]);
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() { if (!alive) return; load(); h.postDelayed(this, 3000); }
    };

    @Override View build() {
        LinearLayout root = Ui.vbox(c);
        sv = new ScrollView(c);
        list = Ui.vbox(c);
        list.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(6));
        list.addView(Ui.loading(c));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));

        replyBar = Ui.hbox(c);
        replyBar.setBackgroundColor(Ui.CARD);
        replyBar.setPadding(Ui.dp(14), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        replyText = Ui.text(c, "", 12.5f, Ui.MUT, false);
        replyText.setSingleLine(true); replyText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        replyBar.addView(replyText, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        replyBar.addView(Ui.iconButton(c, "x", v -> clearCompose()));
        replyBar.setVisibility(View.GONE);
        root.addView(replyBar);

        LinearLayout bar = Ui.hbox(c);
        bar.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(10));
        View plus = Ui.iconButton(c, "plus", v -> attachMenu());
        bar.addView(plus);
        input = Ui.input(c, threadRoot != null ? "Reply in thread" : "Message " + room.title);
        input.setSingleLine(false); input.setMaxLines(4);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setLayoutParams(Ui.lp(0, Ui.WRAP, 0, 0, 8, 0));
        ((LinearLayout.LayoutParams) input.getLayoutParams()).weight = 1f;
        bar.addView(input);
        FrameLayout send = new FrameLayout(c);
        send.setBackground(Ui.ripple(Ui.gradient(23)));
        send.setClickable(true); send.setContentDescription("Send");
        send.addView(Ui.icon(c, "send", 20, 0xFFFFFFFF), new FrameLayout.LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.CENTER));
        send.setOnClickListener(v -> send());
        bar.addView(send, Ui.lp(Ui.dp(46), Ui.dp(46)));
        root.addView(bar);

        Chat.profile(this, (p, e) -> { profile = p; });
        h.post(poll);
        return root;
    }

    private void clearCompose() {
        replyTo = null; editing = null;
        replyBar.setVisibility(View.GONE);
    }
    private void startReply(JSONObject m) {
        editing = null; replyTo = m;
        replyText.setText("Replying to " + J.s(m, "username", "user") + ": " + J.s(m, "text"));
        replyBar.setVisibility(View.VISIBLE);
        input.requestFocus();
    }
    private void startEdit(JSONObject m) {
        replyTo = null; editing = m;
        replyText.setText("Editing message");
        replyBar.setVisibility(View.VISIBLE);
        input.setText(J.s(m, "text")); input.setSelection(input.getText().length());
        input.requestFocus();
    }

    /** Newest 50 (or 50 older than `before`). Falls back to simpler filters if a column is missing. */
    private JSONArray fetch(String before) throws Exception {
        Exception last = null;
        String[] scopes = threadRoot == null ? room.scopes() : new String[]{"thread_id=eq." + Http.enc(J.s(threadRoot, "id")) + "&deleted_at=is.null", "thread_id=eq." + Http.enc(J.s(threadRoot, "id"))};
        for (String scope : scopes) {
            String path = room.table() + "?select=*&" + scope + (before == null ? "" : "&created_at=lt." + Http.enc(before)) + "&order=created_at.desc&limit=50";
            try { return Api.rest("GET", path, null, true); }
            catch (Api.ApiError e) { last = e; if (e.code != 400) throw e; }
        }
        throw last;
    }

    /** Rows plus the reactions for them; a reactions failure never hides the messages. */
    private Object[] fetchWithReactions(String before) throws Exception {
        JSONArray rows = fetch(before);
        JSONArray rr = new JSONArray();
        if (rows.length() > 0) {
            StringBuilder ids = new StringBuilder();
            for (int i = 0; i < rows.length(); i++) { JSONObject o = rows.optJSONObject(i); if (o == null) continue; if (ids.length() > 0) ids.append(','); ids.append(J.s(o, "id")); }
            try { rr = Api.rest("GET", "reactions?select=emoji,user_id,message_id&message_id=in.(" + ids + ")", null, true); } catch (Exception ignored) { }
        }
        return new Object[]{rows, rr};
    }

    private void addReactions(JSONArray rr) {
        for (int i = 0; i < rr.length(); i++) {
            JSONObject o = rr.optJSONObject(i);
            if (o == null) continue;
            Map<String, List<String>> g = rx.get(J.s(o, "message_id"));
            if (g == null) { g = new LinkedHashMap<>(); rx.put(J.s(o, "message_id"), g); }
            List<String> u = g.get(J.s(o, "emoji"));
            if (u == null) { u = new ArrayList<>(); g.put(J.s(o, "emoji"), u); }
            u.add(J.s(o, "user_id"));
        }
    }

    private void load() {
        async(() -> fetchWithReactions(null), (res, e) -> {
            if (e != null) {
                if (first) { list.removeAllViews(); list.addView(Ui.state(c, "alert", "Couldn't load messages", msg(e))); }
                return;
            }
            JSONArray rows = (JSONArray) res[0], rr = (JSONArray) res[1];
            JSONObject top = rows.length() > 0 ? rows.optJSONObject(0) : null;
            String key = rows.length() + ":" + (top == null ? "" : J.s(top, "id") + J.s(top, "edited_at")) + ":" + earlier.size() + ":" + rr.length() + ":" + editSig(rows);
            if (!first && key.equals(lastKey)) return;
            lastKey = key;
            for (int i = 0; i < rows.length(); i++) { JSONObject o = rows.optJSONObject(i); if (o != null) rx.remove(J.s(o, "id")); }
            addReactions(rr);
            latest.clear();
            for (int i = rows.length() - 1; i >= 0; i--) if (rows.optJSONObject(i) != null) latest.add(rows.optJSONObject(i));
            boolean stick = first || sv.getScrollY() + sv.getHeight() >= list.getHeight() - Ui.dp(80);
            first = false;
            paint(stick);
        });
    }

    private static String editSig(JSONArray rows) {
        int n = 0;
        for (int i = 0; i < rows.length(); i++) { JSONObject o = rows.optJSONObject(i); if (o != null && !J.s(o, "edited_at").isEmpty()) n++; }
        return String.valueOf(n);
    }

    private void paint(boolean stickBottom) {
        list.removeAllViews();
        Set<String> seen = new HashSet<>();
        List<JSONObject> all = new ArrayList<>();
        if (threadRoot != null) { all.add(threadRoot); seen.add(J.s(threadRoot, "id")); }
        for (JSONObject o : earlier) if (seen.add(J.s(o, "id"))) all.add(o);
        for (JSONObject o : latest) if (seen.add(J.s(o, "id"))) all.add(o);
        if (all.isEmpty()) { list.addView(Ui.state(c, "chat", "No messages yet", "Say hello.")); return; }
        if (latest.size() >= 50 && !noMoreEarlier) {
            final TextView more = Ui.button(c, "Load earlier messages", 1);
            more.setOnClickListener(v -> loadEarlier(more, all.get(0)));
            list.addView(more);
        }
        for (JSONObject o : all) list.addView(bubble(o));
        if (stickBottom) sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
    }

    private void loadEarlier(final TextView btn, final JSONObject oldest) {
        btn.setEnabled(false); btn.setText("Loading\u2026");
        async(() -> fetchWithReactions(J.s(oldest, "created_at")), (res, e) -> {
            if (e != null) { btn.setEnabled(true); btn.setText("Load earlier messages"); toast(msg(e)); return; }
            JSONArray rows = (JSONArray) res[0];
            if (rows.length() < 50) noMoreEarlier = true;
            addReactions((JSONArray) res[1]);
            for (int i = 0; i < rows.length(); i++) if (rows.optJSONObject(i) != null) earlier.add(0, rows.optJSONObject(i));
            Collections.sort(earlier, new Comparator<JSONObject>() { @Override public int compare(JSONObject x, JSONObject y) { return J.s(x, "created_at").compareTo(J.s(y, "created_at")); } });
            lastKey = "";
            paint(false);
        });
    }

    private boolean isMod() { return profile != null && ("admin".equals(J.s(profile, "role")) || "mod".equals(J.s(profile, "role"))); }

    private View bubble(final JSONObject m) {
        final boolean mine = Auth.userId != null && Auth.userId.equals(J.s(m, "user_id"));
        final boolean side = mine && sideLayout();
        LinearLayout row = Ui.hbox(c);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        String name = J.s(m, "username", "user");
        View av;
        if (!J.s(m, "avatar_url").startsWith("http")) {
            TextView t = Ui.text(c, name.substring(0, 1).toUpperCase(java.util.Locale.US), 15, 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER); t.setBackground(Ui.shape(ResultUi.avatarColor(name), 18, 0)); av = t;
        } else {
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setBackground(Ui.shape(Ui.LINE, 18, 0)); iv.setClipToOutline(true);
            Img.load(J.s(m, "avatar_url"), iv); av = iv;
        }
        if (!side) row.addView(av, Ui.lp(Ui.dp(36), Ui.dp(36), 0, 2, 10, 0));
        LinearLayout body;
        if (side) {
            final int cap = (int) (c.getResources().getDisplayMetrics().widthPixels * 0.74f);
            body = new LinearLayout(c) {
                @Override protected void onMeasure(int w, int hh) {
                    super.onMeasure(View.MeasureSpec.makeMeasureSpec(Math.min(View.MeasureSpec.getSize(w), cap), View.MeasureSpec.AT_MOST), hh);
                }
            };
            body.setOrientation(LinearLayout.VERTICAL);
            body.setBackground(Ui.shape((Ui.ACC & 0x00FFFFFF) | 0x26000000, 16, 0));
            body.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
        } else body = Ui.vbox(c);
        LinearLayout head = Ui.hbox(c);
        if (!side) head.addView(Ui.text(c, name, 14, mine ? Ui.ACC : Ui.TXT, true));
        String role = J.s(m, "role");
        if (role.equals("admin") || role.equals("mod") || role.equals("moderator") || role.equals("owner")) {
            TextView rb = Ui.text(c, role.toUpperCase(java.util.Locale.US), 9.5f, Ui.WARN, true);
            rb.setBackground(Ui.shape(0x22D97706, 6, 0)); rb.setPadding(Ui.dp(6), Ui.dp(1), Ui.dp(6), Ui.dp(1));
            head.addView(rb, Ui.lp(Ui.WRAP, Ui.WRAP, 6, 0, 0, 0));
        }
        head.addView(Ui.text(c, (side ? "" : "  ") + Fmt.rel(J.s(m, "created_at")), 11.5f, Ui.MUT, false));
        body.addView(head);
        if (!J.s(m, "reply_to_id").isEmpty() && !J.s(m, "reply_to_text").isEmpty()) {
            String t = J.s(m, "reply_to_text");
            TextView q = Ui.text(c, "\u21A9 @" + J.s(m, "reply_to_username", "?") + "  " + (t.length() > 80 ? t.substring(0, 80) + "\u2026" : t), 12, Ui.MUT, false);
            q.setBackground(Ui.shape(Ui.CARD, 8, Ui.LINE));
            q.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            Rows.clamp(q, 2);
            body.addView(q, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 3, 0, 3));
        }
        String text = J.s(m, "text");
        if (!text.isEmpty()) {
            LinearLayout md = Ui.vbox(c);
            MdView.render(this, md, text, Ui.TXT, 14.5f);
            body.addView(md);
            if (!J.s(m, "edited_at").isEmpty()) body.addView(Ui.text(c, "(edited)", 11, Ui.MUT, false));
        }
        final String file = J.s(m, "file_url");
        if (file.startsWith("http") && file.matches("(?i).*\\.(png|jpe?g|gif|webp)(\\?.*)?$")) {
            ImageView iv = new ImageView(c);
            iv.setAdjustViewBounds(true); iv.setScaleType(ImageView.ScaleType.FIT_START);
            iv.setBackground(Ui.shape(Ui.LINE, 10, 0)); iv.setClipToOutline(true);
            iv.setLayoutParams(Ui.lp(Ui.dp(220), Ui.WRAP, 0, 6, 0, 0));
            iv.setMaxHeight(Ui.dp(260));
            Img.load(file, iv);
            body.addView(iv);
        } else if (file.startsWith("http")) {
            TextView f = Ui.text(c, "Attachment", 13, Ui.ACC, true);
            f.setPadding(0, Ui.dp(6), 0, 0);
            f.setOnClickListener(v -> a.openExternal(file));
            body.addView(f);
        }
        if (!J.s(m, "poll_id").isEmpty()) {
            LinearLayout pollBox = Ui.vbox(c);
            pollBox.setBackground(Ui.shape(Ui.CARD, 10, Ui.LINE));
            pollBox.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
            pollBox.addView(Ui.text(c, "Loading poll\u2026", 13, Ui.MUT, false));
            body.addView(pollBox, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));
            loadPoll(J.s(m, "poll_id"), pollBox);
        }
        int replies = m.optInt("thread_reply_count", 0);
        if (threadRoot == null && replies > 0) {
            TextView pill = Ui.text(c, replies + (replies == 1 ? " reply" : " replies"), 12.5f, Ui.ACC, true);
            pill.setPadding(0, Ui.dp(4), 0, 0);
            pill.setOnClickListener(v -> a.push(new ChatRoomScreen(room, m)));
            body.addView(pill);
        }
        Map<String, List<String>> g = rx.get(J.s(m, "id"));
        if (g != null && !g.isEmpty()) {
            LinearLayout pills = Ui.hbox(c);
            for (final Map.Entry<String, List<String>> en : g.entrySet()) {
                boolean on = Auth.userId != null && en.getValue().contains(Auth.userId);
                TextView p = Ui.text(c, en.getKey() + " " + en.getValue().size(), 12.5f, on ? Ui.ACC : Ui.TXT, true);
                p.setBackground(Ui.shape(on ? 0x223B82F6 : Ui.CARD, 12, on ? Ui.ACC : Ui.LINE));
                p.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
                p.setOnClickListener(v -> react(m, en.getKey()));
                pills.addView(p, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 6, 0));
            }
            HorizontalScrollView hs = new HorizontalScrollView(c);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(pills);
            body.addView(hs, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 4, 0, 0));
        }
        if (side) {
            row.setGravity(Gravity.TOP | Gravity.END);
            row.addView(body, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            row.addView(av, Ui.lp(Ui.dp(36), Ui.dp(36), 10, 2, 0, 0));
        } else row.addView(body, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        row.setOnLongClickListener(v -> { actionsFor(m, mine); return true; });
        return row;
    }

    /** Long-press menu: what the website's context menu offers. */
    private void actionsFor(final JSONObject m, final boolean mine) {
        final List<String> labels = new ArrayList<>();
        labels.add("Reply"); labels.add("React"); labels.add("Forward");
        if (!J.s(m, "text").isEmpty()) labels.add("Copy text");
        if (threadRoot == null && room.kind != Chat.Room.DM) labels.add("Thread");
        if (threadRoot == null && (room.kind == Chat.Room.CHANNEL || room.kind == Chat.Room.DM)) labels.add("Pin");
        if (mine) labels.add("Edit");
        if (mine || isMod()) labels.add("Delete");
        new android.app.AlertDialog.Builder(a).setItems(labels.toArray(new String[0]), (d, i) -> {
            String what = labels.get(i);
            if (what.equals("Reply")) startReply(m);
            else if (what.equals("React")) pickReaction(m);
            else if (what.equals("Forward")) forward(m);
            else if (what.equals("Copy text")) { TranslatorScreen.copyText(c, J.s(m, "text")); toast("Copied"); }
            else if (what.equals("Thread")) a.push(new ChatRoomScreen(room, m));
            else if (what.equals("Pin")) pin(m);
            else if (what.equals("Edit")) startEdit(m);
            else if (what.equals("Delete")) confirmDelete(m);
        }).show();
    }

    private void pickReaction(final JSONObject m) {
        GridLayout g = new GridLayout(c);
        g.setColumnCount(5);
        g.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(4));
        final android.app.AlertDialog[] dlg = new android.app.AlertDialog[1];
        for (final String em : Emoji.QUICK) {
            TextView t = Ui.text(c, em, 26, Ui.TXT, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
            t.setOnClickListener(v -> { if (dlg[0] != null) dlg[0].dismiss(); react(m, em); });
            g.addView(t);
        }
        dlg[0] = new android.app.AlertDialog.Builder(a).setView(g).show();
    }

    private void react(final JSONObject m, final String emoji) {
        if (!Auth.signedIn()) { toast("Sign in to react."); return; }
        final String id = J.s(m, "id");
        async(() -> {
            String q = "reactions?select=id&message_id=eq." + Http.enc(id) + "&user_id=eq." + Http.enc(Auth.userId) + "&emoji=eq." + Http.enc(emoji);
            JSONArray ex = Api.rest("GET", q, null, true);
            if (ex.length() > 0) Api.rest("DELETE", "reactions?message_id=eq." + Http.enc(id) + "&user_id=eq." + Http.enc(Auth.userId) + "&emoji=eq." + Http.enc(emoji), null, false);
            else Api.rest("POST", "reactions", new JSONObject().put("message_id", id).put("user_id", Auth.userId).put("emoji", emoji), false);
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast("Couldn't react: " + msg(e)); else { lastKey = ""; load(); } });
    }

    private void confirmDelete(final JSONObject m) {
        new android.app.AlertDialog.Builder(a).setMessage("Delete this message?").setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, i) -> async(() -> {
            // Same server-side function the website calls, so moderators and ownership are checked in one place.
            Api.rpc("delete_message", new JSONObject().put("p_id", J.s(m, "id")).put("p_dm", room.kind == Chat.Room.DM));
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast("Couldn't delete: " + msg(e)); else { lastKey = ""; earlier.remove(m); load(); } })).show();
    }

    private void pin(final JSONObject m) {
        async(() -> {
            JSONObject row = new JSONObject().put("message_id", J.s(m, "id")).put("pinned_by", Auth.userId)
                .put("channel_id", room.kind == Chat.Room.CHANNEL ? room.id : JSONObject.NULL)
                .put("dm_id", room.kind == Chat.Room.DM ? room.id : JSONObject.NULL);
            Api.rest("POST", "pinned_messages", row, false);
            return Boolean.TRUE;
        }, (r, e) -> {
            if (e instanceof Api.ApiError && ((Api.ApiError) e).code == 409) toast("Already pinned");
            else if (e != null) toast("Couldn't pin: " + msg(e));
            else toast("Pinned");
        });
    }

    private void showPins() {
        final String col = room.kind == Chat.Room.DM ? "dm_id" : "channel_id";
        async(() -> {
            JSONArray pins = Api.rest("GET", "pinned_messages?select=*&" + col + "=eq." + Http.enc(room.id) + "&order=created_at.desc", null, true);
            if (pins.length() == 0) return new JSONArray[]{pins, new JSONArray()};
            StringBuilder ids = new StringBuilder();
            for (int i = 0; i < pins.length(); i++) { if (i > 0) ids.append(','); ids.append(J.s(pins.getJSONObject(i), "message_id")); }
            return new JSONArray[]{pins, Api.rest("GET", room.table() + "?select=*&id=in.(" + ids + ")", null, true)};
        }, (res, e) -> {
            if (e != null) { toast("Couldn't load pins: " + msg(e)); return; }
            if (res[0].length() == 0) { toast("Nothing pinned here yet."); return; }
            final Map<String, JSONObject> byId = new HashMap<>();
            for (int i = 0; i < res[1].length(); i++) { JSONObject o = res[1].optJSONObject(i); if (o != null) byId.put(J.s(o, "id"), o); }
            LinearLayout box = Ui.vbox(c);
            box.setPadding(Ui.dp(18), Ui.dp(8), Ui.dp(18), Ui.dp(8));
            final android.app.AlertDialog[] dlg = new android.app.AlertDialog[1];
            for (int i = 0; i < res[0].length(); i++) {
                final JSONObject pin = res[0].optJSONObject(i);
                if (pin == null) continue;
                JSONObject m = byId.get(J.s(pin, "message_id"));
                if (m == null) continue;
                TextView t = Ui.text(c, J.s(m, "username", "user") + ": " + J.s(m, "text"), 14, Ui.TXT, false);
                t.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                t.setOnClickListener(v -> new android.app.AlertDialog.Builder(a).setMessage("Unpin this message?").setNegativeButton("Cancel", null)
                    .setPositiveButton("Unpin", (d, x) -> async(() -> { Api.rest("DELETE", "pinned_messages?id=eq." + Http.enc(J.s(pin, "id")), null, false); return Boolean.TRUE; },
                        (r2, e2) -> { if (e2 != null) toast(msg(e2)); else { toast("Unpinned"); if (dlg[0] != null) dlg[0].dismiss(); } })).show());
                box.addView(t);
            }
            ScrollView s2 = new ScrollView(c); s2.addView(box);
            dlg[0] = new android.app.AlertDialog.Builder(a).setTitle("Pinned messages").setView(s2).setPositiveButton("Close", null).show();
        });
    }

    /* ── attach: GIF, poll, file ─────────────────────────── */
    private void attachMenu() {
        if (!Auth.signedIn()) { toast("Sign in first."); return; }
        final boolean canFile = UPLOAD_ALLOWED.contains(Auth.userId);
        final List<String> items = new ArrayList<>();
        items.add("GIF");
        if (threadRoot == null) items.add("Poll");
        if (canFile) items.add("Photo or file");
        new android.app.AlertDialog.Builder(a).setItems(items.toArray(new String[0]), (d, i) -> {
            String w = items.get(i);
            if (w.equals("GIF")) gifPicker();
            else if (w.equals("Poll")) pollDialog();
            else pickAndUpload();
        }).show();
    }

    /** One row in this room with no text of its own (GIF, file, poll). */
    private JSONObject mediaRow(JSONObject p, String text) throws Exception {
        JSONObject row = Chat.base(p, text);
        room.scope(row);
        if (threadRoot != null) row.put("thread_id", J.s(threadRoot, "id"));
        return row;
    }

    private void postRow(final JSONObject p, final java.util.concurrent.Callable<JSONObject> make) {
        async(() -> {
            JSONObject row = make.call();
            Api.rest("POST", room.table(), row, false);
            if (room.kind == Chat.Room.DM && threadRoot == null) {
                try { Api.rest("PATCH", "direct_messages?id=eq." + Http.enc(room.id), new JSONObject().put("updated_at", NoteTime.iso()), false); } catch (Exception ignored) { }
            }
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast("Couldn't send: " + msg(e)); else { lastKey = ""; load(); } });
    }

    private static final String GIPHY_KEY = "yYDIeMP7wEWRDqJuToCyfMTmOqSQkZRj";   // the website's public GIPHY key

    private void gifPicker() {
        if (profile == null) { toast("Still loading your profile."); return; }
        final EditText q = Ui.input(c, "Search GIPHY");
        q.setSingleLine(true);
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        final GridLayout grid = new GridLayout(c);
        grid.setColumnCount(2);
        ScrollView sc = new ScrollView(c); sc.addView(grid);
        LinearLayout box = Ui.vbox(c); box.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), 0);
        box.addView(q); box.addView(sc, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(360)));
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(a).setView(box).setNegativeButton("Close", null).create();
        final Runnable[] go = new Runnable[1];
        go[0] = () -> {
            final String query = q.getText().toString().trim();
            grid.removeAllViews();
            grid.addView(Ui.text(c, "Loading\u2026", 13, Ui.MUT, false));
            async(() -> {
                String url = query.isEmpty()
                    ? "https://api.giphy.com/v1/gifs/trending?api_key=" + GIPHY_KEY + "&limit=24&rating=pg-13"
                    : "https://api.giphy.com/v1/gifs/search?api_key=" + GIPHY_KEY + "&q=" + Http.enc(query) + "&limit=24&rating=pg-13";
                Http.Resp r = Http.request("GET", url, null, null);
                if (r.code >= 400) throw new Exception("GIF search is unavailable right now.");
                return Api.parse(r.body).optJSONArray("data");
            }, (arr, e) -> {
                grid.removeAllViews();
                if (e != null || arr == null || arr.length() == 0) { grid.addView(Ui.text(c, e != null ? msg(e) : "No GIFs found.", 13, Ui.MUT, false)); return; }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject imgs = arr.optJSONObject(i) == null ? null : arr.optJSONObject(i).optJSONObject("images");
                    if (imgs == null) continue;
                    JSONObject th = imgs.optJSONObject("fixed_height_small"), full = imgs.optJSONObject("original");
                    if (th == null) th = imgs.optJSONObject("downsized");
                    if (full == null) full = imgs.optJSONObject("downsized");
                    if (th == null || full == null) continue;
                    final String gif = J.s(full, "url");
                    if (!gif.startsWith("http")) continue;
                    ImageView iv = new ImageView(c);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setBackground(Ui.shape(Ui.LINE, 8, 0)); iv.setClipToOutline(true);
                    GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                    lp.width = Ui.dp(140); lp.height = Ui.dp(100); lp.setMargins(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
                    iv.setLayoutParams(lp);
                    Img.load(J.s(th, "url"), iv);
                    iv.setOnClickListener(v -> { dlg.dismiss(); sendGif(gif); });
                    grid.addView(iv);
                }
            });
        };
        q.setOnEditorActionListener((v, id, ev) -> { go[0].run(); return true; });
        dlg.show();
        go[0].run();
    }

    private void sendGif(final String url) {
        final JSONObject p = profile;
        if (p == null) return;
        String why = Chat.blockReason(p);
        if (why != null) { toast(why); return; }
        postRow(p, () -> mediaRow(p, "").put("file_url", url));
    }

    private void pickAndUpload() {
        if (profile == null) { toast("Still loading your profile."); return; }
        a.pickFile("*/*", uri -> {
            toast("Uploading\u2026");
            final JSONObject p = profile;
            async(() -> {
                android.content.ContentResolver cr = c.getContentResolver();
                String mime = cr.getType(uri);
                if (mime == null) mime = "application/octet-stream";
                String name = "file";
                try (android.database.Cursor cu = cr.query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (cu != null && cu.moveToFirst() && cu.getString(0) != null) name = cu.getString(0);
                }
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream in = cr.openInputStream(uri)) {
                    if (in == null) throw new Exception("Couldn't read that file.");
                    byte[] buf = new byte[16384]; int n;
                    while ((n = in.read(buf)) > 0) {
                        bo.write(buf, 0, n);
                        if (bo.size() > 10 * 1024 * 1024) throw new Exception("Max file size is 10 MB.");
                    }
                }
                String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]", "") : "bin";
                if (ext.isEmpty()) ext = "bin";
                String path = Auth.userId + "/" + System.currentTimeMillis() + "-" + Long.toString(Math.abs(new java.util.Random().nextLong()), 36) + "." + ext;
                Auth.refreshIfNeeded();
                Map<String, String> h = new HashMap<>();
                h.put("apikey", Api.ANON);
                h.put("Authorization", "Bearer " + Auth.access);
                h.put("x-upsert", "false");
                h.put("cache-control", "max-age=3600");
                Http.Resp r = Http.upload(Api.SB + "/storage/v1/object/chat-uploads/" + path, h, bo.toByteArray(), mime);
                if (r.code >= 400) throw new Exception("Upload failed (" + r.code + ")");
                return Api.SB + "/storage/v1/object/public/chat-uploads/" + path;
            }, (url, e) -> {
                if (e != null) { toast(msg(e)); return; }
                final String text = ChatFilter.filter(Emoji.shortcodes(input.getText().toString().trim()));
                input.setText("");
                postRow(p, () -> mediaRow(p, text).put("file_url", url));
            });
        });
    }

    private void pollDialog() {
        if (profile == null) { toast("Still loading your profile."); return; }
        final EditText q = Ui.input(c, "Question");
        final EditText[] opts = new EditText[4];
        LinearLayout w = Ui.vbox(c); w.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        w.addView(q);
        for (int i = 0; i < opts.length; i++) { opts[i] = Ui.input(c, "Option " + (i + 1) + (i < 2 ? "" : " (optional)")); w.addView(opts[i], Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0)); }
        ScrollView sc = new ScrollView(c); sc.addView(w);
        new android.app.AlertDialog.Builder(a).setTitle("Create a poll").setView(sc).setNegativeButton("Cancel", null).setPositiveButton("Create", (d, x) -> {
            final String question = q.getText().toString().trim();
            final List<String> labels = new ArrayList<>();
            for (EditText o : opts) if (!o.getText().toString().trim().isEmpty()) labels.add(o.getText().toString().trim());
            if (question.isEmpty()) { toast("Enter a question."); return; }
            if (labels.size() < 2) { toast("Add at least 2 options."); return; }
            final JSONObject p = profile;
            async(() -> {
                boolean isChannel = room.kind == Chat.Room.CHANNEL || room.kind == Chat.Room.SERVER;
                JSONObject pr = new JSONObject().put("question", question).put("created_by", Auth.userId)
                    .put("channel_id", isChannel ? room.id : JSONObject.NULL).put("dm_id", !isChannel && room.kind == Chat.Room.DM ? room.id : JSONObject.NULL);
                JSONArray made = Api.rest("POST", "polls", pr, true);
                if (made.length() == 0) throw new Exception("The poll wasn't created.");
                String pid = J.s(made.getJSONObject(0), "id");
                JSONArray rows = new JSONArray();
                for (int i = 0; i < labels.size(); i++) rows.put(new JSONObject().put("poll_id", pid).put("label", labels.get(i)).put("position", i));
                Api.rest("POST", "poll_options", rows, false);
                Api.rest("POST", room.table(), mediaRow(p, "").put("poll_id", pid), false);
                return Boolean.TRUE;
            }, (r, e) -> { if (e != null) toast("Couldn't create the poll: " + msg(e)); else { lastKey = ""; load(); } });
        }).show();
    }

    private void loadPoll(final String pollId, final LinearLayout box) {
        async(() -> {
            JSONArray poll = Api.rest("GET", "polls?select=question&id=eq." + Http.enc(pollId), null, true);
            JSONArray opts = Api.rest("GET", "poll_options?select=id,label,position&poll_id=eq." + Http.enc(pollId) + "&order=position", null, true);
            JSONArray votes = Api.rest("GET", "poll_votes?select=option_id,user_id&poll_id=eq." + Http.enc(pollId), null, true);
            return new JSONArray[]{poll, opts, votes};
        }, (res, e) -> {
            box.removeAllViews();
            if (e != null || res[0].length() == 0) { box.addView(Ui.text(c, "Poll not found.", 13, Ui.MUT, false)); return; }
            box.addView(Ui.text(c, J.s(res[0].optJSONObject(0), "question"), 14.5f, Ui.TXT, true));
            Map<String, Integer> counts = new HashMap<>();
            String mine = "";
            for (int i = 0; i < res[2].length(); i++) {
                JSONObject v = res[2].optJSONObject(i);
                if (v == null) continue;
                String oid = J.s(v, "option_id");
                counts.put(oid, (counts.containsKey(oid) ? counts.get(oid) : 0) + 1);
                if (Auth.userId != null && Auth.userId.equals(J.s(v, "user_id"))) mine = oid;
            }
            int total = res[2].length();
            for (int i = 0; i < res[1].length(); i++) {
                final JSONObject o = res[1].optJSONObject(i);
                if (o == null) continue;
                final String oid = J.s(o, "id");
                int n = counts.containsKey(oid) ? counts.get(oid) : 0;
                int pct = total == 0 ? 0 : Math.round(n * 100f / total);
                boolean on = oid.equals(mine);
                TextView t = Ui.text(c, (on ? "\u2713 " : "") + J.s(o, "label") + "   " + pct + "%  (" + n + ")", 13.5f, on ? Ui.ACC : Ui.TXT, on);
                t.setBackground(Ui.shape(on ? 0x223B82F6 : Ui.BG, 8, on ? Ui.ACC : Ui.LINE));
                t.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
                final String prev = mine;
                t.setOnClickListener(v -> votePoll(pollId, oid, prev, box));
                box.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 6, 0, 0));
            }
            box.addView(Ui.text(c, total + (total == 1 ? " vote" : " votes"), 11.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 6, 0, 0));
        });
    }

    private void votePoll(final String pollId, final String optionId, final String previous, final LinearLayout box) {
        if (!Auth.signedIn()) { toast("Sign in to vote."); return; }
        async(() -> {
            String where = "poll_id=eq." + Http.enc(pollId) + "&user_id=eq." + Http.enc(Auth.userId);
            if (!previous.isEmpty()) Api.rest("DELETE", "poll_votes?" + where, null, false);
            if (!optionId.equals(previous)) Api.rest("POST", "poll_votes", new JSONObject().put("poll_id", pollId).put("user_id", Auth.userId).put("option_id", optionId), false);
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast("Couldn't vote: " + msg(e)); else loadPoll(pollId, box); });
    }

    /** Forward to any of your DMs or to a channel in a server you are in (same message text the website writes). */
    private void forward(final JSONObject m) {
        if (profile == null) { toast("Still loading your profile."); return; }
        async(() -> {
            List<String[]> t = new ArrayList<>();   // kind, id, label, serverId
            JSONArray part = Api.rest("GET", "dm_participants?select=dm_id&user_id=eq." + Http.enc(Auth.userId), null, true);
            if (part.length() > 0) {
                StringBuilder ids = new StringBuilder();
                for (int i = 0; i < part.length(); i++) { if (i > 0) ids.append(','); ids.append(part.getJSONObject(i).getString("dm_id")); }
                JSONArray dms = Api.rest("GET", "direct_messages?select=*&id=in.(" + ids + ")&order=updated_at.desc&limit=30", null, true);
                Set<String> peers = new HashSet<>();
                for (int i = 0; i < dms.length(); i++) {
                    JSONObject d = dms.getJSONObject(i);
                    String other = Auth.userId.equals(J.s(d, "user_a")) ? J.s(d, "user_b") : J.s(d, "user_a");
                    if (!other.isEmpty()) peers.add(other);
                }
                Map<String, String> names = new HashMap<>();
                if (!peers.isEmpty()) {
                    StringBuilder pi = new StringBuilder();
                    for (String p : peers) { if (pi.length() > 0) pi.append(','); pi.append(p); }
                    JSONArray profs = Api.rest("GET", "profiles?select=id,username,first_name,last_name&id=in.(" + pi + ")", null, true);
                    for (int i = 0; i < profs.length(); i++) names.put(J.s(profs.getJSONObject(i), "id"), Chat.displayName(profs.getJSONObject(i)));
                }
                for (int i = 0; i < dms.length(); i++) {
                    JSONObject d = dms.getJSONObject(i);
                    String other = Auth.userId.equals(J.s(d, "user_a")) ? J.s(d, "user_b") : J.s(d, "user_a");
                    String label = !J.s(d, "name").isEmpty() ? J.s(d, "name") : names.containsKey(other) ? names.get(other) : "Direct message";
                    t.add(new String[]{"dm", J.s(d, "id"), "DM: " + label, ""});
                }
            }
            JSONArray mem = Api.rest("GET", "server_members?select=server_id&user_id=eq." + Http.enc(Auth.userId), null, true);
            if (mem.length() > 0) {
                StringBuilder sid = new StringBuilder();
                for (int i = 0; i < mem.length(); i++) { if (i > 0) sid.append(','); sid.append(mem.getJSONObject(i).getString("server_id")); }
                Map<String, String> sn = new HashMap<>();
                JSONArray srv = Api.rest("GET", "servers?select=id,name&id=in.(" + sid + ")", null, true);
                for (int i = 0; i < srv.length(); i++) sn.put(J.s(srv.getJSONObject(i), "id"), J.s(srv.getJSONObject(i), "name"));
                JSONArray chs = Api.rest("GET", "channels?select=id,name,server_id&server_id=in.(" + sid + ")&order=name&limit=60", null, true);
                for (int i = 0; i < chs.length(); i++) {
                    JSONObject ch = chs.getJSONObject(i);
                    t.add(new String[]{"channel", J.s(ch, "id"), (sn.containsKey(J.s(ch, "server_id")) ? sn.get(J.s(ch, "server_id")) : "Server") + " #" + J.s(ch, "name"), J.s(ch, "server_id")});
                }
            }
            return t;
        }, (targets, e) -> {
            if (e != null) { toast("Couldn't load places to forward to: " + msg(e)); return; }
            if (targets.isEmpty()) { toast("No conversations to forward to."); return; }
            String[] labels = new String[targets.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = targets.get(i)[2];
            new android.app.AlertDialog.Builder(a).setTitle("Forward to").setItems(labels, (d, i) -> {
                final String[] tg = targets.get(i);
                final String text = "\u21AA\uFE0F Forwarded from @" + J.s(m, "username", "Unknown") + "\n" + J.s(m, "text");
                final JSONObject p = profile;
                async(() -> {
                    JSONObject row = Chat.base(p, text);
                    if (!J.s(m, "file_url").isEmpty()) row.put("file_url", J.s(m, "file_url"));
                    if (tg[0].equals("dm")) {
                        row.put("dm_id", tg[1]);
                        Api.rest("POST", "dm_messages", row, false);
                        try { Api.rest("PATCH", "direct_messages?id=eq." + Http.enc(tg[1]), new JSONObject().put("updated_at", NoteTime.iso()), false); } catch (Exception ignored) { }
                    } else {
                        row.put("channel_id", tg[1]).put("server_id", tg[3]);
                        Api.rest("POST", "messages", row, false);
                    }
                    return Boolean.TRUE;
                }, (r, e2) -> toast(e2 != null ? "Forward failed: " + msg(e2) : "Forwarded to " + tg[2]));
            }).show();
        });
    }

    private void send() {
        final String raw = input.getText().toString().trim();
        if (raw.isEmpty() || sending) return;
        if (profile == null) { toast("Still loading your profile. Try again in a moment."); return; }
        String why = Chat.blockReason(profile);
        if (why != null) { toast(why); return; }
        final String text = ChatFilter.filter(Emoji.shortcodes(raw));
        final JSONObject p = profile, reply = replyTo, edit = editing;
        sending = true; input.setText(""); clearCompose();
        async(() -> {
            if (edit != null) {
                Api.rest("PATCH", room.table() + "?id=eq." + Http.enc(J.s(edit, "id")) + "&user_id=eq." + Http.enc(Auth.userId),
                    new JSONObject().put("text", text).put("edited_at", NoteTime.iso()), false);
                return Boolean.TRUE;
            }
            JSONObject row = Chat.base(p, text);
            room.scope(row);
            if (threadRoot != null) row.put("thread_id", J.s(threadRoot, "id"));
            if (reply != null) {
                String rt = J.s(reply, "text");
                row.put("reply_to_id", J.s(reply, "id")).put("reply_to_username", J.s(reply, "username")).put("reply_to_text", rt.length() > 100 ? rt.substring(0, 100) : rt);
            }
            Api.rest("POST", room.table(), row, false);
            if (room.kind == Chat.Room.DM && threadRoot == null) {
                try { Api.rest("PATCH", "direct_messages?id=eq." + Http.enc(room.id), new JSONObject().put("updated_at", NoteTime.iso()), false); } catch (Exception ignored) { }
            }
            return Boolean.TRUE;
        }, (r, e) -> {
            sending = false;
            if (e != null) { input.setText(raw); toast("Couldn't " + (edit != null ? "edit" : "send") + ": " + msg(e)); return; }
            lastKey = ""; load();
        });
    }

    @Override void onDestroy() { h.removeCallbacks(poll); super.onDestroy(); }
}

/** Shared ISO timestamp for soft deletes. */
final class NoteTime {
    static String iso() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date());
    }
}

/** Public servers (the website's Discover list). Joins with or without a passcode, like the website. */
final class ServerBrowseScreen extends Screen {
    @Override String title() { return "Discover servers"; }
    @Override View build() {
        LinearLayout l = col();
        final LinearLayout list = Ui.vbox(c);
        list.addView(Ui.loading(c));
        l.addView(list);
        async(() -> {
            String raw = Api.rpc("discover_servers", new JSONObject().put("p_query", JSONObject.NULL).put("p_category", JSONObject.NULL).put("p_limit", 100).put("p_offset", 0));
            return raw.startsWith("[") ? new JSONArray(raw) : new JSONArray();
        }, (rows, e) -> {
            list.removeAllViews();
            if (e != null) { list.addView(Ui.state(c, "alert", "Couldn't load servers", msg(e))); return; }
            if (rows.length() == 0) { list.addView(Ui.state(c, "users", "No public servers yet", "")); return; }
            for (int i = 0; i < rows.length(); i++) {
                final JSONObject o = rows.optJSONObject(i);
                if (o == null) continue;
                final String sname = J.s(o, "name", "Server"), sid = J.s(o, "id");
                final boolean member = o.optBoolean("is_member", false), pass = o.optBoolean("has_passcode", false);
                LinearLayout r = Ui.vbox(c);
                r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
                r.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
                r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 9));
                r.addView(Ui.text(c, sname + (member ? "  \u2713 joined" : pass ? "  (passcode)" : ""), 15.5f, Ui.TXT, true));
                if (!J.s(o, "description").isEmpty()) r.addView(Rows.clamp(Ui.text(c, J.s(o, "description"), 12.5f, Ui.MUT, false), 2));
                r.setClickable(true);
                r.setOnClickListener(v -> open(sid, sname, member, pass));
                list.addView(r);
            }
        });
        return scroll(l);
    }

    private void open(final String sid, final String sname, boolean member, boolean pass) {
        if (!Auth.signedIn()) { toast("Sign in to join servers."); return; }
        if (member) { a.push(new ServerScreen(sid, sname)); return; }
        if (!pass) { join(sid, sname, null); return; }
        final EditText code = Ui.input(c, "Passcode");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout w = Ui.vbox(c); w.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0); w.addView(code);
        new android.app.AlertDialog.Builder(a).setTitle("Join " + sname).setView(w).setNegativeButton("Cancel", null)
            .setPositiveButton("Join", (d, x) -> join(sid, sname, code.getText().toString().trim())).show();
    }

    private void join(final String sid, final String sname, final String passcode) {
        async(() -> {
            if (passcode == null) { Api.rpc("join_server", new JSONObject().put("p_server_id", sid)); return Boolean.TRUE; }
            String r = Api.rpc("join_server_with_passcode", new JSONObject().put("p_server_id", sid).put("p_passcode", passcode));
            if (r.equals("false")) throw new Exception("That passcode isn't right.");
            return Boolean.TRUE;
        }, (r, e) -> { if (e != null) toast(msg(e)); else { toast("Joined " + sname); a.popPage(); a.push(new ServerScreen(sid, sname)); } });
    }
}
