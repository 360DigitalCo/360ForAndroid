package com.search360.app;

import android.graphics.Typeface;
import android.text.Editable;
import android.text.Html;
import android.text.Spanned;
import android.text.style.CharacterStyle;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Formatting row for the composer: bold, italic, underline, link and bullets. */
final class MailRich {
    static LinearLayout toolbar(final Screen screen, final EditText body) {
        LinearLayout row = Ui.hbox(screen.c);
        add(screen, row, "B", "Bold", () -> style(screen, body, new StyleSpan(Typeface.BOLD)));
        add(screen, row, "I", "Italic", () -> style(screen, body, new StyleSpan(Typeface.ITALIC)));
        add(screen, row, "U", "Underline", () -> style(screen, body, new UnderlineSpan()));
        add(screen, row, "Link", "Add link", () -> link(screen, body));
        add(screen, row, "List", "Bulleted line", () -> {
            int cursor = Math.max(0, body.getSelectionStart());
            int start = body.getText().toString().lastIndexOf('\n', cursor - 1) + 1;
            body.getText().insert(start, "\u2022 ");
        });
        return row;
    }

    private static void add(Screen screen, LinearLayout row, String label, String description, Runnable action) {
        TextView chip = Ui.chip(screen.c, label, false);
        chip.setContentDescription(description);
        chip.setOnClickListener(v -> action.run());
        row.addView(chip);
    }

    private static void style(Screen screen, EditText body, CharacterStyle span) {
        int start = body.getSelectionStart();
        int end = body.getSelectionEnd();
        if (start < 0 || start == end) {
            screen.toast("Select some text first.");
            return;
        }
        body.getText().setSpan(span, Math.min(start, end), Math.max(start, end), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void link(final Screen screen, final EditText body) {
        final int start = Math.min(body.getSelectionStart(), body.getSelectionEnd());
        final int end = Math.max(body.getSelectionStart(), body.getSelectionEnd());
        if (start < 0 || start == end) {
            screen.toast("Select some text first.");
            return;
        }
        final EditText url = Ui.input(screen.c, "https://");
        new Popup.Builder(screen.a).setTitle("Link address").setView(url)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add", (d, w) -> {
                String value = url.getText().toString().trim();
                if (!value.startsWith("https://") && !value.startsWith("http://") && !value.startsWith("mailto:")) value = "https://" + value;
                body.getText().setSpan(new URLSpan(value), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            })
            .show();
    }

    static String html(Editable text) {
        boolean styled = text.getSpans(0, text.length(), StyleSpan.class).length > 0
            || text.getSpans(0, text.length(), UnderlineSpan.class).length > 0
            || text.getSpans(0, text.length(), URLSpan.class).length > 0;
        if (styled) return Html.toHtml(text, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE);
        return Html.escapeHtml(text).replace("\n", "<br>");
    }
}
