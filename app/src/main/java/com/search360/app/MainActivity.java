package com.search360.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Native shell: top bar, five tabs, stacked pages. No WebView anywhere in the app. */
public class MainActivity extends Activity {
    static final String[] TAB_IDS = {"home", "search", "mail", "ai", "apps"};
    static final String[] TAB_LABELS = {"Home", "Search", "Mail", "AI", "Apps"};
    static final String[] TAB_ICONS = {"home", "search", "mail", "chat", "grid"};
    static int lastTab = 0;

    private FrameLayout tabHost, pageLayer;
    private final Screen[] tabs = new Screen[5];
    private final View[] tabViews = new View[5];
    private final LinearLayout[] navItems = new LinearLayout[5];
    private TextView mailBadge;
    private int tab = 0;
    private final List<Screen> pages = new ArrayList<>();
    private final List<View> pageViews = new ArrayList<>();
    private Runnable pendingLocation, pendingCamera;
    private final Runnable authListener = this::authChanged;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        getWindow().getDecorView().post(new Runnable() { @Override public void run() { CrashLog.showIfAny(MainActivity.this); } });
        Store.init(this);
        Auth.init();
        Ui.init(this);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.BG));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.CARD);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        flags = Ui.dark ? (flags & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        getWindow().getDecorView().setSystemUiVisibility(flags);

        LinearLayout root = Ui.vbox(this);
        root.setBackground(Ui.backdrop());
        root.setFitsSystemWindows(true);
        root.addView(topBar(), Ui.lp(Ui.MATCH, Ui.WRAP));
        FrameLayout stage = new FrameLayout(this);
        tabHost = new FrameLayout(this);
        pageLayer = new FrameLayout(this);
        stage.addView(tabHost, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        stage.addView(pageLayer, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        root.addView(stage, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        root.addView(bottomNav(), Ui.lp(Ui.MATCH, Ui.WRAP));
        setContentView(root);

        Auth.listeners.add(authListener);
        selectTab(lastTab);
        refreshProfileChip();
        handleIntent(getIntent());
        if (FirstRunScreen.needed()) push(new FirstRunScreen());
        try { Updater.promptIfNewer(this); } catch (Throwable t) { }
    }

    @Override protected void onDestroy() {
        Auth.listeners.remove(authListener);
        for (Screen s : tabs) if (s != null) s.onDestroy();
        for (Screen s : pages) s.onDestroy();
        super.onDestroy();
    }

    /* ── chrome ─────────────────────────────────────────────── */
    private View topBar() {
        LinearLayout bar = Ui.hbox(this);
        bar.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(12), Ui.dp(8));
        TextView brand = Ui.text(this, "360", 22, Ui.ACC, true);
        brand.setLetterSpacing(-0.03f);
        bar.addView(brand, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        profileChip = Ui.hbox(this);
        profileChip.setBackground(Ui.ripple(Ui.shape(Ui.CARD, 19, Ui.LINE)));
        profileChip.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(12), Ui.dp(4));
        profileChip.setClickable(true);
        profileChip.setOnClickListener(v -> push(new AccountScreen()));
        FrameLayout avBox = new FrameLayout(this);
        avBox.setBackground(Ui.shape(Ui.ACC, 14, 0));
        avBox.setClipToOutline(true);
        chipInitial = Ui.text(this, "", 13, 0xFFFFFFFF, true);
        chipInitial.setGravity(Gravity.CENTER);
        avBox.addView(chipInitial, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        chipAvatar = new ImageView(this);
        chipAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avBox.addView(chipAvatar, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        profileChip.addView(avBox, Ui.lp(Ui.dp(28), Ui.dp(28), 0, 0, 7, 0));
        chipName = Ui.text(this, "", 13, Ui.TXT, true);
        chipName.setSingleLine(true);
        chipName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chipName.setMaxWidth(Ui.dp(84));
        profileChip.addView(chipName);
        profileChip.setContentDescription("Your profile");
        profileChip.setVisibility(View.GONE);
        bar.addView(profileChip, Ui.lp(Ui.WRAP, Ui.dp(38), 0, 0, 4, 0));
        Ui.pressable(profileChip);
        bar.addView(Ui.iconButton(this, "bell", v -> push(new NotificationsScreen())));
        bar.addView(Ui.iconButton(this, "user", v -> push(new AccountScreen())));
        bar.addView(Ui.iconButton(this, "sliders", v -> push(new SettingsScreen())));
        bar.addView(Ui.iconButton(this, Ui.dark ? "sun" : "moon", v -> {
            Store.put("theme", Ui.dark ? "light" : "dark");
            recreate();
        }));
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        LinearLayout wrap = Ui.vbox(this);
        wrap.addView(bar);
        wrap.addView(line, Ui.lp(Ui.MATCH, 1));
        return wrap;
    }

    private View bottomNav() {
        LinearLayout wrap = Ui.vbox(this);
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        wrap.addView(line, Ui.lp(Ui.MATCH, 1));
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(Ui.CARD);
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout it = Ui.vbox(this);
            it.setGravity(Gravity.CENTER);
            it.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
            it.setBackground(Ui.ripple(null));
            it.setClickable(true);
            it.setContentDescription(TAB_LABELS[i]);
            FrameLayout iconBox = new FrameLayout(this);
            ImageView ic = Ui.icon(this, TAB_ICONS[i], 22, Ui.MUT);
            iconBox.addView(ic, new FrameLayout.LayoutParams(Ui.dp(22), Ui.dp(22), Gravity.CENTER));
            if (i == 2) {
                mailBadge = Ui.text(this, "", 9, 0xFFFFFFFF, true);
                mailBadge.setGravity(Gravity.CENTER);
                mailBadge.setBackground(Ui.shape(Ui.BAD, 8, 0));
                mailBadge.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
                mailBadge.setVisibility(View.GONE);
                FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.WRAP, Ui.dp(16), Gravity.TOP | Gravity.END);
                iconBox.addView(mailBadge, bp);
            }
            it.addView(iconBox, new LinearLayout.LayoutParams(Ui.dp(34), Ui.dp(24)));
            TextView t = Ui.text(this, TAB_LABELS[i], 10.5f, Ui.MUT, true);
            it.addView(t, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 2, 0, 0));
            it.setOnClickListener(v -> selectTab(idx));
            Ui.pressable(it);
            nav.addView(it, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            navItems[i] = it;
        }
        wrap.addView(nav, Ui.lp(Ui.MATCH, Ui.WRAP));
        return wrap;
    }

    void setMailBadge(int n) {
        if (mailBadge == null) return;
        mailBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        mailBadge.setText(n > 99 ? "99+" : String.valueOf(n));
    }

    /* ── navigation ─────────────────────────────────────────── */
    private Screen makeTab(int i) {
        switch (i) {
            case 0: return new HomeScreen();
            case 1: return new SearchScreen();
            case 2: return new MailScreen();
            case 3: return new AiScreen();
            default: return new AppsScreen();
        }
    }

    void selectTab(int i) {
        while (!pages.isEmpty()) popPage();
        tab = i; lastTab = i;
        if (tabs[i] == null) {
            tabs[i] = makeTab(i);
            tabs[i].attach(this);
            tabViews[i] = tabs[i].build();
            tabHost.addView(tabViews[i], new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        }
        View prevShown = null;
        for (int k = 0; k < 5; k++) if (tabViews[k] != null && tabViews[k].getVisibility() == View.VISIBLE && k != i) prevShown = tabViews[k];
        for (int k = 0; k < 5; k++) {
            if (tabViews[k] != null) tabViews[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            boolean on = k == i;
            LinearLayout it = navItems[k];
            ((ImageView) ((FrameLayout) it.getChildAt(0)).getChildAt(0)).setColorFilter(on ? Ui.ACC : Ui.MUT, android.graphics.PorterDuff.Mode.SRC_IN);
            ((TextView) it.getChildAt(1)).setTextColor(on ? Ui.ACC : Ui.MUT);
        }
        if (prevShown != null) { tabViews[i].setAlpha(0f); tabViews[i].setTranslationY(Ui.dp(8)); tabViews[i].animate().alpha(1f).translationY(0).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator()).start(); }
        hideKeyboard();
        tabs[i].onShow();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        // animate on touch-down so the icon reacts the instant it is pressed, not on release
        if (ev.getAction() == android.view.MotionEvent.ACTION_DOWN) {
            try { Anim.onTap(getWindow().getDecorView(), ev.getRawX(), ev.getRawY()); } catch (Exception ignored) { }
        }
        return super.dispatchTouchEvent(ev);
    }

    void push(Screen s) {
        s.attach(this);
        LinearLayout page = Ui.vbox(this);
        page.setBackground(Ui.backdrop());
        page.setClickable(true);     // swallow touches so nothing leaks to the tab below
        LinearLayout head = Ui.hbox(this);
        head.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(12), Ui.dp(8));
        head.addView(Ui.iconButton(this, "back", v -> onBackPressed()));
        TextView t = Ui.text(this, s.title(), 17, Ui.TXT, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(t, Ui.lp(0, Ui.WRAP, 8, 0, 8, 0));
        ((LinearLayout.LayoutParams) t.getLayoutParams()).weight = 1f;
        View[] acts = s.actions();
        if (acts != null) for (View v : acts) head.addView(v);
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        page.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP));
        page.addView(line, Ui.lp(Ui.MATCH, 1));
        View body = s.build();
        page.addView(body, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        pageLayer.addView(page, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        page.setAlpha(0f); page.setTranslationX(Ui.dp(36));
        page.animate().alpha(1f).translationX(0).setDuration(230).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        pages.add(s); pageViews.add(page);
        s.onShow();
    }

    void popPage() { popPage(false); }

    /** animate: slide the page out to the right before removing it (used by Back). */
    void popPage(boolean animate) {
        if (pages.isEmpty()) return;
        Screen s = pages.remove(pages.size() - 1);
        final View v = pageViews.remove(pageViews.size() - 1);
        if (animate) {
            v.setClickable(false);
            v.animate().alpha(0f).translationX(Ui.dp(36)).setDuration(170).setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> pageLayer.removeView(v)).start();
        } else pageLayer.removeView(v);
        s.onDestroy();
    }

    @Override public void onBackPressed() {
        hideKeyboard();
        if (!pages.isEmpty()) {
            if (pages.get(pages.size() - 1).onBack()) return;
            popPage(true);
            return;
        }
        if (tabs[tab] != null && tabs[tab].onBack()) return;
        if (tab != 0) { selectTab(0); return; }
        super.onBackPressed();
    }

    private LinearLayout profileChip;
    private TextView chipName, chipInitial;
    private ImageView chipAvatar;
    private String chipFor = "";

    /** Name and picture next to the profile button. Shows the email name straight away, then the real profile. */
    private void refreshProfileChip() {
        if (profileChip == null) return;
        if (!Auth.signedIn()) { profileChip.setVisibility(View.GONE); chipFor = ""; return; }
        String em = Auth.email == null ? "" : Auth.email;
        String quick = em.contains("@") ? em.substring(0, em.indexOf('@')) : (em.isEmpty() ? "You" : em);
        profileChip.setVisibility(View.VISIBLE);
        if (!Auth.userId.equals(chipFor)) {
            chipName.setText(quick);
            chipInitial.setText(quick.isEmpty() ? "?" : quick.substring(0, 1).toUpperCase(java.util.Locale.US));
            chipAvatar.setImageDrawable(null);
        }
        final String uid = Auth.userId;
        chipFor = uid;
        Http.async(() -> Api.rest("GET", "profiles?select=username,first_name,last_name,avatar_url&id=eq." + Http.enc(uid), null, true), (rows, e) -> {
            if (e != null || rows == null || rows.length() == 0 || !uid.equals(Auth.userId)) return;
            JSONObject p = rows.optJSONObject(0);
            if (p == null) return;
            String first = J.s(p, "first_name"), user = J.s(p, "username");
            String name = !first.isEmpty() ? first : !user.isEmpty() ? user : chipName.getText().toString();
            chipName.setText(name);
            chipInitial.setText(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(java.util.Locale.US));
            String av = J.s(p, "avatar_url");
            if (av.startsWith("https://")) Img.load(av, chipAvatar);
        });
    }

    private void authChanged() {
        refreshProfileChip();
        for (Screen s : tabs) if (s != null) s.onAuth();
        for (Screen s : new ArrayList<>(pages)) s.onAuth();
    }

    /* ── helpers used by screens ────────────────────────────── */
    void toast(String s) { Popup.toast(this, s); }

    interface PickCb { void got(Uri uri); }
    private PickCb pickCb;

    /** System file picker; the callback runs on the main thread with the chosen content URI. */
    void pickFile(String mime, PickCb cb) {
        pickCb = cb;
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType(mime);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i, "Choose a file"), 4242);
        } catch (Exception e) { pickCb = null; toast("No file picker available."); }
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req != 4242) return;
        PickCb cb = pickCb; pickCb = null;
        if (cb != null && res == RESULT_OK && d != null && d.getData() != null) cb.got(d.getData());
    }

    void openExternal(String url) {
        try {
            Uri u = Uri.parse(url);
            if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme())) return;
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception ignored) { }
    }

    void hideKeyboard() {
        View f = getCurrentFocus();
        if (f != null) {
            InputMethodManager m = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (m != null) m.hideSoftInputFromWindow(f.getWindowToken(), 0);
        }
    }

    void requestLocation(Runnable granted) {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            granted.run();
            return;
        }
        pendingLocation = granted;
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 7);
    }

    void requestCamera(Runnable granted) {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { granted.run(); return; }
        pendingCamera = granted;
        requestPermissions(new String[]{Manifest.permission.CAMERA}, 8);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 8) {
            Runnable r = pendingCamera; pendingCamera = null;
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && r != null) r.run();
            else toast("Camera permission is needed for this. You can still add a photo.");
            return;
        }
        if (code != 7) return;
        boolean ok = false;
        for (int r : res) if (r == PackageManager.PERMISSION_GRANTED) ok = true;
        Runnable r = pendingLocation; pendingLocation = null;
        if (ok && r != null) r.run();
        else toast("Location permission is needed for this.");
    }

    /* ── OAuth return trip: three60app://auth-callback#access_token=… ── */
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); }

    /** https://360-search.com/invite/CODE, /consent?..., /notifications, /discover opened from other apps. */
    private void openWebLink(Uri u) {
        String p = u.getPath() == null ? "" : u.getPath();
        if (p.startsWith("/invite")) {
            String code = p.length() > 8 ? p.substring(8) : "";
            if (code.isEmpty()) { String q = u.getQueryParameter("code"); code = q == null ? u.getQueryParameter("invite") : q; }
            if (code != null && !code.isEmpty()) push(new InviteScreen(code)); else push(new ServerBrowseScreen());
        } else if (p.startsWith("/consent")) push(new ConsentScreen(u));
        else if (p.startsWith("/notifications")) push(new NotificationsScreen());
        else if (p.startsWith("/discover")) push(new ServerBrowseScreen());
    }

    private void handleIntent(Intent i) {
        if (i != null && "aura".equals(i.getStringExtra("open"))) {
            String m = i.getStringExtra("mode"); LensScreen.mode = m == null ? "identify" : m;
            i.removeExtra("open"); push(new LensScreen()); return;
        }
        if (i != null && "search".equals(i.getStringExtra("open"))) { i.removeExtra("open"); selectTab(1); return; }
        if (i != null && "tool".equals(i.getStringExtra("open"))) {
            int t = i.getIntExtra("tool", -1); i.removeExtra("open");
            if (t >= 0 && t < Tiles.TOOLS.length) push(Tiles.make(t));
            return;
        }
        if (i != null && "timer".equals(i.getStringExtra("open"))) { i.removeExtra("open"); push(new TimerScreen()); return; }
        if (i != null && i.getData() != null && "https".equals(i.getData().getScheme())) { openWebLink(i.getData()); setIntent(new Intent()); return; }
        if (i == null || i.getData() == null || !"three60app".equals(i.getData().getScheme())) return;
        final Uri u = i.getData();
        setIntent(new Intent());   // consume so a rotation does not replay it
        Http.async(() -> { Auth.handleCallback(u); return Boolean.TRUE; }, (v, e) -> {
            if (e != null) toast(e.getMessage() == null ? "Sign-in failed." : e.getMessage());
            else if (Auth.signedIn()) toast("Signed in");
        });
    }
}
