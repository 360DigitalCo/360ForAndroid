package com.search360.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Threading, search and rule matching, kept in step with the website so both show the same mailbox. */
final class MailLogic {
    private static final Pattern TOKEN = Pattern.compile("(?:[a-zA-Z]+:)?\"[^\"]+\"|\\S+");
    private static final Pattern FIELD = Pattern.compile("^([a-zA-Z]+):(?:\"([^\"]+)\"|(.*))$");
    private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    static String address(String header) {
        Matcher found = ADDRESS.matcher(header == null ? "" : header);
        String last = "";
        while (found.find()) {
            last = found.group();
        }
        return last.toLowerCase(Locale.US);
    }

    static boolean is360(String address) {
        String value = address.toLowerCase(Locale.US);
        return value.endsWith("@360-search.com") || value.endsWith("@mail.360-search.com");
    }

    private static String messageId(String value) {
        return value.trim().replaceAll("^<|>$", "").toLowerCase(Locale.US);
    }

    static String threadKey(JSONObject message) {
        String explicit = messageId(J.s(message, "thread_key"));
        if (!explicit.isEmpty()) return explicit;
        String references = J.s(message, "references_header").trim();
        if (!references.isEmpty()) return messageId(references.split("[\\s,]+")[0]);
        String parent = messageId(J.s(message, "in_reply_to"));
        if (!parent.isEmpty()) return parent;
        String own = messageId(J.s(message, "message_id"));
        return own.isEmpty() ? "message:" + J.s(message, "id") : own;
    }

    /** Input is newest first, and so is the result, including the messages inside each thread. */
    static Map<String, List<JSONObject>> threads(List<JSONObject> messages) {
        Map<String, List<JSONObject>> grouped = new LinkedHashMap<>();
        for (JSONObject message : messages) {
            String key = threadKey(message);
            List<JSONObject> thread = grouped.get(key);
            if (thread == null) {
                thread = new ArrayList<>();
                grouped.put(key, thread);
            }
            thread.add(message);
        }
        return grouped;
    }

    static JSONArray addresses(String list) {
        JSONArray found = new JSONArray();
        for (String entry : list.split("[,;\\s]+")) {
            if (!entry.isEmpty()) found.put(entry);
        }
        return found;
    }

    /** Understands from: to: subject: filename: has:attachment is:... after: before: and quoted phrases. */
    static boolean matches(JSONObject mail, String query, boolean encrypted) {
        String from = J.s(mail, "from_addr").toLowerCase(Locale.US);
        String to = J.s(mail, "to_addr").toLowerCase(Locale.US);
        String subject = encrypted ? "" : J.s(mail, "subject").toLowerCase(Locale.US);
        String body = encrypted ? "" : J.s(mail, "body_text").toLowerCase(Locale.US);
        JSONArray attachments = mail.optJSONArray("attachments");
        StringBuilder names = new StringBuilder();
        for (int i = 0; attachments != null && i < attachments.length(); i++) {
            names.append(J.s(attachments.optJSONObject(i), "filename").toLowerCase(Locale.US)).append(' ');
        }
        String everything = subject + " " + from + " " + to + " " + body + " " + names;
        long received = time(J.s(mail, "received_at"));

        Matcher tokens = TOKEN.matcher(query == null ? "" : query.trim());
        while (tokens.find()) {
            String token = tokens.group();
            Matcher field = FIELD.matcher(token);
            if (field.matches()) {
                String name = field.group(1).toLowerCase(Locale.US);
                String value = (field.group(2) != null ? field.group(2) : field.group(3)).trim().toLowerCase(Locale.US);
                if (name.equals("from") || name.equals("to") || name.equals("subject") || name.equals("filename")) {
                    String source = name.equals("from") ? from : name.equals("to") ? to : name.equals("subject") ? subject : names.toString();
                    if (!source.contains(value)) return false;
                    continue;
                }
                if (name.equals("has") && value.equals("attachment")) {
                    if (attachments == null || attachments.length() == 0) return false;
                    continue;
                }
                if (name.equals("is")) {
                    if (value.equals("unread") && mail.optBoolean("read")) return false;
                    if (value.equals("read") && !mail.optBoolean("read")) return false;
                    if ((value.equals("starred") || value.equals("flagged")) && !mail.optBoolean("starred")) return false;
                    if (value.equals("scheduled") && !"scheduled".equals(J.s(mail, "status"))) return false;
                    if (value.equals("encrypted") && !encrypted) return false;
                    continue;
                }
                if (name.equals("after") || name.equals("before")) {
                    long day = time(value.replace('/', '-') + "T00:00:00");
                    if (day > 0) {
                        if (name.equals("after") ? received < day : received >= day) return false;
                        continue;
                    }
                }
            }
            if (!everything.contains(token.replace("\"", "").toLowerCase(Locale.US))) return false;
        }
        return true;
    }

    static long time(String iso) {
        if (iso == null || iso.length() < 19) return 0;
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return format.parse(iso.substring(0, 19)).getTime();
        } catch (java.text.ParseException e) {
            return 0;
        }
    }

    private static boolean contains(String source, String needle) {
        return needle.isEmpty() || source.toLowerCase(Locale.US).contains(needle.trim().toLowerCase(Locale.US));
    }

    static boolean ruleMatches(JSONObject mail, JSONObject rule) {
        if (!"in".equals(J.s(mail, "direction"))) return false;
        JSONObject conditions = rule.optJSONObject("conditions");
        if (conditions == null || conditions.length() == 0) return false;
        if (!contains(J.s(mail, "from_addr"), J.s(conditions, "from"))) return false;
        if (!contains(J.s(mail, "to_addr"), J.s(conditions, "to"))) return false;
        if (!contains(J.s(mail, "subject"), J.s(conditions, "subject"))) return false;
        if (!contains(J.s(mail, "subject") + " " + J.s(mail, "body_text"), J.s(conditions, "contains"))) return false;
        JSONArray attachments = mail.optJSONArray("attachments");
        if (conditions.optBoolean("has_attachment") && (attachments == null || attachments.length() == 0)) return false;
        long since = time(Auth.firstNonEmpty(J.s(rule, "updated_at"), J.s(rule, "created_at")));
        long received = time(J.s(mail, "received_at"));
        return since == 0 || received == 0 || received >= since;
    }
}
