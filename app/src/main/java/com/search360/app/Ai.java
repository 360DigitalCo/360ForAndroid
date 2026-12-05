package com.search360.app;

import android.graphics.Typeface;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.QuoteSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/** Renders Markdown blocks as native views: styled text, copyable code blocks, tables, rules. */
final class MdView {
    static void render(final Screen s, LinearLayout box, String md, int textColor, float sp) { render(s, box, md, textColor, sp, false); }

    /** mc: also apply Minecraft colour codes (&c, section sign) the way the website does in chat. */
    static void render(final Screen s, LinearLayout box, String md, int textColor, float sp, boolean mc) {
        box.removeAllViews();
        List<Markdown.Block> blocks = Markdown.parse(md);
        SpannableStringBuilder cur = null;
        int prev = -1;
        for (Markdown.Block b : blocks) {
            if (b.type == Markdown.CODE || b.type == Markdown.TABLE || b.type == Markdown.HR) {
                if (mc && cur != null) McText.apply(cur);
                flush(s, box, cur, textColor, sp); cur = null; prev = -1;
                if (b.type == Markdown.HR) {
                    View line = new View(s.c); line.setBackgroundColor(Ui.LINE);
                    box.addView(line, Ui.lp(Ui.MATCH, Ui.dp(1), 0, 8, 0, 8));
                } else box.addView(codeBlock(s, b));
                continue;
            }
            if (cur == null) cur = new SpannableStringBuilder();
            else cur.append(prev == b.type && (b.type == Markdown.UL || b.type == Markdown.OL || b.type == Markdown.QUOTE) ? "\n" : "\n\n");
            int start = cur.length();
            if (b.type == Markdown.UL) cur.append("\u2022\u00A0\u00A0");
            else if (b.type == Markdown.OL) cur.append(b.num + ".\u00A0");
            appendRuns(s, cur, b.runs);
            int end = cur.length();
            if (b.type == Markdown.H) {
                float[] size = {1f, 1.38f, 1.24f, 1.13f, 1.06f, 1f, 1f};
                cur.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                cur.setSpan(new RelativeSizeSpan(size[Math.min(6, b.level)]), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (b.type == Markdown.UL || b.type == Markdown.OL) {
                int first = Ui.dp(4 + b.depth * 16), rest = first + Ui.dp(b.type == Markdown.OL ? 20 : 14);
                cur.setSpan(new LeadingMarginSpan.Standard(first, rest), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (b.type == Markdown.QUOTE) {
                cur.setSpan(new QuoteSpan(Ui.ACC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                cur.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            prev = b.type;
        }
        if (mc && cur != null) McText.apply(cur);
                flush(s, box, cur, textColor, sp);
        if (box.getChildCount() == 0) box.addView(Ui.text(s.c, "\u2026", sp, Ui.MUT, false));
    }

    private static void flush(Screen s, LinearLayout box, SpannableStringBuilder sb, int color, float sp) {
        if (sb == null || sb.length() == 0) return;
        TextView t = Ui.text(s.c, "", sp, color, false);
        t.setLineSpacing(0, 1.28f);
        t.setLinkTextColor(Ui.ACC);
        t.setText(sb);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        box.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 2));
    }

    private static void appendRuns(final Screen s, SpannableStringBuilder sb, List<Markdown.Run> runs) {
        for (final Markdown.Run r : runs) {
            int a = sb.length();
            sb.append(r.text);
            int b = sb.length();
            if (b == a) continue;
            if (r.bold) sb.setSpan(new StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (r.italic) sb.setSpan(new StyleSpan(Typeface.ITALIC), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (r.code) {
                sb.setSpan(new TypefaceSpan("monospace"), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new BackgroundColorSpan(Ui.dark ? 0x33FFFFFF : 0x14000000), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.92f), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (r.url != null) {
                sb.setSpan(new ClickableSpan() {
                    @Override public void onClick(View v) { s.a.push(new ReaderScreen(r.url, "")); }
                    @Override public void updateDrawState(TextPaint ds) { ds.setColor(Ui.ACC); ds.setUnderlineText(true); }
                }, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    private static View codeBlock(final Screen s, final Markdown.Block b) {
        LinearLayout wrap = Ui.vbox(s.c);
        wrap.setBackground(Ui.shape(0xFF0F172A, 12, 0));
        wrap.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 6, 0, 8));
        LinearLayout head = Ui.hbox(s.c);
        head.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(8), Ui.dp(2));
        TextView lang = Ui.text(s.c, b.type == Markdown.TABLE ? "table" : (b.lang.isEmpty() ? "code" : b.lang), 11, 0xFF94A3B8, true);
        head.addView(lang, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView copy = Ui.text(s.c, "Copy", 12, 0xFF38BDF8, true);
        copy.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
        copy.setClickable(true);
        copy.setOnClickListener(v -> { TranslatorScreen.copyText(s.c, b.text); s.a.toast("Copied"); });
        head.addView(copy);
        wrap.addView(head);
        HorizontalScrollView hs = new HorizontalScrollView(s.c);
        hs.setHorizontalScrollBarEnabled(false);
        TextView code = Ui.text(s.c, b.text, 12.5f, 0xFFE2E8F0, false);
        code.setTypeface(Typeface.MONOSPACE);
        code.setHorizontallyScrolling(true);
        code.setTextIsSelectable(true);
        code.setPadding(Ui.dp(12), Ui.dp(2), Ui.dp(12), Ui.dp(12));
        hs.addView(code);
        wrap.addView(hs);
        return wrap;
    }
}

/** Streaming chat with the 360 AI edge function, matching the website's protocol. */
final class AiScreen extends Screen {
    private static final List<String[]> HISTORY = new ArrayList<>();   // {role, content}
    private static boolean loaded;
    private static final Pattern PROVIDERS_DOWN = Pattern.compile("(?i)all ai providers (are )?temporarily unavailable");
    private static final int MAX_ATTEMPTS = 10;
    private static final String[] IDEAS = {"Explain how vaccines work in simple terms", "Write a polite email declining a meeting", "Plan a 3-day trip to Tokyo", "Give me a Python function to merge two sorted lists"};

    private FrameLayout holder;
    private LinearLayout msgs;
    private ScrollView sv;
    private EditText input;
    private FrameLayout sendBtn;
    private volatile boolean busy, cancelled;
    private String lastUser;
    private final AtomicReference<String> latest = new AtomicReference<>("");
    private boolean flushQueued;
    private LinearLayout liveBody;
    private TextView liveStatus;
    private LinearLayout liveExtras;                 // reasoning + tool calls under the live answer
    private TextView headModel, usageLine, fileChip;
    private LinearLayout fileRow;
    private static String convId, convTitle;
    private static String pendName, pendMime, pendB64;
    private static String model() { return Store.get("ai_model", "default"); }
    private static boolean web() { return "true".equals(Store.get("ai_web", "false")); }
    private static boolean scholar() { return "true".equals(Store.get("ai_scholar", "false")); }

    @Override View build() {
        if (!loaded) { loaded = true; loadHistory(); }
        LinearLayout root = Ui.vbox(c);
        LinearLayout head = Ui.hbox(c);
        head.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(10), Ui.dp(4));
        head.addView(Ui.text(c, "360 AI", 17, Ui.TXT, true), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        headModel = Ui.text(c, modelLabel(), 12.5f, Ui.ACC, true);
        headModel.setSingleLine(true); headModel.setEllipsize(android.text.TextUtils.TruncateAt.END); headModel.setMaxWidth(Ui.dp(130));
        headModel.setBackground(Ui.ripple(Ui.shape(0x143B82F6, 14, 0)));
        headModel.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
        headModel.setClickable(true);
        headModel.setOnClickListener(v -> pickModel());
        head.addView(headModel, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 4, 0));
        head.addView(Ui.iconButton(c, "sliders", v -> researchSettings()));
        head.addView(Ui.iconButton(c, "clock", v -> showChats()));
        head.addView(Ui.iconButton(c, "plus", v -> newChat()));
        root.addView(head);
        usageLine = Ui.text(c, "", 11.5f, Ui.MUT, false);
        usageLine.setPadding(Ui.dp(16), 0, Ui.dp(16), Ui.dp(2));
        usageLine.setVisibility(View.GONE);
        root.addView(usageLine);
        refreshUsage();

        sv = new ScrollView(c);
        msgs = Ui.vbox(c);
        msgs.setPadding(Ui.dp(14), Ui.dp(6), Ui.dp(14), Ui.dp(8));
        sv.addView(msgs);
        root.addView(sv, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        paintHistory();

        fileRow = Ui.hbox(c);
        fileRow.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(8), Ui.dp(0));
        fileChip = Ui.text(c, "", 12.5f, Ui.TXT, true);
        fileChip.setSingleLine(true); fileChip.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        fileRow.addView(fileChip, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        fileRow.addView(Ui.iconButton(c, "x", v -> { pendName = pendMime = pendB64 = null; updateFileRow(); }));
        root.addView(fileRow);
        updateFileRow();
        LinearLayout bar = Ui.hbox(c);
        bar.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(10));
        bar.addView(Ui.iconButton(c, "paperclip", v -> attach()));
        input = Ui.input(c, "Message 360 AI");
        input.setSingleLine(false); input.setMaxLines(5);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setLayoutParams(Ui.lp(0, Ui.WRAP, 0, 0, 8, 0));
        ((LinearLayout.LayoutParams) input.getLayoutParams()).weight = 1f;
        bar.addView(input);
        sendBtn = new FrameLayout(c);
        sendBtn.setBackground(Ui.ripple(Ui.gradient(23)));
        sendBtn.setClickable(true);
        sendBtn.setContentDescription("Send");
        sendBtn.addView(Ui.icon(c, "send", 20, 0xFFFFFFFF), new FrameLayout.LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.CENTER));
        sendBtn.setOnClickListener(v -> { if (busy) cancelled = true; else send(input.getText().toString().trim()); });
        bar.addView(sendBtn, Ui.lp(Ui.dp(46), Ui.dp(46)));
        root.addView(bar);
        return root;
    }

    /* ── history ─────────────────────────────────────────────── */
    private static void loadHistory() {
        try {
            JSONArray a = new JSONArray(Store.get("ai_hist", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); HISTORY.add(new String[]{o.getString("r"), o.getString("c")}); }
        } catch (Exception ignored) { }
    }
    static void clearHistory() { HISTORY.clear(); Store.remove("ai_hist"); convId = null; convTitle = null; }
    private static void saveHistory() {
        try {
            JSONArray a = new JSONArray();
            for (int i = Math.max(0, HISTORY.size() - 40); i < HISTORY.size(); i++) a.put(new JSONObject().put("r", HISTORY.get(i)[0]).put("c", HISTORY.get(i)[1]));
            Store.put("ai_hist", a.toString());
        } catch (Exception ignored) { }
    }
    private void newChat() {
        if (busy) { cancelled = true; }
        HISTORY.clear(); Store.remove("ai_hist"); convId = null; convTitle = null;
        paintHistory();
    }

    private void paintHistory() {
        msgs.removeAllViews();
        if (HISTORY.isEmpty()) {
            LinearLayout empty = Ui.vbox(c);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.addView(Ui.state(c, "chat", "Ask 360 AI anything", "Answers stream in live and are formatted for reading. Signed-in chats are saved to your account."));
            for (final String idea : IDEAS) {
                TextView t = Ui.text(c, idea, 14, Ui.TXT, false);
                t.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
                t.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
                t.setClickable(true);
                t.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 8));
                t.setOnClickListener(v -> send(idea));
                empty.addView(t);
            }
            msgs.addView(empty);
            return;
        }
        for (String[] h : HISTORY) {
            if (h[0].equals("user")) userBubble(h[1]);
            else { LinearLayout b = assistantBubble(); MdView.render(this, b, h[1], Ui.TXT, 15); attachCopy(b, h[1]); }
        }
        scrollDown();
    }

    /* ── bubbles ─────────────────────────────────────────────── */
    private void userBubble(String text) {
        TextView t = Ui.text(c, text, 15, 0xFFFFFFFF, false);
        t.setLineSpacing(0, 1.2f);
        t.setBackground(Ui.shape(Ui.ACC, 18, 0));
        t.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        LinearLayout.LayoutParams p = Ui.lp(Ui.WRAP, Ui.WRAP, 56, 6, 0, 8);
        p.gravity = Gravity.END;
        msgs.addView(t, p);
    }
    private LinearLayout assistantBubble() {
        LinearLayout card = Ui.vbox(c);
        card.setBackground(Ui.shape(Ui.CARD, 18, Ui.LINE));
        card.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(10));
        card.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 4, 20, 10));
        LinearLayout body = Ui.vbox(c);
        card.addView(body);
        card.setTag(body);
        msgs.addView(card);
        return body;
    }
    private void attachCopy(LinearLayout body, final String text) {
        View card = (View) body.getParent();
        card.setOnLongClickListener(v -> {
            new Popup.Builder(a).setItems(new String[]{"Copy answer", "Share"}, (d, i) -> {
                if (i == 0) { TranslatorScreen.copyText(c, text); toast("Copied"); }
                else { android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_SEND); it.setType("text/plain"); it.putExtra(android.content.Intent.EXTRA_TEXT, text); a.startActivity(android.content.Intent.createChooser(it, "Share answer")); }
            }).show();
            return true;
        });
    }
    private void scrollDown() { sv.post(() -> sv.fullScroll(View.FOCUS_DOWN)); }
    private void setSendIcon(boolean stop) {
        ((ImageView) sendBtn.getChildAt(0)).setImageDrawable(Icons.drawable(c, stop ? "stop" : "send", 0xFFFFFFFF));
        sendBtn.setContentDescription(stop ? "Stop" : "Send");
    }

    /* ── sending / streaming ─────────────────────────────────── */
    private void send(final String text) {
        if ((text.isEmpty() && pendB64 == null) || busy) return;
        if (HISTORY.isEmpty()) msgs.removeAllViews();
        input.setText(""); a.hideKeyboard();
        lastUser = text;
        final String fName = pendName, fMime = pendMime, fB64 = pendB64;
        pendName = pendMime = pendB64 = null; updateFileRow();
        userBubble(fName == null ? text : (text.isEmpty() ? "" : text + "\n") + "\uD83D\uDCCE " + fName);
        liveBody = assistantBubble();
        liveStatus = Ui.text(c, "Thinking\u2026", 13.5f, Ui.MUT, false);
        liveStatus.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
        ((LinearLayout) liveBody.getParent()).addView(liveStatus);
        scrollDown();
        busy = true; cancelled = false; setSendIcon(true);

        final JSONArray memory = new JSONArray();
        try { for (int i = Math.max(0, HISTORY.size() - 20); i < HISTORY.size(); i++) memory.put(new JSONObject().put("role", HISTORY.get(i)[0]).put("content", HISTORY.get(i)[1])); } catch (Exception ignored) { }
        final boolean first = HISTORY.isEmpty();
        final String shown = text.isEmpty() ? "(file attached)" : text;
        HISTORY.add(new String[]{"user", shown});
        saveHistory();
        final LinearLayout body = liveBody;
        final TextView status = liveStatus;
        Http.POOL.execute(() -> runStream(text, memory, body, status, first, fName, fMime, fB64));
    }

    private void status(final TextView st, final String t) { Http.MAIN.post(() -> { if (alive) { st.setText(t); st.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE); } }); }

    private void runStream(String text, JSONArray memory, final LinearLayout body, final TextView st, final boolean first, String fName, String fMime, String fB64) {
        final StringBuilder acc = new StringBuilder();
        final StringBuilder think = new StringBuilder();
        final List<String[]> tools = new ArrayList<>();
        final boolean[] saw = {false};
        String err = null;
        int attempt = 0;
        while (true) {
            attempt++;
            final String[] evErr = {null};
            err = null;
            try {
                Auth.refreshIfNeeded();
                Map<String, String> h = Api.headers(true);
                h.put("Accept", "text/event-stream");
                h.put("Accept-Encoding", "identity");      // gzip would buffer the stream and stall the first tokens
                String msg = text.isEmpty() ? "The user attached a file. Please analyze it." : text;
                if (first) msg += "\n\n(Separately, on a new final line of your reply, output exactly [[TITLE: a concise 3-6 word title for this conversation]] \u2014 this line will be extracted and hidden from the user, so do not reference it in your actual answer.)";
                if (scholar()) msg = "!web " + msg + "\n\nResearch instructions: prioritize trustworthy primary sources, official documentation, peer-reviewed research and respected publications. Cite direct source links, separate evidence from inference, mention uncertainty and limitations, and never invent citations.";
                else if (web()) msg = "!web " + msg;
                JSONObject req = new JSONObject().put("message", msg).put("memory", memory).put("model", model());
                req.put("userId", Auth.userId == null ? JSONObject.NULL : Auth.userId);
                if (fB64 != null) req.put("file", new JSONObject().put("base64", fB64).put("mimeType", fMime).put("fileName", fName));
                Http.stream("POST", Api.SB + "/functions/v1/ai-chatbot", h, req.toString(), line -> {
                    if (cancelled || !alive) return false;
                    if (!line.startsWith("data:")) return true;
                    String p = line.substring(5).trim();
                    if (p.isEmpty() || p.equals("[DONE]")) return true;
                    JSONObject ev;
                    try { ev = new JSONObject(p); } catch (Exception e) { return true; }
                    String type = J.s(ev, "type");
                    if (type.equals("thinking")) { saw[0] = true; status(st, "Thinking\u2026"); think.append(J.s(ev, "delta")); extras(think.toString(), tools); }
                    else if (type.equals("tool")) {
                        saw[0] = true;
                        String tn = J.s(ev, "name", J.s(ev, "tool", "tool"));
                        status(st, toolLabel(tn));
                        String stt = J.s(ev, "status", "running");
                        synchronized (tools) {
                            String[] ent = null;
                            if (!stt.equals("running")) for (int i = tools.size() - 1; i >= 0; i--) if (tools.get(i)[0].equals(tn) && tools.get(i)[3].equals("running")) { ent = tools.get(i); break; }
                            if (ent == null) { ent = new String[]{tn, "", "", "running"}; tools.add(ent); }
                            if (!J.s(ev, "code").isEmpty()) ent[1] = J.s(ev, "code");
                            if (!stt.equals("running")) { ent[2] = J.s(ev, "output"); ent[3] = "done"; }
                        }
                        extras(think.toString(), tools);
                    }
                    else if (type.equals("text")) {
                        saw[0] = true;
                        acc.append(J.s(ev, "delta"));
                        status(st, "");
                        pushText(body, first ? stripTitle(acc.toString(), true) : acc.toString());
                    } else if (type.equals("error")) evErr[0] = J.s(ev, "message", "The AI service had a problem.");
                    return true;
                });
                err = evErr[0];
            } catch (Exception e) { err = Screen.msg(e) + (e instanceof Api.ApiError ? "" : ""); if (e instanceof Api.ApiError) err = e.getMessage(); }

            if (cancelled || !alive) break;
            // Same policy as the website: if every provider is briefly down and nothing arrived, back off and retry.
            if (acc.length() == 0 && !saw[0] && err != null && PROVIDERS_DOWN.matcher(err).find() && attempt < MAX_ATTEMPTS) {
                status(st, "The AI service is busy. Retrying (" + attempt + ")\u2026");
                try { Thread.sleep(400L * attempt); } catch (InterruptedException ie) { break; }
                continue;
            }
            break;
        }
        String finTmp = acc.toString();
        String newTitle = null;
        if (first && !finTmp.isEmpty()) {
            java.util.regex.Matcher tm = java.util.regex.Pattern.compile("(?is)\\n?\\s*\\[\\[TITLE:\\s*(.+?)\\]\\]\\s*").matcher(finTmp);
            if (tm.find()) { newTitle = tm.group(1).trim().replaceAll("[\"'.]+$", ""); finTmp = (finTmp.substring(0, tm.start()) + finTmp.substring(tm.end())).trim(); }
            else finTmp = stripTitle(finTmp, true);
        }
        final String fin = finTmp, ferr = err;
        final String ft = newTitle == null ? (text.isEmpty() ? (fName == null ? "Chat" : fName) : text) : newTitle;
        final boolean wasCancelled = cancelled;
        Http.MAIN.post(() -> {
            busy = false; cancelled = false;
            if (!alive) return;
            setSendIcon(false);
            st.setVisibility(View.GONE);
            if (fin.isEmpty()) {
                body.removeAllViews();
                TextView e = Ui.text(c, wasCancelled ? "Stopped." : friendly(ferr), 14, wasCancelled ? Ui.MUT : Ui.BAD, false);
                body.addView(e);
                if (!wasCancelled) {
                    TextView retry = Ui.button(c, "Try again", 1);
                    retry.setLayoutParams(Ui.lp(Ui.WRAP, Ui.WRAP, 0, 10, 0, 0));
                    retry.setOnClickListener(v -> { if (!HISTORY.isEmpty() && HISTORY.get(HISTORY.size() - 1)[0].equals("user")) HISTORY.remove(HISTORY.size() - 1); saveHistory(); paintHistory(); send(lastUser); });
                    body.addView(retry);
                }
                if (!HISTORY.isEmpty() && HISTORY.get(HISTORY.size() - 1)[0].equals("user")) { HISTORY.remove(HISTORY.size() - 1); saveHistory(); }
            } else {
                MdView.render(AiScreen.this, body, fin, Ui.TXT, 15);
                HISTORY.add(new String[]{"assistant", fin});
                saveHistory();
                attachCopy(body, fin);
                if (first || convTitle == null) convTitle = ft.length() > 50 ? ft.substring(0, 50) : ft;
                saveCloud();
                refreshUsage();
            }
            scrollDown();
        });
    }

    private static String friendly(String e) {
        if (e == null || e.isEmpty()) return "No response. Please try again.";
        if (PROVIDERS_DOWN.matcher(e).find()) return "The AI service is busy right now. Please try again in a moment.";
        return e;
    }
    private static String toolLabel(String n) {
        String s = n.toLowerCase(java.util.Locale.US);
        if (s.contains("search") || s.contains("web")) return "Searching the web\u2026";
        if (s.contains("code") || s.contains("python")) return "Running code\u2026";
        return "Using " + n + "\u2026";
    }

    /** Coalesce rapid token updates so rendering stays smooth. */
    private void pushText(final LinearLayout body, String full) {
        latest.set(full);
        Http.MAIN.post(() -> {
            if (flushQueued || !alive) return;
            flushQueued = true;
            Http.MAIN.postDelayed(() -> {
                flushQueued = false;
                if (!alive) return;
                MdView.render(AiScreen.this, body, latest.get(), Ui.TXT, 15);
                scrollDown();
            }, 80);
        });
    }
    /* ── website parity: models, research modes, reasoning, saved chats, attachments ── */
    private static String modelLabel() {
        String m = model();
        if (m.equals("default")) return "Auto";
        int i = m.indexOf('/');
        return i >= 0 ? m.substring(i + 1) : m;
    }

    private static String stripTitle(String s, boolean partial) {
        s = s.replaceAll("(?is)\\n?\\s*\\[\\[TITLE:\\s*(.+?)\\]\\]\\s*", "");
        if (partial) s = s.replaceAll("(?is)\\n?\\s*\\[\\[TITLE?:?\\s*[^\\]]*$", "");
        return s;
    }

    private void refreshUsage() {
        if (!Auth.signedIn() || usageLine == null) return;
        Http.POOL.execute(() -> {
            final String u = AiCloud.usage();
            Http.MAIN.post(() -> { if (alive && usageLine != null && u != null) { usageLine.setText(u); usageLine.setVisibility(View.VISIBLE); } });
        });
    }

    private void updateFileRow() {
        if (fileRow == null) return;
        fileRow.setVisibility(pendB64 == null ? View.GONE : View.VISIBLE);
        if (pendName != null) fileChip.setText("\uD83D\uDCCE " + pendName);
    }

    private void attach() {
        a.pickFile("*/*", uri -> async(() -> {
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
                while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); if (bo.size() > 8 * 1024 * 1024) throw new Exception("Max file size is 8 MB."); }
            }
            return new String[]{name, mime, android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)};
        }, (r, e) -> {
            if (e != null) { toast(msg(e)); return; }
            pendName = r[0]; pendMime = r[1]; pendB64 = r[2]; updateFileRow();
        }));
    }

    private void researchSettings() {
        LinearLayout w = Ui.vbox(c);
        w.addView(toggleRow("Web research", "Lets 360 AI search the web for current information.", web(), v -> Store.put("ai_web", v ? "true" : "false")));
        w.addView(toggleRow("Scholar mode", "Web research that favours primary sources and cites them.", scholar(), v -> Store.put("ai_scholar", v ? "true" : "false")));
        new Popup.Builder(a).setTitle("360 AI settings").setView(w).setPositiveButton("Done", null).show();
    }
    private interface BoolCb { void on(boolean v); }
    private View toggleRow(String title, String sub, boolean on, final BoolCb cb) {
        LinearLayout row = Ui.hbox(c);
        row.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
        LinearLayout t = Ui.vbox(c);
        t.addView(Ui.text(c, title, 15, Ui.TXT, true));
        t.addView(Ui.text(c, sub, 12, Ui.MUT, false));
        row.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        android.widget.Switch sw = new android.widget.Switch(c);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, v) -> cb.on(v));
        row.addView(sw);
        return row;
    }

    /** Reasoning + tool calls under the live answer; tap a block to expand. */
    private String lastThink = "";
    private List<String[]> lastTools = new ArrayList<>();
    private void extras(final String think, final List<String[]> tools) {
        lastThink = think; lastTools = tools;
        final List<String[]> snap;
        synchronized (tools) { snap = new ArrayList<>(); for (String[] t : tools) snap.add(t.clone()); }
        Http.MAIN.post(() -> {
            if (!alive || liveBody == null) return;
            LinearLayout card = (LinearLayout) liveBody.getParent();
            if (liveExtras == null || liveExtras.getParent() != card) {
                liveExtras = Ui.vbox(c);
                card.addView(liveExtras, 0);
            }
            final boolean[] open = liveExtras.getTag() instanceof boolean[] ? (boolean[]) liveExtras.getTag() : new boolean[snap.size() + 1];
            liveExtras.setTag(open.length >= snap.size() + 1 ? open : java.util.Arrays.copyOf(open, snap.size() + 1));
            final boolean[] st = (boolean[]) liveExtras.getTag();
            liveExtras.removeAllViews();
            if (!think.isEmpty()) liveExtras.addView(block("Reasoning", think, false, st, 0));
            for (int i = 0; i < snap.size(); i++) {
                String[] t = snap.get(i);
                String detail = (t[1].isEmpty() ? "" : t[1]) + (t[2].isEmpty() ? "" : "\n\n\u2192 " + t[2]);
                liveExtras.addView(block(toolLabel(t[0]).replace("\u2026", "") + (t[3].equals("running") ? "\u2026" : ""), detail, true, st, i + 1));
            }
        });
    }
    private View block(String title, final String text, final boolean mono, final boolean[] st, final int idx) {
        LinearLayout b = Ui.vbox(c);
        b.setBackground(Ui.shape(Ui.LINE, 10, 0));
        b.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
        final TextView h = Ui.text(c, (st[idx] ? "\u25BE " : "\u25B8 ") + title, 12.5f, Ui.MUT, true);
        b.addView(h);
        if (st[idx] && !text.isEmpty()) {
            TextView t = Ui.text(c, text.length() > 4000 ? text.substring(text.length() - 4000) : text, 12, Ui.MUT, false);
            if (mono) t.setTypeface(Typeface.MONOSPACE);
            b.addView(t);
        }
        b.setOnClickListener(v -> { st[idx] = !st[idx]; extras(lastThink, lastTools); });
        b.setClickable(true);
        b.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 6));
        return b;
    }

    private void pickModel() {
        final LinearLayout w = Ui.vbox(c);
        final EditText q = Ui.input(c, "Search models");
        w.addView(q);
        final LinearLayout list = Ui.vbox(c);
        final ScrollView sc = new ScrollView(c);
        sc.addView(list);
        w.addView(sc, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(340)));
        final Popup[] dlg = new Popup[1];
        final List<AiCloud.Model>[] all = new List[]{null};
        final String[] cat = {"All"};
        final Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            list.removeAllViews();
            String qs = q.getText().toString().trim().toLowerCase(java.util.Locale.US);
            if (qs.isEmpty() && cat[0].equals("All")) list.addView(modelRow("Auto \u2013 picks the best model for your prompt", "default", model().equals("default"), dlg));
            if (all[0] == null) { list.addView(Ui.loading(c)); return; }
            int n = 0;
            for (AiCloud.Model m : all[0]) {
                if (!cat[0].equals("All") && !AiCloud.category(m.id).equals(cat[0])) continue;
                if (!qs.isEmpty() && !m.name.toLowerCase(java.util.Locale.US).contains(qs) && !m.id.toLowerCase(java.util.Locale.US).contains(qs)) continue;
                String meta = (m.ctx > 0 ? String.format(java.util.Locale.US, "%,d ctx", m.ctx) : "") + (m.promptPrice > 0 ? " \u00B7 $" + String.format(java.util.Locale.US, "%.2f", m.promptPrice * 1e6) + "/1M" : " \u00B7 Free");
                list.addView(modelRow(m.name + "\n" + m.id + "\n" + meta, m.id, m.id.equals(model()), dlg));
                if (++n >= 300) break;
            }
            if (n == 0 && all[0].isEmpty()) list.addView(Ui.text(c, "Couldn't load the model list. Auto still works.", 13, Ui.MUT, false));
        };
        HorizontalScrollView cs = new HorizontalScrollView(c);
        cs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.hbox(c);
        for (final String cn : AiCloud.CATEGORIES) {
            final TextView ch = Ui.chip(c, cn, cn.equals("All"));
            ch.setOnClickListener(v -> {
                cat[0] = cn;
                for (int k = 0; k < chips.getChildCount(); k++) {
                    TextView t = (TextView) chips.getChildAt(k);
                    boolean on = t == ch;
                    t.setTextColor(on ? 0xFFFFFFFF : Ui.TXT);
                    t.setBackground(Ui.ripple(on ? Ui.shape(Ui.ACC, 20, 0) : Ui.shape(Ui.CARD, 20, Ui.LINE)));
                }
                draw[0].run();
            });
            chips.addView(ch, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 8, 6, 8));
        }
        cs.addView(chips);
        w.addView(cs, 1);
        q.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a1, int b, int c1) { }
            public void onTextChanged(CharSequence s, int a1, int b, int c1) { }
            public void afterTextChanged(android.text.Editable e) { draw[0].run(); }
        });
        dlg[0] = new Popup.Builder(a).setTitle("Choose a model").setView(w).setNegativeButton("Close", null).show();
        draw[0].run();
        async(() -> AiCloud.models(), (r, e) -> { all[0] = e != null ? new ArrayList<>() : r; if (dlg[0].isShowing()) draw[0].run(); });
    }
    private View modelRow(String label, final String id, boolean on, final Popup[] dlg) {
        String[] parts = label.split("\n");
        LinearLayout row = Ui.vbox(c);
        row.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        row.setBackground(Ui.ripple(on ? Ui.shape(0x1A3B82F6, 12, Ui.ACC) : Ui.shape(0, 12, 0)));
        row.addView(Ui.text(c, parts[0], 14.5f, on ? Ui.ACC : Ui.TXT, true));
        for (int i = 1; i < parts.length; i++) row.addView(Ui.text(c, parts[i], 11.5f, Ui.MUT, false));
        row.setClickable(true);
        row.setOnClickListener(v -> { Store.put("ai_model", id); if (headModel != null) headModel.setText(modelLabel()); if (dlg[0] != null) dlg[0].dismiss(); });
        row.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 4));
        return row;
    }

    /** Persist this chat to the account (signed in only), like the website's autosave. */
    private void saveCloud() {
        if (!Auth.signedIn() || HISTORY.isEmpty()) return;
        final List<String[]> snap = new ArrayList<>(HISTORY);
        final String title = convTitle == null ? "Chat" : convTitle, id = convId;
        Http.POOL.execute(() -> {
            try { String nid = AiCloud.save(id, title, snap); if (id == null && nid != null && convId == null) convId = nid; }
            catch (Exception ignored) { }
        });
    }

    private void showChats() {
        if (!Auth.signedIn()) { toast("Sign in to save and reopen chats."); return; }
        final LinearLayout list = Ui.vbox(c);
        list.addView(Ui.loading(c));
        ScrollView sc = new ScrollView(c);
        sc.addView(list);
        final LinearLayout w = Ui.vbox(c);
        w.addView(sc, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(380)));
        final Popup dlg = new Popup.Builder(a).setTitle("Saved chats").setView(w).setNegativeButton("Close", null).show();
        loadChats(list, dlg);
    }
    private void loadChats(final LinearLayout list, final Popup dlg) {
        async(() -> AiCloud.list(), (r, e) -> {
            list.removeAllViews();
            if (e != null) { list.addView(Ui.text(c, "Couldn't load chats: " + msg(e), 13, Ui.BAD, false)); return; }
            if (r.isEmpty()) { list.addView(Ui.text(c, "No saved chats yet.", 14, Ui.MUT, false)); return; }
            for (final AiCloud.Conv cv : r) {
                TextView t = Ui.text(c, cv.title, 15, cv.id.equals(convId) ? Ui.ACC : Ui.TXT, cv.id.equals(convId));
                t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setPadding(Ui.dp(10), Ui.dp(12), Ui.dp(10), Ui.dp(12));
                t.setBackground(Ui.ripple(Ui.shape(0, 10, 0)));
                t.setClickable(true);
                t.setOnClickListener(v -> { dlg.dismiss(); openChat(cv); });
                t.setOnLongClickListener(v -> { chatMenu(cv, list, dlg); return true; });
                list.addView(t);
            }
            TextView hint = Ui.text(c, "Press and hold a chat to rename, duplicate or delete it.", 11.5f, Ui.MUT, false);
            hint.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), 0);
            list.addView(hint);
        });
    }
    private void chatMenu(final AiCloud.Conv cv, final LinearLayout list, final Popup dlg) {
        new Popup.Builder(a).setTitle(cv.title).setItems(new String[]{"Rename", "Duplicate", "Delete"}, (d, i) -> {
            if (i == 0) {
                final EditText n = Ui.input(c, "Chat name");
                n.setText(cv.title);
                new Popup.Builder(a).setTitle("Rename chat").setView(n).setNegativeButton("Cancel", null).setPositiveButton("Save", (d2, w2) -> {
                    final String nt = n.getText().toString().trim().isEmpty() ? "Untitled chat" : n.getText().toString().trim();
                    async(() -> { AiCloud.rename(cv.id, nt.length() > 80 ? nt.substring(0, 80) : nt); return true; }, (r, e) -> { if (e != null) toast(msg(e)); else { if (cv.id.equals(convId)) convTitle = nt; loadChats(list, dlg); } });
                }).show();
            } else if (i == 1) {
                async(() -> { AiCloud.duplicate(cv.id); return true; }, (r, e) -> { if (e != null) toast(msg(e)); else { toast("Duplicated"); loadChats(list, dlg); } });
            } else {
                new Popup.Builder(a).setTitle("Delete this chat?").setMessage("This can't be undone.").setNegativeButton("Cancel", null).setPositiveButton("Delete", (d2, w2) ->
                    async(() -> { AiCloud.delete(cv.id); return true; }, (r, e) -> { if (e != null) toast(msg(e)); else { if (cv.id.equals(convId)) newChat(); loadChats(list, dlg); } })).show();
            }
        }).show();
    }
    private void openChat(final AiCloud.Conv cv) {
        if (busy) cancelled = true;
        toast("Opening\u2026");
        async(() -> { String[] t = {""}; List<String[]> m = AiCloud.load(cv.id, t); m.add(0, new String[]{"title", t[0]}); return m; }, (r, e) -> {
            if (e != null) { toast(msg(e)); return; }
            convId = cv.id; convTitle = r.remove(0)[1];
            HISTORY.clear(); HISTORY.addAll(r); saveHistory();
            paintHistory();
        });
    }

}
