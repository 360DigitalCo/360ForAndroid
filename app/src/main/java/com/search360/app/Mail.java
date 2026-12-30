package com.search360.app;

import android.text.Html;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

final class Fmt {
    /** "2026-09-30T12:34:56.123+00:00" -> "5m", "3h", "Sep 30". */
    static String rel(String iso) {
        Date d = parse(iso);
        if (d == null) return "";
        long diff = System.currentTimeMillis() - d.getTime();
        if (diff < 60000) return "now";
        if (diff < 3600000) return (diff / 60000) + "m";
        if (diff < 86400000) return (diff / 3600000) + "h";
        if (diff < 604800000) return (diff / 86400000) + "d";
        return new SimpleDateFormat("MMM d", Locale.getDefault()).format(d);
    }
    static String full(String iso) {
        Date d = parse(iso);
        return d == null ? "" : new SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault()).format(d);
    }
    static Date parse(String iso) {
        try {
            if (iso == null || iso.length() < 19) return null;
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.parse(iso.substring(0, 19));
        } catch (Exception e) { return null; }
    }
    static String initials(String s) {
        String t = s == null ? "" : s.replaceAll("<.*?>", "").trim();
        int at = t.indexOf('@'); if (at > 0) t = t.substring(0, at);
        return t.isEmpty() ? "?" : t.substring(0, Math.min(2, t.length())).toUpperCase(Locale.US);
    }
}

final class Mail {
    /** Same rule as the website: profile.mail_address, else username@360-search.com, else the login email. */
    static String resolveAddress(String mailAddress, String username, String loginEmail) {
        if (mailAddress != null && !mailAddress.trim().isEmpty() && !mailAddress.equals("null")) return mailAddress.trim();
        if (username != null && !username.trim().isEmpty() && !username.equals("null")) return username.trim().toLowerCase(java.util.Locale.US).replaceAll("\\s+", "") + "@360-search.com";
        return loginEmail == null || loginEmail.isEmpty() ? null : loginEmail.toLowerCase(java.util.Locale.US);
    }

    /** The signed-in user's mailbox address (cached). */
    static void address(final Screen s, final Http.Cb<String> cb) {
        final String cached = Store.get("mailAddr", null);
        if (cached != null && !cached.isEmpty()) { cb.done(cached, null); return; }
        s.async(() -> {
            String ma = null, un = null;
            try {
                JSONArray r = Api.rest("GET", "profiles?select=mail_address,username&id=eq." + Http.enc(Auth.userId) + "&limit=1", null, true);
                if (r.length() > 0) { JSONObject p = r.getJSONObject(0); ma = J.s(p, "mail_address"); un = J.s(p, "username"); }
            } catch (Exception ignored) { /* profile not readable: fall back to the login email like the website */ }
            String a = resolveAddress(ma, un, Auth.email);
            if (a != null) Store.put("mailAddr", a);
            return a;
        }, cb);
    }
    static boolean encrypted(JSONObject m) {
        for (String k : new String[]{"subject", "body_html", "body_text"}) {
            String v = m.optString(k, "");
            if (v.startsWith("e2ee:") || v.startsWith("e2ee2:")) return true;
        }
        return false;
    }
    static JSONArray opened(JSONArray rows) {
        for (int i = 0; i < rows.length(); i++) {
            MailKey.open(rows.optJSONObject(i));
        }
        return rows;
    }
    static final Pattern PHISH = Pattern.compile("(?i)(verify.{0,20}(account|identity|password)|unusual.{0,20}(sign.?in|activity)|(suspended|disabled|limited).{0,20}account|congratulations.{0,30}(won|prize|lottery)|click here.{0,20}(confirm|verify|update)|urgent.{0,20}(action|response))");
    static final Pattern EXEC = Pattern.compile("(?i)\\.(exe|scr|bat|cmd|com|vbs|js|jar|msi|ps1|dmg|pkg|sh|apk)$");
    /** 0 safe, 1 suspicious, 2 dangerous. */
    static int threat(JSONObject m) {
        if (m.optBoolean("virus_detected")) return 2;
        int score = 0;
        String text = J.s(m, "subject") + " " + J.s(m, "body_text");
        if (PHISH.matcher(text).find()) score += 30;
        JSONArray at = m.optJSONArray("attachments");
        if (at != null) for (int i = 0; i < at.length(); i++) { JSONObject a = at.optJSONObject(i); if (a != null && EXEC.matcher(J.s(a, "filename")).find()) score += 60; }
        if (m.optBoolean("spf_fail") || m.optBoolean("dkim_fail") || m.optBoolean("dmarc_fail")) score += 25;
        return score >= 60 ? 2 : score >= 25 ? 1 : 0;
    }
}

final class MailScreen extends Screen {
    private FrameLayout holder;
    private LinearLayout list;
    private final List<JSONObject> all = new ArrayList<>();
    private String folder = "inbox", addr;
    private EditText query;
    private boolean loaded, more;
    private MailStore local;
    private final java.util.Set<String> filters = new java.util.HashSet<>();
    private static final int PAGE = 100;
    private final java.util.Set<String> selected = new java.util.LinkedHashSet<>();
    private final java.util.Map<String, List<JSONObject>> visible = new java.util.LinkedHashMap<>();
    private JSONArray categories = new JSONArray(), rules = new JSONArray();
    private JSONObject senders = new JSONObject();
    private LinearLayout folderChips, selectionBar, undoBar;
    private final List<String> folderKeys = new ArrayList<>();

    @Override View build() {
        holder = new FrameLayout(c);
        render();
        return holder;
    }
    @Override void onAuth() { if (holder != null) { loaded = false; Store.remove("mailAddr"); render(); } }
    @Override void onShow() { if (Auth.signedIn() && loaded) { local = MailStore.load(); load(false); } }

