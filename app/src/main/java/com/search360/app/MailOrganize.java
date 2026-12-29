package com.search360.app;

import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Shared parts of the rule and category screens. */
abstract class MailListScreen extends Screen {
    final String address;
    final MailScreen owner;
    LinearLayout list;

    MailListScreen(String address, MailScreen owner) {
        this.address = address;
        this.owner = owner;
    }

    abstract String path();
    abstract String addLabel();
    abstract String emptyText();
    abstract View entry(JSONObject row);
    abstract void edit(JSONObject row);

    @Override View build() {
        LinearLayout page = col();
        TextView add = Ui.button(c, addLabel(), 0);
        add.setOnClickListener(v -> edit(null));
        page.addView(add);
        list = Ui.vbox(c);
        page.addView(list);
        load();
        return scroll(page);
    }

    void load() {
        list.removeAllViews();
        list.addView(Ui.loading(c));
        async(() -> Api.rest("GET", path() + "?select=*&owner_email=eq." + Http.enc(address) + "&order=created_at.asc", null, true), (rows, error) -> {
            list.removeAllViews();
            if (error != null) {
                list.addView(Ui.state(c, "alert", "Couldn't load", msg(error)));
                return;
            }
            if (rows.length() == 0) list.addView(Ui.state(c, "sliders", emptyText(), ""));
            for (int i = 0; i < rows.length(); i++) list.addView(entry(rows.optJSONObject(i)));
        });
    }

    void write(Http.Task<Boolean> task) {
        async(task, (done, error) -> {
            if (error != null) toast(msg(error));
            load();
            owner.organizationChanged();
        });
    }

    EditText field(LinearLayout form, String hint, String value) {
        EditText input = Ui.input(c, hint);
        input.setText(value);
        form.addView(input);
        return input;
    }

    boolean[] toggle(LinearLayout form, String label, boolean initial) {
        final boolean[] state = {initial};
        final android.widget.CheckBox box = new android.widget.CheckBox(c);
        box.setText(label);
        box.setTextColor(Ui.TXT);
        box.setChecked(initial);
        box.setOnCheckedChangeListener((view, checked) -> state[0] = checked);
        form.addView(box);
        return state;
    }

    View card(String title, String detail, final JSONObject row) {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.text(c, title, 15, Ui.TXT, true));
        card.addView(Ui.text(c, detail, 12.5f, Ui.MUT, false));
        card.setClickable(true);
        card.setOnClickListener(v -> edit(row));
        return card;
    }

    void show(String title, LinearLayout form, final JSONObject row, final Runnable save, final Runnable remove) {
        android.widget.ScrollView scroller = new android.widget.ScrollView(c);
        scroller.addView(form);
        if (row != null) {
            TextView delete = Ui.button(c, "Delete", 2);
            form.addView(delete);
            final Popup[] open = new Popup[1];
            delete.setOnClickListener(v -> { open[0].dismiss(); remove.run(); });
            open[0] = new Popup.Builder(a).setTitle(title).setView(scroller)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> save.run())
                .create();
            open[0].show();
            return;
        }
        new Popup.Builder(a).setTitle(title).setView(scroller)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> save.run())
            .show();
    }
}

final class MailRulesScreen extends MailListScreen {
    private static final String[] MOVES = {"none", "archive", "spam", "trash"};

    MailRulesScreen(String address, MailScreen owner) { super(address, owner); }
    @Override String title() { return "Mail rules"; }
    @Override String path() { return "mail_rules"; }
    @Override String addLabel() { return "New rule"; }
    @Override String emptyText() { return "No rules yet"; }

    @Override View entry(JSONObject row) {
        JSONObject conditions = row.optJSONObject("conditions");
        List<String> parts = new ArrayList<>();
        for (String key : new String[]{"from", "to", "subject", "contains"}) {
            String value = J.s(conditions, key);
            if (!value.isEmpty()) parts.add(key + " \"" + value + "\"");
        }
        if (conditions != null && conditions.optBoolean("has_attachment")) parts.add("has attachment");
        String state = row.optBoolean("enabled", true) ? "" : "Paused: ";
        return card(J.s(row, "name"), state + android.text.TextUtils.join(", ", parts), row);
    }

