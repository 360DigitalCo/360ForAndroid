package com.search360.app;

import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Lists the bundled games (assets/games/index.json, built by tools/make_games.py) and launches them. */
final class GamesScreen extends Screen {
    @Override String title() { return "Games"; }

    @Override View build() {
        LinearLayout l = col();
        l.addView(Ui.text(c, "Space Glider, with touch controls. Plays offline; the leaderboards need a connection.", 13, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 12));
        try {
            JSONArray games = new JSONArray(GameActivity.readAsset(c, "games/index.json"));
            for (int i = 0; i < games.length(); i++) {
                final JSONObject g = games.getJSONObject(i);
                LinearLayout r = Ui.hbox(c);
                r.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 14, Ui.LINE)));
                r.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
                r.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, 9));
                r.setClickable(true);
                r.addView(Ui.icon(c, "gamepad", 26, Ui.ACC), Ui.lp(Ui.dp(26), Ui.dp(26), 0, 0, 14, 0));
                LinearLayout t = Ui.vbox(c);
                t.addView(Ui.text(c, J.s(g, "title"), 15.5f, Ui.TXT, true));
                t.addView(Ui.text(c, J.s(g, "blurb"), 12.5f, Ui.MUT, false));
                r.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
                r.addView(Ui.icon(c, "play", 18, Ui.MUT));
                final String slug = J.s(g, "slug");
                r.setOnClickListener(v -> {
                    Intent it = new Intent(a, GameActivity.class);
                    it.putExtra("slug", slug);
                    it.putExtra("title", J.s(g, "title"));
                    it.putExtra("orient", J.s(g, "orient", "landscape"));
                    a.startActivity(it);
                });
                l.addView(r);
            }
        } catch (Exception e) {
            l.addView(Ui.state(c, "alert", "Couldn't load the game list", String.valueOf(e.getMessage())));
        }
        return scroll(l);
    }
}

/** Start or join a 360 Meet room. The call itself runs in MeetActivity. */
final class MeetScreen extends Screen {
    @Override String title() { return "Meet"; }

    private void launch(String code) {
        try { a.startActivity(MeetActivity.intent(a, code)); }
        catch (Exception e) { toast("Couldn't open Meet: " + msg(e)); }
    }

    @Override View build() {
        LinearLayout l = col();
        if (!Auth.signedIn()) { l.addView(AuthView.build(this, "Sign in to start or join a meeting.")); return scroll(l); }
        l.addView(Ui.text(c, "Video and voice meetings with your 360 account, in the app. You can meet people on the website too.", 13, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, 14));
        TextView start = Ui.button(c, "Start a meeting", 0);
        start.setOnClickListener(v -> launch(null));
        l.addView(start);
        l.addView(Ui.label(c, "Join with a code"));
        final android.widget.EditText code = Ui.input(c, "Meeting code");
        code.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        l.addView(code);
        TextView join = Ui.button(c, "Join", 1);
        join.setLayoutParams(Ui.lp(Ui.MATCH, Ui.WRAP, 0, 10, 0, 0));
        join.setOnClickListener(v -> {
            String t = code.getText().toString().trim();
            if (!t.matches("[A-Za-z0-9\\-]{3,32}")) { toast("Enter the meeting code."); return; }
            launch(t);
        });
        l.addView(join);
        l.addView(Ui.text(c, "Screen sharing isn't available in the app yet, but you can see other people's shared screens.", 12, Ui.MUT, false), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 16, 0, 0));
        return scroll(l);
    }
}