    private void render() {
        holder.removeAllViews();
        if (!Auth.signedIn()) {
            LinearLayout l = col();
            l.addView(AuthView.build(this, "Sign in to open your 360Mail inbox."));
            holder.addView(scroll(l));
            a.setMailBadge(0);
            return;
        }
        local = MailStore.load();
        LinearLayout root = Ui.vbox(c);
        LinearLayout top = Ui.hbox(c);
        top.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(10), Ui.dp(4));
        folderChips = Ui.hbox(c);
        paintFolders();
        android.widget.HorizontalScrollView chipScroll = new android.widget.HorizontalScrollView(c);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(folderChips);
        top.addView(chipScroll, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        top.addView(named(Ui.iconButton(c, "refresh", v -> load(true)), "Refresh"));
        top.addView(named(Ui.iconButton(c, "sliders", v -> preferences()), "Mail settings"));
        root.addView(top);
        query = Ui.input(c, "Search mail, or from: to: is:unread");
        query.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 14, 4, 14, 6));
        query.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a1, int b1, int c1) { }
            public void onTextChanged(CharSequence x, int a1, int b1, int c1) { if (loaded) paint(); }
            public void afterTextChanged(android.text.Editable x) { }
        });
        root.addView(query);
        LinearLayout quick = Ui.hbox(c);
        for (final String name : new String[]{"Unread", "Starred", "Attachments", "Encrypted"}) {
            TextView chip = Ui.chip(c, name, filters.contains(name));
            chip.setOnClickListener(v -> {
                if (!filters.remove(name)) filters.add(name);
                select((TextView) v, filters.contains(name));
                paint();
            });
            quick.addView(chip);
        }
        android.widget.HorizontalScrollView quickScroll = new android.widget.HorizontalScrollView(c);
        quickScroll.setHorizontalScrollBarEnabled(false);
        quickScroll.setPadding(Ui.dp(14), 0, Ui.dp(14), Ui.dp(6));
        quickScroll.addView(quick);
        root.addView(quickScroll);
        android.widget.HorizontalScrollView selectionScroll = new android.widget.HorizontalScrollView(c);
        selectionScroll.setHorizontalScrollBarEnabled(false);
        selectionScroll.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        selectionBar = Ui.hbox(c);
        selectionScroll.addView(selectionBar);
        root.addView(selectionScroll);
        list = Ui.vbox(c);
        list.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(90));
        android.widget.ScrollView sv = new android.widget.ScrollView(c);
        sv.setFillViewport(true);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        holder.addView(root);

        FrameLayout fab = new FrameLayout(c);
        fab.setBackground(Ui.ripple(Ui.gradient(28)));
        fab.setClickable(true);
        fab.setContentDescription("Compose");
        fab.addView(Ui.icon(c, "edit", 22, 0xFFFFFFFF), new FrameLayout.LayoutParams(Ui.dp(22), Ui.dp(22), Gravity.CENTER));
        fab.setElevation(Ui.dp(6));
        fab.setOnClickListener(v -> a.push(new ComposeScreen("", "", "").from(this)));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(Ui.dp(56), Ui.dp(56), Gravity.BOTTOM | Gravity.END);
        fp.setMargins(0, 0, Ui.dp(18), Ui.dp(18));
        holder.addView(fab, fp);
        load(true);
    }

    private void load(boolean showSpinner) {
        if (showSpinner || !loaded) { list.removeAllViews(); list.addView(Ui.loading(c)); }
        Mail.address(this, (ad, e) -> {
            if (ad == null) {
                list.removeAllViews();
                list.addView(errorState(e != null ? "Couldn't load your mailbox" : "No mailbox found", e != null ? msg(e) : "Your account has no email address on file."));
                return;
            }
            addr = ad;
            loadOrganization(() -> fetch(0));
        });
    }

    private void loadOrganization(final Runnable then) {
        final String mine = "owner_email=eq." + Http.enc(addr);
        async(() -> new JSONObject()
                .put("categories", Api.rest("GET", "mail_categories?select=*&order=created_at.asc&" + mine, null, true))
                .put("senders", Api.rest("GET", "mail_category_rules?select=category_id,sender_email&" + mine, null, true))
                .put("rules", Api.rest("GET", "mail_rules?select=*&order=created_at.asc&" + mine, null, true)),
            (found, error) -> {
                if (error != null) {
                    toast("Rules and categories couldn't be loaded.");
                } else {
                    categories = found.optJSONArray("categories");
                    rules = found.optJSONArray("rules");
                    senders = new JSONObject();
                    JSONArray rows = found.optJSONArray("senders");
                    for (int i = 0; i < rows.length(); i++) {
                        JSONObject row = rows.optJSONObject(i);
                        String id = J.s(row, "category_id");
                        try {
                            if (!senders.has(id)) senders.put(id, new JSONArray());
                            senders.getJSONArray(id).put(J.s(row, "sender_email").toLowerCase(java.util.Locale.US));
                        } catch (org.json.JSONException ignored) { }
                    }
                    paintFolders();
                }
                then.run();
            });
    }

    void organizationChanged() {
        if (addr != null) loadOrganization(() -> {
            applyRules(all);
            paint();
        });
    }

    private void paintFolders() {
        final String[][] builtIn = {{"inbox", "Inbox"}, {"sent", "Sent"}, {"starred", "Starred"}, {"snoozed", "Snoozed"}, {"drafts", "Drafts"},
            {"scheduled", "Scheduled"}, {"archive", "Archive"}, {"spam", "Spam"}, {"trash", "Trash"}};
        folderChips.removeAllViews();
        folderKeys.clear();
        for (String[] entry : builtIn) addFolder(entry[0], entry[1]);
        for (int i = 0; i < categories.length(); i++) {
            JSONObject category = categories.optJSONObject(i);
            addFolder("category:" + J.s(category, "id"), J.s(category, "name"));
        }
    }

    private void addFolder(final String key, String label) {
        TextView chip = Ui.chip(c, label, key.equals(folder));
        chip.setOnClickListener(v -> {
            folder = key;
            selected.clear();
            for (int k = 0; k < folderChips.getChildCount(); k++) {
                select((TextView) folderChips.getChildAt(k), folderKeys.get(k).equals(folder));
            }
            paint();
        });
        folderKeys.add(key);
        folderChips.addView(chip);
    }

    private boolean inFolder(JSONObject message, long now) {
        if (!folder.startsWith("category:")) return local.shows(folder, message, now);
        if (!local.shows("inbox", message, now)) return false;
        JSONArray members = senders.optJSONArray(folder.substring("category:".length()));
        String from = MailLogic.address(J.s(message, "from_addr"));
        for (int i = 0; members != null && i < members.length(); i++) {
            if (members.optString(i).equals(from)) return true;
        }
        return false;
    }

    /** Each message is handled once on this device, so undoing a rule's result by hand sticks. */
    private void applyRules(List<JSONObject> messages) {
        final List<String> read = new ArrayList<>(), star = new ArrayList<>();
        boolean changed = false;
        for (JSONObject message : messages) {
            String id = J.s(message, "id");
            for (int i = 0; i < rules.length(); i++) {
                JSONObject rule = rules.optJSONObject(i);
                if (!rule.optBoolean("enabled", true) || local.in("ruled", id + ":" + J.s(rule, "id")) || !MailLogic.ruleMatches(message, rule)) continue;
                local.mark("ruled", id + ":" + J.s(rule, "id"));
                changed = true;
                JSONObject actions = rule.optJSONObject("actions");
                if (actions == null) continue;
                try {
                    if (actions.optBoolean("mark_read") && !message.optBoolean("read")) { read.add(id); message.put("read", true); }
                    if (actions.optBoolean("star") && !message.optBoolean("starred")) { star.add(id); message.put("starred", true); }
                } catch (org.json.JSONException ignored) { }
                if (actions.optBoolean("archive")) local.move("archived", id, 0);
                else if (actions.optBoolean("spam")) local.move("spam", id, 0);
                else if (actions.optBoolean("trash")) local.move("trash", id, 0);
            }
        }
        if (changed) local.save();
        patch(read, "read");
        patch(star, "starred");
    }

    private void patch(final List<String> ids, final String column) {
        if (ids.isEmpty()) return;
        final String filter = "inbox?id=in.(" + Http.enc(android.text.TextUtils.join(",", ids)) + ")";
        async(() -> Api.rest("PATCH", filter, new JSONObject().put(column, true), false), (r, e) -> { if (e != null) toast("A mail rule couldn't update messages."); });
    }

    private void fetch(final int offset) {
        final String path = "inbox_readable?select=*&owner_email=eq." + Http.enc(addr) + "&order=received_at.desc&limit=" + PAGE + "&offset=" + offset;
        async(() -> Mail.opened(Api.rest("GET", path, null, true)), (rows, err) -> {
            if (err != null) {
                if (offset > 0) { toast("Couldn't load older mail."); return; }
                list.removeAllViews();
                list.addView(errorState("Couldn't load mail", msg(err)));
                return;
            }
            if (offset == 0) all.clear();
            for (int i = 0; i < rows.length(); i++) all.add(rows.optJSONObject(i));
            more = rows.length() == PAGE;
            loaded = true;
            applyRules(all);
            paint();
        });
    }

    private void paint() {
        list.removeAllViews();
        int unread = 0;
        for (JSONObject m : all) if (!m.optBoolean("read") && "in".equals(J.s(m, "direction"))) unread++;
        a.setMailBadge(unread);
        if (folder.equals("drafts")) {
            selected.clear();
            paintSelection();
            paintDrafts();
            return;
        }
        int shown = 0;
        long now = System.currentTimeMillis();
        String search = query == null ? "" : query.getText().toString();
        visible.clear();
        for (java.util.Map.Entry<String, List<JSONObject>> thread : MailLogic.threads(all).entrySet()) {
            List<JSONObject> here = new ArrayList<>();
            boolean found = false;
            for (JSONObject m : thread.getValue()) {
                if (!inFolder(m, now)) continue;
                here.add(m);
                if (filtered(m) && MailLogic.matches(m, search, Mail.encrypted(m))) found = true;
            }
            if (found) visible.put(thread.getKey(), here);
        }
        selected.retainAll(visible.keySet());
        paintSelection();
        for (java.util.Map.Entry<String, List<JSONObject>> thread : visible.entrySet()) {
            list.addView(swipeable(thread.getKey(), thread.getValue()));
            shown++;
        }
        if (shown == 0) {
            boolean narrowed = !filters.isEmpty() || (query != null && query.getText().length() > 0);
            list.addView(Ui.state(c, folder.equals("starred") ? "star" : "inbox", narrowed ? "No matches" : folder.equals("inbox") ? "Inbox is empty" : "Nothing here", folder.equals("inbox") && !narrowed ? "New messages appear here." : ""));
        }
        if (more) {
            TextView older = Ui.button(c, "Load older mail", 1);
            older.setOnClickListener(v -> { older.setEnabled(false); older.setText("Loading\u2026"); fetch(all.size()); });
            list.addView(older);
        }
    }

    private View swipeable(String key, final List<JSONObject> messages) {
        View content = row(key, messages);
        if (!selected.isEmpty() || !(folder.equals("inbox") || folder.equals("starred") || folder.equals("sent"))) {
            return content;
        }
        return new MailSwipe(c, content,
            () -> move(messages, "archived", 0),
            () -> move(messages, "trash", 0));
    }

    private boolean filtered(JSONObject m) {
        if (filters.contains("Unread") && (m.optBoolean("read") || !"in".equals(J.s(m, "direction")))) return false;
        if (filters.contains("Starred") && !m.optBoolean("starred")) return false;
        if (filters.contains("Encrypted") && !Mail.encrypted(m) && !m.optBoolean("_decrypted")) return false;
        JSONArray attachments = m.optJSONArray("attachments");
        return !filters.contains("Attachments") || (attachments != null && attachments.length() > 0);
    }

    private void paintDrafts() {
        JSONArray drafts = local.drafts();
        if (drafts.length() == 0) {
            list.addView(Ui.state(c, "edit", "No drafts", "Unsent messages are kept on this device."));
            return;
        }
        for (int i = 0; i < drafts.length(); i++) {
            final JSONObject draft = drafts.optJSONObject(i);
            if (draft == null) continue;
            LinearLayout r = Ui.hbox(c);
            r.setPadding(Ui.dp(6), Ui.dp(12), Ui.dp(6), Ui.dp(12));
            r.setBackground(Ui.ripple(null));
            r.setClickable(true);
            LinearLayout b = Ui.vbox(c);
            b.addView(single(Auth.firstNonEmpty(J.s(draft, "subject"), "(no subject)"), 14.5f, Ui.TXT, true));
            b.addView(single(Auth.firstNonEmpty(J.s(draft, "to"), "No recipient"), 12.5f, Ui.MUT, false));
            r.addView(b, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            r.addView(named(Ui.iconButton(c, "trash", v -> { local.removeDraft(J.s(draft, "id")); local.save(); paint(); }), "Discard draft"));
            r.setOnClickListener(v -> a.push(new ComposeScreen(J.s(draft, "to"), J.s(draft, "subject"), J.s(draft, "body")).draft(J.s(draft, "id"), J.s(draft, "html")).copies(J.s(draft, "cc"), J.s(draft, "bcc")).from(this)));
            list.addView(r);
        }
    }

    private TextView single(String value, float size, int color, boolean bold) {
        TextView t = Ui.text(c, value, size, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    private void select(TextView chip, boolean on) {
        chip.setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
        chip.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
        chip.setSelected(on);
    }

    private static View named(View view, String label) {
        view.setContentDescription(label);
        return view;
    }

    void menu(final List<JSONObject> messages, final Runnable after) {
        final boolean trashed = local.in("trash", J.s(messages.get(0), "id"));
        final List<String> items = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        boolean anyUnread = false, anyIncoming = false, moved = false;
        for (JSONObject m : messages) {
            String id = J.s(m, "id");
            if ("in".equals(J.s(m, "direction"))) {
                anyIncoming = true;
                if (!m.optBoolean("read")) anyUnread = true;
            }
            if (local.in("archived", id) || local.in("spam", id) || local.in("snoozed", id)) moved = true;
        }
        if (anyIncoming) {
            final boolean read = anyUnread;
            items.add(read ? "Mark read" : "Mark unread");
            actions.add(() -> { setRead(messages, read); after.run(); });
        }
        items.add("Star");
        actions.add(() -> { star(messages); after.run(); });
        if (trashed) {
            items.add("Restore");
            actions.add(() -> { move(messages, null, 0); after.run(); });
            items.add("Delete forever");
            actions.add(() -> deleteForever(messages, after));
        } else {
            if (moved) {
                items.add("Move to inbox");
                actions.add(() -> { move(messages, null, 0); after.run(); });
            }
            items.add("Archive");
            actions.add(() -> { move(messages, "archived", 0); after.run(); });
            items.add("Snooze");
            actions.add(() -> snooze(messages, after));
            if (anyIncoming) {
                items.add("Report spam");
                actions.add(() -> { move(messages, "spam", 0); after.run(); });
                items.add("Block sender");
                actions.add(() -> {
                    for (JSONObject m : messages) if ("in".equals(J.s(m, "direction"))) local.block(J.s(m, "from_addr"));
                    commit();
                    after.run();
                });
            }
            items.add("Move to Trash");
            actions.add(() -> { move(messages, "trash", 0); after.run(); });
        }
        new Popup.Builder(a).setItems(items.toArray(new String[0]), (d, which) -> actions.get(which).run()).show();
    }

    private void move(List<JSONObject> messages, String status, long until) {
        final java.util.Map<String, Object[]> before = new java.util.HashMap<>();
        for (JSONObject m : messages) {
            String id = J.s(m, "id");
            before.put(id, local.placement(id));
            if (status == null) local.restore(id);
            else local.move(status, id, until);
        }
        selected.clear();
        commit();
        offerUndo(moveLabel(status), before);
    }

    private static String moveLabel(String status) {
        if (status == null) return "Moved to inbox";
        switch (status) {
            case "archived": return "Archived";
            case "spam": return "Reported as spam";
            case "trash": return "Moved to Trash";
            default: return "Snoozed";
        }
    }

    private void offerUndo(String label, final java.util.Map<String, Object[]> before) {
        if (undoBar != null) holder.removeView(undoBar);
        final LinearLayout bar = Ui.hbox(c);
        undoBar = bar;
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(6), Ui.dp(4));
        bar.setBackground(Ui.shape(Ui.TXT, 10, 0));
        bar.setElevation(Ui.dp(8));
        bar.addView(Ui.text(c, label, 14, Ui.BG, false), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView undo = Ui.text(c, "Undo", 14, Ui.ACC, true);
        undo.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        undo.setClickable(true);
        undo.setOnClickListener(v -> {
            for (java.util.Map.Entry<String, Object[]> entry : before.entrySet()) {
                Object[] was = entry.getValue();
                if (was == null) local.restore(entry.getKey());
                else local.move((String) was[0], entry.getKey(), (Long) was[1]);
            }
            holder.removeView(bar);
            commit();
        });
        bar.addView(undo);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM);
        params.setMargins(Ui.dp(12), 0, Ui.dp(86), Ui.dp(22));
        holder.addView(bar, params);
        bar.setTranslationY(Ui.dp(96));
        bar.animate().translationY(0).setDuration(220);
        bar.postDelayed(() -> holder.removeView(bar), 6500);
    }

    private void snooze(final List<JSONObject> messages, final Runnable after) {
        final String[] labels = {"In 3 hours", "Tomorrow at 8 AM", "In a week at 8 AM"};
        new Popup.Builder(a).setTitle("Snooze until").setItems(labels, (d, which) -> {
            java.util.Calendar when = java.util.Calendar.getInstance();
            if (which == 0) {
                when.add(java.util.Calendar.HOUR_OF_DAY, 3);
            } else {
                when.add(java.util.Calendar.DAY_OF_YEAR, which == 1 ? 1 : 7);
                when.set(java.util.Calendar.HOUR_OF_DAY, 8);
                when.set(java.util.Calendar.MINUTE, 0);
            }
            move(messages, "snoozed", when.getTimeInMillis());
            after.run();
        }).show();
    }

    private static List<String> ids(List<JSONObject> messages) {
        List<String> ids = new ArrayList<>();
        for (JSONObject m : messages) ids.add(J.s(m, "id"));
        return ids;
    }

    private String matching(List<JSONObject> messages) {
        return "inbox?id=in.(" + Http.enc(android.text.TextUtils.join(",", ids(messages))) + ")";
    }

    private void setRead(List<JSONObject> messages, boolean read) {
        for (JSONObject m : messages) {
            try { m.put("read", read); } catch (org.json.JSONException ignored) { }
        }
        selected.clear();
        paint();
        final String path = matching(messages);
        async(() -> Api.rest("PATCH", path, new JSONObject().put("read", read), false), (r, e) -> { if (e != null) toast("Couldn't update messages."); });
    }

    private void star(List<JSONObject> messages) {
        for (JSONObject m : messages) {
            try { m.put("starred", true); } catch (org.json.JSONException ignored) { }
        }
        selected.clear();
        paint();
        final String path = matching(messages);
        async(() -> Api.rest("PATCH", path, new JSONObject().put("starred", true), false), (r, e) -> { if (e != null) toast("Couldn't update star."); });
    }

    private void deleteForever(final List<JSONObject> messages, final Runnable after) {
        new Popup.Builder(a).setTitle("Delete forever?").setMessage("This permanently removes " + (messages.size() == 1 ? "the message." : messages.size() + " messages."))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", (d, w) -> {
                final String path = matching(messages);
                async(() -> Api.rest("DELETE", path, null, false), (r, e) -> {
                    if (e != null) { toast("Couldn't delete."); return; }
                    for (JSONObject m : messages) local.restore(J.s(m, "id"));
                    local.save();
                    selected.clear();
                    all.removeAll(messages);
                    paint();
                    after.run();
                });
            }).show();
    }

    private void commit() {
        local.save();
        paint();
    }

    private void toggleSelected(String key) {
        if (!selected.remove(key)) selected.add(key);
        paint();
    }

    private List<JSONObject> selectedMessages() {
        List<JSONObject> messages = new ArrayList<>();
        for (String key : selected) messages.addAll(visible.get(key));
        return messages;
    }

    private void paintSelection() {
        selectionBar.removeAllViews();
        if (selected.isEmpty()) return;
        selectionBar.setPadding(0, 0, 0, Ui.dp(6));
        selectionBar.addView(Ui.text(c, selected.size() + " selected", 13, Ui.TXT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 10, 0));
        action("All", () -> { selected.addAll(visible.keySet()); paint(); });
        if (!folder.equals("trash")) {
            action("Archive", () -> move(selectedMessages(), "archived", 0));
            action("Trash", () -> move(selectedMessages(), "trash", 0));
        }
        action("More", () -> menu(selectedMessages(), () -> { }));
        action("Cancel", () -> { selected.clear(); paint(); });
    }

    private void action(String label, Runnable run) {
        TextView chip = Ui.chip(c, label, false);
        chip.setOnClickListener(v -> run.run());
        selectionBar.addView(chip);
    }

    @Override boolean onBack() {
        if (selected.isEmpty()) return false;
        selected.clear();
        paint();
        return true;
    }

    private void preferences() {
        final LinearLayout form = Ui.vbox(c);
        final EditText signature = Ui.input(c, "Signature");
        signature.setSingleLine(false);
        signature.setMinLines(3);
        signature.setGravity(Gravity.TOP);
        signature.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        signature.setText(local.signature());
        form.addView(signature);
        final boolean[] on = {local.signatureOn()};
        final TextView toggle = Ui.chip(c, "Add signature", on[0]);
        toggle.setOnClickListener(v -> { on[0] = !on[0]; select(toggle, on[0]); });
        form.addView(toggle);
        final int[] delays = {0, 5, 10, 20};
        final int[] delay = {local.undoSeconds()};
        TextView heading = Ui.text(c, "Undo send", 13, Ui.MUT, false);
        form.addView(heading, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 14, 0, 6));
        final LinearLayout options = Ui.hbox(c);
        for (final int seconds : delays) {
            TextView option = Ui.chip(c, seconds == 0 ? "Off" : seconds + "s", seconds == delay[0]);
            option.setOnClickListener(v -> {
                delay[0] = seconds;
                for (int k = 0; k < options.getChildCount(); k++) select((TextView) options.getChildAt(k), delays[k] == seconds);
            });
            options.addView(option);
        }
        form.addView(options);
        final Popup[] open = new Popup[1];
        TextView keyButton = Ui.button(c, MailKey.present() ? "Remove encryption key" : "Import encryption key", 1);
        keyButton.setOnClickListener(v -> {
            open[0].dismiss();
            if (MailKey.present()) {
                MailKey.forget();
                load(true);
            } else {
                a.pickFile("*/*", this::readKeyFile);
            }
        });
        form.addView(keyButton, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 14, 0, 0));
        TextView manageRules = Ui.button(c, "Mail rules", 1);
        manageRules.setOnClickListener(v -> {
            open[0].dismiss();
            if (addr != null) a.push(new MailRulesScreen(addr, this));
        });
        form.addView(manageRules, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 14, 0, 8));
        TextView manageCategories = Ui.button(c, "Categories", 1);
        manageCategories.setOnClickListener(v -> {
            open[0].dismiss();
            if (addr != null) a.push(new MailCategoriesScreen(addr, this, senders));
        });
        form.addView(manageCategories);
        open[0] = new Popup.Builder(a).setTitle("Mail settings").setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> { local.preferences(signature.getText().toString(), on[0], delay[0]); local.save(); })
            .create();
        open[0].show();
    }

    private void readKeyFile(final android.net.Uri uri) {
        async(() -> {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = c.getContentResolver().openInputStream(uri)) {
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > 65536) throw new java.io.IOException("That file is too large to be a key.");
                }
            }
            return out.toString("UTF-8");
        }, (json, error) -> {
            if (error != null) { toast(msg(error)); return; }
            askPassphrase(json);
        });
    }

    private void askPassphrase(final String json) {
        final EditText input = Ui.input(c, "Passphrase");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new Popup.Builder(a).setTitle("Import encryption key").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Import", (d, w) -> {
                final char[] passphrase = input.getText().toString().toCharArray();
                async(() -> { MailKey.importFile(json, passphrase); return true; }, (ok, error) -> {
                    if (error != null) { toast(msg(error)); return; }
                    toast("Key imported");
                    load(true);
                });
            })
            .show();
    }

    private View errorState(String title, String msg) {
        LinearLayout l = Ui.vbox(c);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.addView(Ui.state(c, "alert", title, msg));
        TextView retry = Ui.button(c, "Try again", 1);
        retry.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 0));
        retry.setOnClickListener(v -> { Store.remove("mailAddr"); load(true); });
        l.addView(retry);
        return l;
    }

    private View row(final String key, final List<JSONObject> messages) {
        final JSONObject m = messages.get(0);
        boolean in = "in".equals(J.s(m, "direction"));
        boolean unread = false, starred = false;
        for (JSONObject each : messages) {
            if (!each.optBoolean("read") && "in".equals(J.s(each, "direction"))) unread = true;
            if (each.optBoolean("starred")) starred = true;
        }
        boolean checked = selected.contains(key);
        boolean enc = Mail.encrypted(m);
        LinearLayout r = Ui.hbox(c);
        r.setGravity(Gravity.TOP);
        r.setPadding(Ui.dp(6), Ui.dp(12), Ui.dp(6), Ui.dp(12));
        r.setBackground(Ui.ripple(checked ? Ui.shape(Ui.CARD, 12, Ui.ACC) : null));
        r.setClickable(true);
        r.setSelected(checked);
        String who = in ? J.s(m, "from_addr") : J.s(m, "to_addr");
        TextView av = Ui.text(c, checked ? "\u2713" : Fmt.initials(who), 14, 0xFFFFFFFF, true);
        av.setGravity(Gravity.CENTER);
        av.setBackground(checked ? Ui.shape(Ui.ACC, 20, 0) : Ui.gradient(20));
        av.setContentDescription("Select conversation");
        av.setOnClickListener(v -> toggleSelected(key));
        r.addView(av, Ui.lp(Ui.dp(40), Ui.dp(40), 0, 0, 12, 0));
        LinearLayout b = Ui.vbox(c);
        LinearLayout t = Ui.hbox(c);
        TextView from = Ui.text(c, who, 14.5f, Ui.TXT, true);
        from.setSingleLine(true); from.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!unread) from.setTypeface(android.graphics.Typeface.DEFAULT);
        t.addView(from, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        if (messages.size() > 1) t.addView(Ui.text(c, String.valueOf(messages.size()), 11.5f, Ui.MUT, true), Ui.lp(Ui.WRAP, Ui.WRAP, 4, 0, 6, 0));
        if (starred) t.addView(Ui.icon(c, "star-fill", 14, 0xFFF59E0B), Ui.lp(Ui.dp(14), Ui.dp(14), 4, 0, 4, 0));
        t.addView(Ui.text(c, Fmt.rel(J.s(m, "received_at")), 11.5f, Ui.MUT, false));
        b.addView(t);
        String subj = enc ? "Encrypted message" : Auth.firstNonEmpty(J.s(m, "subject"), "(no subject)");
        TextView sj = Ui.text(c, subj, 13.5f, Ui.TXT, unread);
        sj.setSingleLine(true); sj.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.addView(sj);
        String pv = enc ? "End-to-end encrypted" : Rows.stripTags(Auth.firstNonEmpty(J.s(m, "body_text"), J.s(m, "body_html")));
        TextView p = Ui.text(c, pv, 12.5f, Ui.MUT, false);
        p.setSingleLine(true); p.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.addView(p);
        r.addView(b, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        r.setOnClickListener(v -> {
            if (selected.isEmpty()) a.push(new MailReadScreen(key, messages, this, addr));
            else toggleSelected(key);
        });
        r.setOnLongClickListener(v -> { toggleSelected(key); return true; });
        r.addView(named(Ui.iconButton(c, "more", v -> menu(messages, () -> { })), "Message actions"));
        if (unread) { View dot = new View(c); dot.setBackground(Ui.shape(Ui.ACC, 4, 0)); r.addView(dot, Ui.lp(Ui.dp(8), Ui.dp(8), 8, 6, 0, 0)); }
        return r;
    }

    void changed() { if (list != null) paint(); }
    void reload() {
        if (list == null) return;
        local = MailStore.load();
        paint();
    }
    void remove(JSONObject m) { all.remove(m); changed(); }

    List<String> contacts() {
        java.util.Set<String> found = new java.util.LinkedHashSet<>();
        for (JSONObject m : all) {
            String value = MailLogic.address(J.s(m, "in".equals(J.s(m, "direction")) ? "from_addr" : "to_addr"));
            if (!value.isEmpty()) found.add(value);
        }
        return new ArrayList<>(found);
    }
}