    @Override void edit(final JSONObject row) {
        JSONObject conditions = row == null ? null : row.optJSONObject("conditions");
        JSONObject actions = row == null ? null : row.optJSONObject("actions");
        LinearLayout form = Ui.vbox(c);
        final EditText name = field(form, "Rule name", J.s(row, "name"));
        final EditText from = field(form, "From contains", J.s(conditions, "from"));
        final EditText to = field(form, "To contains", J.s(conditions, "to"));
        final EditText subject = field(form, "Subject contains", J.s(conditions, "subject"));
        final EditText contains = field(form, "Message contains", J.s(conditions, "contains"));
        final boolean[] attachment = toggle(form, "Has an attachment", conditions != null && conditions.optBoolean("has_attachment"));
        final boolean[] read = toggle(form, "Mark read", actions != null && actions.optBoolean("mark_read"));
        final boolean[] star = toggle(form, "Star", actions != null && actions.optBoolean("star"));
        int current = 0;
        for (int i = 1; i < MOVES.length; i++) if (actions != null && actions.optBoolean(MOVES[i])) current = i;
        final int[] move = {current};
        final String[] labels = {"Keep in inbox", "Archive on this device", "Move to Spam on this device", "Move to Trash on this device"};
        final TextView target = Ui.button(c, labels[current], 1);
        target.setOnClickListener(v -> new Popup.Builder(a).setSingleChoiceItems(labels, move[0], (d, which) -> {
            move[0] = which;
            target.setText(labels[which]);
            d.dismiss();
        }).show());
        form.addView(target);
        final boolean[] enabled = toggle(form, "Enabled", row == null || row.optBoolean("enabled", true));

        show(row == null ? "New rule" : "Edit rule", form, row, () -> {
            try {
                JSONObject when = new JSONObject();
                putText(when, "from", from);
                putText(when, "to", to);
                putText(when, "subject", subject);
                putText(when, "contains", contains);
                if (attachment[0]) when.put("has_attachment", true);
                String title = name.getText().toString().trim();
                if (title.isEmpty() || title.length() > 80) { toast("Enter a rule name of 1 to 80 characters."); return; }
                if (when.length() == 0) { toast("Add at least one matching condition."); return; }
                if (!read[0] && !star[0] && move[0] == 0) { toast("Choose at least one action."); return; }
                JSONObject then = new JSONObject().put("mark_read", read[0]).put("star", star[0])
                    .put("archive", move[0] == 1).put("spam", move[0] == 2).put("trash", move[0] == 3);
                final JSONObject body = new JSONObject().put("name", title).put("conditions", when).put("actions", then)
                    .put("enabled", enabled[0]).put("updated_at", ComposeScreen.iso(System.currentTimeMillis()));
                if (row == null) body.put("owner_email", address);
                write(() -> {
                    Api.rest(row == null ? "POST" : "PATCH", row == null ? path() : one(row), body, false);
                    return true;
                });
            } catch (JSONException e) {
                toast("The rule could not be saved.");
            }
        }, () -> write(() -> {
            Api.rest("DELETE", one(row), null, false);
            return true;
        }));
    }

    private String one(JSONObject row) {
        return path() + "?id=eq." + Http.enc(J.s(row, "id")) + "&owner_email=eq." + Http.enc(address);
    }

    private static void putText(JSONObject target, String key, EditText input) throws JSONException {
        String value = input.getText().toString().trim();
        if (!value.isEmpty()) target.put(key, value);
    }
}

final class MailCategoriesScreen extends MailListScreen {
    private static final String[] COLORS = {"#3b82f6", "#22c55e", "#ef4444", "#a855f7", "#14b8a6", "#f97316"};
    private final JSONObject senders;

    MailCategoriesScreen(String address, MailScreen owner, JSONObject senders) {
        super(address, owner);
        this.senders = senders;
    }

    @Override String title() { return "Categories"; }
    @Override String path() { return "mail_categories"; }
    @Override String addLabel() { return "New category"; }
    @Override String emptyText() { return "No categories yet"; }

    private String listed(JSONObject row) {
        JSONArray found = senders.optJSONArray(J.s(row, "id"));
        List<String> values = new ArrayList<>();
        for (int i = 0; found != null && i < found.length(); i++) values.add(found.optString(i));
        return android.text.TextUtils.join("\n", values);
    }

    @Override View entry(JSONObject row) {
        String detail = listed(row).replace("\n", ", ");
        return card(J.s(row, "name"), detail.isEmpty() ? "No senders" : detail, row);
    }

    @Override void edit(final JSONObject row) {
        LinearLayout form = Ui.vbox(c);
        final EditText name = field(form, "Category name", J.s(row, "name"));
        final EditText members = field(form, "Sender addresses, one per line", row == null ? "" : listed(row));
        members.setSingleLine(false);
        members.setMinLines(3);
        members.setGravity(Gravity.TOP);
        members.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        final String[] color = {J.s(row, "color", COLORS[0])};
        final LinearLayout swatches = Ui.hbox(c);
        for (final String value : COLORS) {
            final View swatch = new View(c);
            swatch.setBackground(Ui.shape(android.graphics.Color.parseColor(value), 16, 0));
            swatch.setContentDescription("Color " + value);
            swatch.setAlpha(value.equalsIgnoreCase(color[0]) ? 1f : 0.35f);
            swatch.setOnClickListener(v -> {
                color[0] = value;
                for (int i = 0; i < swatches.getChildCount(); i++) swatches.getChildAt(i).setAlpha(0.35f);
                swatch.setAlpha(1f);
            });
            swatches.addView(swatch, Ui.lp(Ui.dp(32), Ui.dp(32), 0, 0, 10, 10));
        }
        form.addView(swatches);

        show(row == null ? "New category" : "Edit category", form, row, () -> {
            final String title = name.getText().toString().trim();
            if (title.isEmpty()) { toast("Enter a name."); return; }
            final List<String> addresses = new ArrayList<>();
            for (String line : members.getText().toString().split("[\\n,]+")) {
                String value = MailLogic.address(line);
                if (!value.isEmpty()) addresses.add(value);
            }
            write(() -> {
                JSONObject body = new JSONObject().put("name", title).put("color", color[0]);
                String id = J.s(row, "id");
                if (row == null) {
                    id = Api.rest("POST", path(), body.put("owner_email", address), true).getJSONObject(0).getString("id");
                } else {
                    Api.rest("PATCH", path() + "?id=eq." + Http.enc(id), body, false);
                    Api.rest("DELETE", "mail_category_rules?category_id=eq." + Http.enc(id), null, false);
                }
                JSONArray inserts = new JSONArray();
                for (String value : addresses) inserts.put(new JSONObject().put("category_id", id).put("owner_email", address).put("sender_email", value));
                if (inserts.length() > 0) Api.rest("POST", "mail_category_rules", inserts, false);
                return true;
            });
        }, () -> write(() -> {
            Api.rest("DELETE", path() + "?id=eq." + Http.enc(J.s(row, "id")), null, false);
            return true;
        }));
    }
}
