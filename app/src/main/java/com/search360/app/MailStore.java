package com.search360.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Mailbox state that the website also keeps on the device only: folders, snooze, drafts, signature. */
final class MailStore {
    static final int DRAFT_LIMIT = 30;
    private final JSONObject data;

    MailStore(String json) {
        JSONObject parsed;
        try {
            parsed = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
        } catch (Exception e) {
            parsed = new JSONObject();
        }
        data = parsed;
    }

    static MailStore load() {
        return new MailStore(Store.get(key(), "{}"));
    }

    void save() {
        Store.put(key(), data.toString());
    }

    private static String key() {
        return "mailLocal:" + Auth.userId;
    }

    String json() {
        return data.toString();
    }

    private JSONObject group(String name) {
        JSONObject found = data.optJSONObject(name);
        if (found == null) {
            found = new JSONObject();
            put(data, name, found);
        }
        return found;
    }

    private static void put(JSONObject target, String name, Object value) {
        try {
            target.put(name, value);
        } catch (Exception ignored) {
        }
    }

    boolean in(String status, String id) {
        return group(status).has(id);
    }

    void mark(String group, String id) {
        put(group(group), id, true);
    }

    /** A message sits in one of archive, spam, trash or snoozed at a time. */
    void move(String status, String id, long until) {
        restore(id);
        put(group(status), id, until);
    }

    void restore(String id) {
        group("archived").remove(id);
        group("spam").remove(id);
        group("trash").remove(id);
        group("snoozed").remove(id);
    }

    /** Where a message currently sits, as a pair accepted by {@link #move}. Null for the inbox. */
    Object[] placement(String id) {
        for (String status : new String[]{"archived", "spam", "trash", "snoozed"}) {
            if (in(status, id)) {
                return new Object[]{status, group(status).optLong(id, 0)};
            }
        }
        return null;
    }

    boolean snoozed(String id, long now) {
        return group("snoozed").optLong(id, 0) > now;
    }

    static String sender(String from) {
        String value = from == null ? "" : from.trim().toLowerCase(Locale.US);
        int open = value.lastIndexOf('<');
        int close = value.lastIndexOf('>');
        return open >= 0 && close > open ? value.substring(open + 1, close) : value;
    }

    void block(String from) {
        put(group("blocked"), sender(from), true);
    }

    boolean blocked(String from) {
        return group("blocked").has(sender(from));
    }

    boolean shows(String folder, JSONObject mail, long now) {
        String id = J.s(mail, "id");
        boolean incoming = "in".equals(J.s(mail, "direction"));
        boolean scheduled = "scheduled".equals(J.s(mail, "status"));
        if (in("trash", id)) {
            return folder.equals("trash");
        }
        boolean spam = in("spam", id) || (incoming && blocked(J.s(mail, "from_addr")));
        if (spam) {
            return folder.equals("spam");
        }
        switch (folder) {
            case "inbox":
                return incoming && !in("archived", id) && !snoozed(id, now);
            case "sent":
                return !incoming && !scheduled;
            case "scheduled":
                return !incoming && scheduled;
            case "starred":
                return mail.optBoolean("starred");
            case "archive":
                return in("archived", id);
            case "snoozed":
                return snoozed(id, now);
            default:
                return false;
        }
    }

    JSONArray drafts() {
        JSONArray found = data.optJSONArray("drafts");
        return found == null ? new JSONArray() : found;
    }

    void saveDraft(JSONObject draft) {
        JSONArray next = new JSONArray();
        next.put(draft);
        JSONArray current = drafts();
        for (int i = 0; i < current.length() && next.length() < DRAFT_LIMIT; i++) {
            JSONObject other = current.optJSONObject(i);
            if (other != null && !J.s(other, "id").equals(J.s(draft, "id"))) {
                next.put(other);
            }
        }
        put(data, "drafts", next);
    }

    void removeDraft(String id) {
        JSONArray next = new JSONArray();
        JSONArray current = drafts();
        for (int i = 0; i < current.length(); i++) {
            JSONObject other = current.optJSONObject(i);
            if (other != null && !J.s(other, "id").equals(id)) {
                next.put(other);
            }
        }
        put(data, "drafts", next);
    }

    String signature() {
        return data.optString("signature", "");
    }

    boolean signatureOn() {
        return data.optBoolean("signatureOn");
    }

    int undoSeconds() {
        return data.optInt("undoSeconds", 0);
    }

    void preferences(String signature, boolean on, int undoSeconds) {
        put(data, "signature", signature);
        put(data, "signatureOn", on);
        put(data, "undoSeconds", undoSeconds);
    }

    String signed(String body) {
        String text = signature().trim();
        if (!signatureOn() || text.isEmpty()) {
            return body;
        }
        return body + "\n\n" + text;
    }
}