final class MailReadScreen extends Screen {
    private final String key;
    private final List<JSONObject> messages = new ArrayList<>();
    private final MailScreen owner;
    private final String address;
    private final java.util.Set<String> open = new java.util.HashSet<>();
    private LinearLayout thread;

    MailReadScreen(String key, List<JSONObject> loaded, MailScreen owner, String address) {
        this.key = key;
        this.owner = owner;
        this.address = address;
        messages.addAll(loaded);
        open.add(J.s(messages.get(0), "id"));
    }

    @Override String title() { return messages.size() > 1 ? "Conversation" : "Message"; }

    @Override View[] actions() {
        final JSONObject latest = messages.get(0);
        final FrameLayout star = Ui.iconButton(a, latest.optBoolean("starred") ? "star-fill" : "star", null);
        star.setOnClickListener(v -> toggleStar(star));
        star.setContentDescription("Star");
        FrameLayout menu = Ui.iconButton(a, "more", v -> owner.menu(messages, () -> a.onBackPressed()));
        menu.setContentDescription("Message actions");
        return new View[]{star, menu};
    }

    private void toggleStar(final FrameLayout button) {
        final JSONObject latest = messages.get(0);
        final boolean now = !latest.optBoolean("starred");
        try { latest.put("starred", now); } catch (org.json.JSONException ignored) { }
        ((android.widget.ImageView) button.getChildAt(0)).setImageDrawable(Icons.drawable(c, now ? "star-fill" : "star", now ? 0xFFF59E0B : Ui.TXT));
        owner.changed();
        async(() -> Api.rest("PATCH", "inbox?id=eq." + Http.enc(J.s(latest, "id")), new JSONObject().put("starred", now), false), (r, e) -> { if (e != null) toast("Couldn't update star."); });
    }

