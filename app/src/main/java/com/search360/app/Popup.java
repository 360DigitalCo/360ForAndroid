package com.search360.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 360's own popup: same builder calls as the OS AlertDialog (title, message, view, items, buttons) but drawn with the
 * app's theme (rounded card, accent buttons, Minecraft colour codes in the text). Also hosts the in-app toast.
 */
final class Popup extends Dialog {
    private Popup(Context c) { super(c); }

    static final class Builder {
        private final Context c;
        private CharSequence title, message;
        private View view;
        private String[] items;
        private int checked = -1;
        private boolean single;
        private DialogInterface.OnClickListener itemCb, posCb, negCb;
        private CharSequence pos, neg;
        private DialogInterface.OnCancelListener cancelCb;

        Builder(Context c) { this.c = c; }
        Builder setTitle(CharSequence t) { title = t; return this; }
        Builder setMessage(CharSequence m) { message = m; return this; }
        Builder setView(View v) { view = v; return this; }
        Builder setItems(String[] it, DialogInterface.OnClickListener cb) { items = it; itemCb = cb; single = false; return this; }
        Builder setSingleChoiceItems(String[] it, int cur, DialogInterface.OnClickListener cb) { items = it; checked = cur; itemCb = cb; single = true; return this; }
        Builder setPositiveButton(CharSequence t, DialogInterface.OnClickListener cb) { pos = t; posCb = cb; return this; }
        Builder setNegativeButton(CharSequence t, DialogInterface.OnClickListener cb) { neg = t; negCb = cb; return this; }
        Builder setOnCancelListener(DialogInterface.OnCancelListener cb) { cancelCb = cb; return this; }

        Popup create() {
            final Popup d = new Popup(c);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout card = Ui.vbox(c);
            card.setBackground(Ui.shape(Ui.CARD, 20, Ui.LINE));
            card.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(12));
            if (title != null && title.length() > 0) {
                TextView t = Ui.text(c, title, 18, Ui.TXT, true);
                card.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 10));
            }
            if (message != null && message.length() > 0) {
                TextView m = Ui.text(c, McText.format(message.toString(), Ui.MUT), 14.5f, Ui.MUT, false);
                m.setLineSpacing(0, 1.15f);
                ScrollView ms = new ScrollView(c);
                ms.addView(m);
                card.addView(ms, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            }
            if (view != null) {
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                card.addView(view, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            }
            if (items != null) {
                final LinearLayout list = Ui.vbox(c);
                final int[] cur = {checked};
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    LinearLayout row = Ui.hbox(c);
                    row.setMinimumHeight(Ui.dp(50));
                    row.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(8));
                    row.setBackground(Ui.ripple(new ColorDrawable(Color.TRANSPARENT)));
                    row.setClickable(true);
                    final View dot = new View(c);
                    if (single) {
                        row.addView(dot, Ui.lp(Ui.dp(18), Ui.dp(18), 0, 0, 12, 0));
                        dot.setBackground(Ui.shape(idx == cur[0] ? Ui.ACC : 0, 9, idx == cur[0] ? Ui.ACC : Ui.MUT));
                    }
                    TextView t = Ui.text(c, items[i], 15.5f, idx == cur[0] ? Ui.ACC : Ui.TXT, idx == cur[0]);
                    row.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
                    row.setOnClickListener(v -> {
                        if (single) {
                            cur[0] = idx;
                            for (int k = 0; k < list.getChildCount(); k++) {
                                LinearLayout r = (LinearLayout) list.getChildAt(k);
                                View dd = r.getChildAt(0); TextView tt = (TextView) r.getChildAt(1);
                                boolean on = k == idx;
                                dd.setBackground(Ui.shape(on ? Ui.ACC : 0, 9, on ? Ui.ACC : Ui.MUT));
                                tt.setTextColor(on ? Ui.ACC : Ui.TXT);
                                tt.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
                            }
                        } else d.dismiss();
                        if (itemCb != null) itemCb.onClick(d, idx);
                    });
                    list.addView(row);
                }
                ScrollView is = new ScrollView(c);
                is.addView(list);
                card.addView(is, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            }
            if (pos != null || neg != null) {
                LinearLayout bar = Ui.hbox(c);
                bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                if (neg != null) bar.addView(btn(c, d, neg, false, negCb));
                if (pos != null) bar.addView(btn(c, d, pos, true, posCb));
                card.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 8, 0, 0));
            } else card.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(14));
            d.setContentView(card);
            final View cardRef = card;
            d.setOnShowListener(x -> { cardRef.setAlpha(0f); cardRef.setScaleX(.92f); cardRef.setScaleY(.92f); cardRef.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190).setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start(); });
            if (cancelCb != null) d.setOnCancelListener(cancelCb);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setDimAmount(0.55f);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                int sw = c.getResources().getDisplayMetrics().widthPixels;
                w.setLayout(Math.min((int) (sw * 0.9f), Ui.dp(440)), WindowManager.LayoutParams.WRAP_CONTENT);
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            return d;
        }

        Popup show() { Popup d = create(); d.show(); return d; }

        private static View btn(Context c, final Popup d, CharSequence label, boolean primary, final DialogInterface.OnClickListener cb) {
            TextView t = Ui.text(c, label, 14.5f, primary ? 0xFFFFFFFF : Ui.ACC, true);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(Ui.dp(42));
            t.setPadding(Ui.dp(18), Ui.dp(8), Ui.dp(18), Ui.dp(8));
            t.setBackground(Ui.ripple(primary ? Ui.gradient(12) : new ColorDrawable(Color.TRANSPARENT)));
            t.setClickable(true);
            t.setOnClickListener(v -> { d.dismiss(); if (cb != null) cb.onClick(d, primary ? DialogInterface.BUTTON_POSITIVE : DialogInterface.BUTTON_NEGATIVE); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
            lp.leftMargin = Ui.dp(6);
            t.setLayoutParams(lp);
            return t;
        }
    }

    // ---- in-app toast (replaces android.widget.Toast) ----
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static View current;
    static void toast(Activity a, String msg) {
        final ViewGroup root = a.findViewById(android.R.id.content);
        if (root == null) return;
        if (current != null && current.getParent() instanceof ViewGroup) ((ViewGroup) current.getParent()).removeView(current);
        TextView t = Ui.text(a, McText.format(msg, 0xFFFFFFFF), 14, 0xFFFFFFFF, true);
        t.setBackground(Ui.shape(0xF21C2233, 22, 0x33FFFFFF));
        t.setPadding(Ui.dp(18), Ui.dp(11), Ui.dp(18), Ui.dp(11));
        t.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.dp(88); lp.leftMargin = lp.rightMargin = Ui.dp(24);
        t.setAlpha(0f); t.setTranslationY(Ui.dp(14));
        root.addView(t, lp);
        t.animate().alpha(1f).translationY(0).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        current = t;
        final View me = t;
        H.postDelayed(() -> me.animate().alpha(0f).setDuration(220).withEndAction(() -> {
            if (me.getParent() instanceof ViewGroup) ((ViewGroup) me.getParent()).removeView(me);
            if (current == me) current = null;
        }).start(), 2400);
    }
}