    @Override View build() {
        LinearLayout page = col();
        thread = Ui.vbox(c);
        page.addView(thread);
        paint();
        markRead();
        fetchRest();
        return scroll(page);
    }

    /** The list only holds the newest pages, so older replies are fetched by thread key. */
    private void fetchRest() {
        String threadKey = J.s(messages.get(0), "thread_key");
        if (threadKey.isEmpty()) return;
        final String path = "inbox_readable?select=*&owner_email=eq." + Http.enc(address) + "&thread_key=eq." + Http.enc(threadKey) + "&order=received_at.desc&limit=200";
        async(() -> Mail.opened(Api.rest("GET", path, null, true)), (rows, error) -> {
            if (error != null) return;
            java.util.Set<String> have = new java.util.HashSet<>();
            for (JSONObject m : messages) have.add(J.s(m, "id"));
            MailStore store = MailStore.load();
            boolean added = false;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                String id = J.s(row, "id");
                if (have.contains(id) || store.in("trash", id)) continue;
                messages.add(row);
                added = true;
            }
            if (!added) return;
            java.util.Collections.sort(messages, (x, y) -> Long.compare(MailLogic.time(J.s(y, "received_at")), MailLogic.time(J.s(x, "received_at"))));
            paint();
        });
    }

    private void markRead() {
        final List<String> ids = new ArrayList<>();
        for (JSONObject m : messages) {
            if (!"in".equals(J.s(m, "direction")) || m.optBoolean("read")) continue;
            try { m.put("read", true); } catch (org.json.JSONException ignored) { }
            ids.add(J.s(m, "id"));
        }
        if (ids.isEmpty()) return;
        owner.changed();
        final String path = "inbox?id=in.(" + Http.enc(android.text.TextUtils.join(",", ids)) + ")";
        async(() -> Api.rest("PATCH", path, new JSONObject().put("read", true), false), (r, e) -> { });
    }

    private void paint() {
        thread.removeAllViews();
        JSONObject newest = messages.get(0);
        TextView subject = Ui.text(c, Mail.encrypted(newest) ? "Encrypted message" : Auth.firstNonEmpty(J.s(newest, "subject"), "(no subject)"), 21, Ui.TXT, true);
        subject.setLineSpacing(0, 1.1f);
        thread.addView(subject);
        thread.addView(message(newest));
        if (!Mail.encrypted(newest)) thread.addView(replyRow(newest));
        for (int i = 1; i < messages.size(); i++) thread.addView(message(messages.get(i)));
    }

    private View message(final JSONObject m) {
        final String id = J.s(m, "id");
        final boolean in = "in".equals(J.s(m, "direction"));
        final boolean encrypted = Mail.encrypted(m);
        boolean expanded = open.contains(id);
        LinearLayout block = Ui.vbox(c);
        LinearLayout who = Ui.hbox(c);
        who.setPadding(0, Ui.dp(14), 0, Ui.dp(14));
        TextView avatar = Ui.text(c, Fmt.initials(in ? J.s(m, "from_addr") : J.s(m, "to_addr")), 15, 0xFFFFFFFF, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Ui.gradient(22));
        who.addView(avatar, Ui.lp(Ui.dp(44), Ui.dp(44), 0, 0, 12, 0));
        LinearLayout names = Ui.vbox(c);
        names.addView(Ui.text(c, in ? J.s(m, "from_addr") : "To: " + J.s(m, "to_addr"), 14.5f, Ui.TXT, true));
        String copies = J.s(m, "cc_addr").isEmpty() ? "" : "Cc: " + J.s(m, "cc_addr");
        if (!J.s(m, "bcc_addr").isEmpty()) copies = (copies + "  Bcc: " + J.s(m, "bcc_addr")).trim();
        if (!copies.isEmpty()) names.addView(Ui.text(c, copies, 12, Ui.MUT, false));
        names.addView(Ui.text(c, Fmt.full(J.s(m, "received_at")), 12, Ui.MUT, false));
        who.addView(names, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        who.setClickable(true);
        who.setOnClickListener(v -> {
            if (!open.remove(id)) open.add(id);
            paint();
        });
        block.addView(who);
        if (!expanded) return block;

        LinearLayout pills = Ui.hbox(c);
        int threat = Mail.threat(m);
        if (encrypted || m.optBoolean("_decrypted")) pills.addView(pill("Encrypted", true));
        if (threat == 2) pills.addView(pill("Dangerous: do not open links", false));
        else if (threat == 1) pills.addView(pill("Suspicious content", false));
        if (m.optBoolean("self_destruct")) pills.addView(pill("Self-destructs after reading", false));
        if (pills.getChildCount() > 0) block.addView(pills, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 12));

        if (encrypted) {
            block.addView(Ui.state(c, "lock", "Cannot decrypt yet", MailKey.present()
                ? "This message was encrypted to a different key than the one imported here."
                : "To read it here, choose Copy to phone in 360 Mail on the web, then Import encryption key in Mail settings."));
        } else {
            String html = J.s(m, "body_html"), text = J.s(m, "body_text");
            TextView body = Ui.text(c, "", 15.5f, Ui.TXT, false);
            body.setLineSpacing(0, 1.35f);
            body.setLinkTextColor(Ui.ACC);
            if (!html.isEmpty()) {
                HtmlReader.Result result = HtmlReader.extract("<body>" + html + "</body>", "https://360-search.com/");
                body.setText(Html.fromHtml(result.textLen > 0 ? result.html : Html.escapeHtml(text)));
            } else {
                body.setText(text.isEmpty() ? "No message body." : text);
            }
            body.setMovementMethod(LinkMovementMethod.getInstance());
            block.addView(body);
            block.addView(Ui.text(c, "Remote images are never loaded, so senders can't track when you open this.", 11.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 16, 0, 0));
            attachments(block, m);
        }

        if (in && m.optBoolean("self_destruct")) {
            block.addView(Ui.text(c, "This message was set to self-destruct. It has been removed from your mailbox and will disappear when you leave.", 12, Ui.WARN, true), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 16, 0, 0));
            async(() -> Api.rest("DELETE", "inbox?id=eq." + Http.enc(id), null, false), (r, e) -> { if (e == null) owner.remove(m); });
        }
        return block;
    }

    private void attachments(LinearLayout block, JSONObject m) {
        JSONArray found = m.optJSONArray("attachments");
        if (found == null || found.length() == 0) return;
        block.addView(Ui.label(c, "Attachments"));
        for (int i = 0; i < found.length(); i++) {
            final JSONObject file = found.optJSONObject(i);
            if (file == null) continue;
            final String name = Auth.firstNonEmpty(J.s(file, "filename"), "attachment");
            final boolean executable = Mail.EXEC.matcher(name).find();
            TextView button = Ui.button(c, executable ? name + "  (executable)" : name, 1);
            button.setContentDescription("Download " + name);
            button.setOnClickListener(v -> {
                if (!executable) {
                    MailFiles.download(this, file, name);
                    return;
                }
                new Popup.Builder(a).setTitle("Download executable file?").setMessage("Files like this can harm your device. Only continue if you trust the sender.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Download", (d, w) -> MailFiles.download(this, file, name))
                    .show();
            });
            block.addView(button);
        }
    }

    private View replyRow(final JSONObject m) {
        boolean in = "in".equals(J.s(m, "direction"));
        LinearLayout row = Ui.hbox(c);
        row.setPadding(0, Ui.dp(20), 0, 0);
        TextView reply = Ui.button(c, "Reply", 1), forward = Ui.button(c, "Forward", 1);
        LinearLayout.LayoutParams left = Ui.weight(1f);
        left.rightMargin = Ui.dp(8);
        row.addView(reply, left);
        row.addView(forward, Ui.weight(1f));
        final String subject = J.s(m, "subject");
        reply.setOnClickListener(v -> a.push(new ComposeScreen(MailLogic.address(J.s(m, in ? "from_addr" : "to_addr")), subject.regionMatches(true, 0, "Re:", 0, 3) ? subject : "Re: " + subject, "").replyTo(m).from(owner)));
        forward.setOnClickListener(v -> a.push(new ComposeScreen("", "Fwd: " + subject, "\n\n--- Forwarded ---\nFrom: " + J.s(m, "from_addr") + "\n\n" + J.s(m, "body_text")).from(owner)));
        return row;
    }

    private View pill(String label, boolean ok) {
        TextView pill = Ui.text(c, label, 11.5f, ok ? Ui.OK : Ui.WARN, true);
        pill.setBackground(Ui.shape(ok ? 0x2216A34A : 0x22D97706, 12, 0));
        pill.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(4));
        pill.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 8, 0));
        return pill;
    }
}

final class ComposeScreen extends Screen {
    private static final int MAX_FILES = 20;
    private static final long MAX_BYTES = 24L * 1024 * 1024;
    private final String to0, subj0, body0;
    private String html0 = "";
    private String cc0 = "", bcc0 = "";
    private EditText cc, bcc;
    private String draftId = java.util.UUID.randomUUID().toString();
    private String requestId, requestPrint;
    private JSONObject parent;
    private MailScreen owner;
    private EditText to, sub, body;
    private final List<JSONObject> files = new ArrayList<>();
    private long fileBytes, sendAt, expireAt;
    private boolean selfDestruct, done, busy;
    private Runnable countdown;

    ComposeScreen(String to, String subj, String body) { to0 = to; subj0 = subj; body0 = body; }
    ComposeScreen draft(String id, String html) { draftId = id; html0 = html; return this; }
    ComposeScreen replyTo(JSONObject message) { parent = message; return this; }
    ComposeScreen from(MailScreen screen) { owner = screen; return this; }
    ComposeScreen copies(String copyTo, String blindTo) { cc0 = copyTo; bcc0 = blindTo; return this; }
    @Override String title() { return "New message"; }

    @Override View build() {
        LinearLayout l = col();
        to = Ui.input(c, "To");
        to.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        to.setText(to0);
        sub = Ui.input(c, "Subject");
        sub.setText(subj0);
        body = Ui.input(c, "Write your message");
        body.setSingleLine(false); body.setMinLines(8); body.setGravity(Gravity.TOP);
        body.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        body.setText(html0.isEmpty() ? body0 : Html.fromHtml(html0, Html.FROM_HTML_MODE_COMPACT));
        final LinearLayout suggestions = Ui.vbox(c);
        to.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a1, int b1, int c1) { }
            public void onTextChanged(CharSequence x, int a1, int b1, int c1) { suggest(suggestions, x.toString().trim().toLowerCase(Locale.US)); }
            public void afterTextChanged(android.text.Editable x) { }
        });
        cc = Ui.input(c, "Cc");
        bcc = Ui.input(c, "Bcc");
        cc.setInputType(to.getInputType());
        bcc.setInputType(to.getInputType());
        cc.setText(cc0);
        bcc.setText(bcc0);
        final boolean filled = !cc0.isEmpty() || !bcc0.isEmpty();
        cc.setVisibility(filled ? View.VISIBLE : View.GONE);
        bcc.setVisibility(cc.getVisibility());
        final TextView addCopies = Ui.chip(c, "Add Cc or Bcc", false);
        addCopies.setVisibility(View.GONE);
        addCopies.setOnClickListener(v -> {
            addCopies.setVisibility(View.GONE);
            cc.setVisibility(View.VISIBLE);
            bcc.setVisibility(View.VISIBLE);
            cc.requestFocus();
        });
        if (!filled) {
            async(() -> Api.fn("send-email", "POST", null, new JSONObject().put("probe", true)), (answer, error) -> {
                if (error == null && answer.optBoolean("copies")) addCopies.setVisibility(View.VISIBLE);
            });
        }
        l.addView(to); l.addView(suggestions);
        l.addView(addCopies, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 8));
        l.addView(cc); l.addView(bcc); l.addView(sub);
        l.addView(MailRich.toolbar(this, body), Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
        l.addView(body);

        final LinearLayout attached = Ui.vbox(c);
        l.addView(attached);
        LinearLayout options = Ui.hbox(c);
        TextView attach = Ui.chip(c, "Attach", false);
        attach.setOnClickListener(v -> a.pickFile("*/*", uri -> addFile(uri, attached)));
        options.addView(attach);
        final TextView schedule = Ui.chip(c, "Schedule", false);
        schedule.setOnClickListener(v -> {
            if (sendAt > 0) { sendAt = 0; mark(schedule, "Schedule", false); return; }
            pickTime(when -> { sendAt = when; mark(schedule, "Send " + stamp(when), true); });
        });
        options.addView(schedule);
        final TextView expire = Ui.chip(c, "Expires", false);
        expire.setOnClickListener(v -> {
            if (expireAt > 0) { expireAt = 0; mark(expire, "Expires", false); return; }
            pickTime(when -> { expireAt = when; mark(expire, "Expires " + stamp(when), true); });
        });
        options.addView(expire);
        final TextView burn = Ui.chip(c, "Self-destruct", false);
        burn.setOnClickListener(v -> { selfDestruct = !selfDestruct; mark(burn, "Self-destruct", selfDestruct); });
        options.addView(burn);
        android.widget.HorizontalScrollView optionScroll = new android.widget.HorizontalScrollView(c);
        optionScroll.setHorizontalScrollBarEnabled(false);
        optionScroll.addView(options);
        l.addView(optionScroll, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 12));

        l.addView(Ui.text(c, "Messages to 360 addresses with a published key are end-to-end encrypted. Attachments and external delivery are not.", 11.5f, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 12));
        final TextView err = Ui.text(c, "", 13, Ui.BAD, false);
        final TextView send = Ui.button(c, "Send", 0);
        send.setOnClickListener(v -> start(send, err));
        l.addView(send);
        l.addView(err);
        return scroll(l);
    }

    private void start(final TextView send, final TextView err) {
        if (countdown != null) {
            send.removeCallbacks(countdown);
            countdown = null;
            send.setText("Send");
            return;
        }
        if (busy) return;
        if (!to.getText().toString().trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) { err.setText("Enter a valid recipient address."); return; }
        if (sub.getText().toString().trim().isEmpty() && body.getText().toString().trim().isEmpty()) { err.setText("Add a subject or a message."); return; }
        err.setText("");
        a.hideKeyboard();
        final int[] left = {sendAt > 0 ? 0 : MailStore.load().undoSeconds()};
        if (left[0] == 0) { deliver(send, err); return; }
        countdown = new Runnable() {
            @Override public void run() {
                if (!alive) return;
                if (left[0] == 0) { countdown = null; deliver(send, err); return; }
                send.setText("Undo send (" + left[0] + ")");
                left[0]--;
                send.postDelayed(this, 1000);
            }
        };
        countdown.run();
    }

    private void deliver(final TextView send, final TextView err) {
        busy = true;
        send.setEnabled(false);
        send.setText("Sending\u2026");
        final String recipient = to.getText().toString().trim();
        final JSONArray copies = MailLogic.addresses(cc.getText().toString());
        final JSONArray blindCopies = MailLogic.addresses(bcc.getText().toString());
        final String subject = sub.getText().toString().trim();
        final MailStore preferences = MailStore.load();
        final String text = preferences.signed(body.getText().toString());
        final String formatted = MailRich.html(body.getText());
        async(() -> {
            String signature = Html.escapeHtml(preferences.signed("").trim()).replace("\n", "<br>");
            String html = signature.isEmpty() ? formatted : formatted + "<br><br>" + signature;
            JSONObject payload = new JSONObject().put("to", recipient).put("subject", subject).put("html", html).put("text", text)
                .put("e2ee", false).put("attachments", new JSONArray(files)).put("selfDestruct", selfDestruct)
                .put("scheduledAt", sendAt > 0 ? iso(sendAt) : JSONObject.NULL)
                .put("expiresAt", expireAt > 0 ? iso(expireAt) : JSONObject.NULL);
            if (copies.length() > 0) payload.put("cc", copies);
            if (blindCopies.length() > 0) payload.put("bcc", blindCopies);
            if (parent != null) thread(payload);
            String print = payload.toString();
            if (!print.equals(requestPrint)) {
                requestPrint = print;
                requestId = java.util.UUID.randomUUID().toString();
            }
            if (MailLogic.is360(recipient) && copies.length() == 0 && blindCopies.length() == 0) {
                java.security.PublicKey key = MailCrypto.recipientKey(recipient.toLowerCase(Locale.US));
                if (key != null) {
                    payload.put("subject", MailCrypto.encrypt(subject, key)).put("html", MailCrypto.encrypt(html, key))
                        .put("text", MailCrypto.encrypt(text, key)).put("e2ee", true);
                }
            }
            return Api.fn("send-email", "POST", null, payload.put("clientRequestId", requestId));
        }, (j, e) -> {
            busy = false;
            send.setEnabled(true); send.setText("Send");
            if (e != null) { err.setText(msg(e)); return; }
            done = true;
            MailStore store = MailStore.load();
            store.removeDraft(draftId);
            store.save();
            if (owner != null) owner.reload();
            toast(sendAt > 0 ? "Message scheduled" : "Message sent");
            a.onBackPressed();
        });
    }

    private void suggest(LinearLayout box, String typed) {
        box.removeAllViews();
        if (owner == null || typed.length() < 2) return;
        for (final String contact : owner.contacts()) {
            if (!contact.contains(typed) || contact.equals(typed)) continue;
            TextView choice = Ui.chip(c, contact, false);
            choice.setOnClickListener(v -> { to.setText(contact); to.setSelection(contact.length()); sub.requestFocus(); });
            box.addView(choice, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 8));
            if (box.getChildCount() == 4) break;
        }
    }

    private void thread(JSONObject payload) throws org.json.JSONException {
        String messageId = J.s(parent, "message_id");
        String references = (J.s(parent, "references_header") + " " + messageId).trim();
        if (!messageId.isEmpty()) payload.put("inReplyTo", messageId);
        if (!references.isEmpty()) payload.put("references", references);
        String key = J.s(parent, "thread_key");
        if (!key.isEmpty()) payload.put("threadKey", key);
    }

    private void addFile(final android.net.Uri uri, final LinearLayout attached) {
        if (files.size() >= MAX_FILES) { toast("A message can include up to 20 attachments."); return; }
        final long room = MAX_BYTES - fileBytes;
        async(() -> {
            String name = "attachment";
            try (android.database.Cursor cursor = c.getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) name = cursor.getString(0);
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = c.getContentResolver().openInputStream(uri)) {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > room) throw new java.io.IOException("Combined attachments must be 24 MB or smaller.");
                }
            }
            String type = c.getContentResolver().getType(uri);
            return new JSONObject().put("filename", name).put("content_type", type == null ? "application/octet-stream" : type)
                .put("content", android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP))
                .put("content_disposition", "attachment").put("size", out.size());
        }, (file, e) -> {
            if (e != null) { toast(msg(e)); return; }
            final long size = file.optLong("size");
            file.remove("size");
            files.add(file);
            fileBytes += size;
            final TextView chip = Ui.chip(c, J.s(file, "filename") + "  \u00d7", false);
            chip.setContentDescription("Remove " + J.s(file, "filename"));
            chip.setOnClickListener(v -> { files.remove(file); fileBytes -= size; attached.removeView(chip); });
            attached.addView(chip, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 8));
        });
    }

    interface TimeCb { void got(long millis); }

    private void pickTime(final TimeCb cb) {
        final java.util.Calendar when = java.util.Calendar.getInstance();
        android.app.DatePickerDialog date = new android.app.DatePickerDialog(a, (view, year, month, day) ->
            new android.app.TimePickerDialog(a, (clock, hour, minute) -> {
                when.set(year, month, day, hour, minute, 0);
                if (when.getTimeInMillis() <= System.currentTimeMillis()) { toast("Choose a time in the future."); return; }
                cb.got(when.getTimeInMillis());
            }, when.get(java.util.Calendar.HOUR_OF_DAY), when.get(java.util.Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(c)).show(),
            when.get(java.util.Calendar.YEAR), when.get(java.util.Calendar.MONTH), when.get(java.util.Calendar.DAY_OF_MONTH));
        date.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        date.show();
    }

    private void mark(TextView chip, String label, boolean on) {
        chip.setText(label);
        chip.setSelected(on);
        chip.setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
        chip.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
    }

    private static String stamp(long millis) {
        return new SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(new Date(millis));
    }

    static String iso(long millis) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(millis));
    }

    @Override void onDestroy() {
        keepDraft();
        super.onDestroy();
    }

    /** Text is kept when the screen closes unsent. Attachments are not stored in drafts. */
    private void keepDraft() {
        if (done || to == null) return;
        String recipient = to.getText().toString().trim();
        String subject = sub.getText().toString().trim();
        String text = body.getText().toString();
        boolean untouched = recipient.equals(to0) && subject.equals(subj0) && text.equals(body0)
            && cc.getText().toString().trim().equals(cc0) && bcc.getText().toString().trim().equals(bcc0);
        boolean empty = recipient.isEmpty() && subject.isEmpty() && text.trim().isEmpty();
        if (untouched || empty) return;
        MailStore store = MailStore.load();
        try {
            store.saveDraft(new JSONObject().put("id", draftId).put("to", recipient).put("subject", subject).put("body", text).put("html", MailRich.html(body.getText()))
                .put("cc", cc.getText().toString().trim()).put("bcc", bcc.getText().toString().trim()));
        } catch (org.json.JSONException e) {
            return;
        }
        store.save();
        if (owner != null) owner.reload();
    }
}
