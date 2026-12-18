package com.mihir.tvhome;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.app.ActivityManager;
import android.graphics.Paint;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.net.wifi.WifiInfo;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Apple TV style home screen: clock top-left, pills top-right, the focused dock app's name over an
 * ambient glow, a dock of pinned apps, and every other app in a grid that scrolls up on Down.
 * Plain framework views only (no AndroidX), no network, no background work.
 */
public class MainActivity extends Activity {

    // Dock, hidden apps, Live TV and grid width come from res/values/config.xml.
    private String[] dockApps;
    private final Set<String> hidden = new HashSet<>();
    private String liveTvPkg, inputPickerPkg;
    private int cols;

    static final class App {
        String pkg, label;
        ComponentName component;
        Drawable art;
        boolean isBanner;
        int color;
    }

    private final Map<String, Integer> colorCache = new HashMap<>();
    private final List<View> dockCards = new ArrayList<>();
    private final List<View> gridCards = new ArrayList<>();
    private final List<View> pills = new ArrayList<>();

    private HomeScrollView scroll;
    private LinearLayout content, dockRow;
    private FrameLayout hero;
    private LinearLayout grid;
    private View glow;
    private ImageView wallBack, wallFront;
    private View gridShade;
    private String[] wallpapers = new String[0];
    private int wallIndex = -1;
    private long wallChangedAt;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable rotateWallpaper = this::nextWallpaper;
    static final long WALLPAPER_INTERVAL_MS = 10 * 60 * 1000;
    /** Animated app-colour outline on the focused tile. Off: lighter and cleaner on light tiles. See variants\README.txt. */
    private static final boolean LINING = false;
    private TextView greeting, clock, ampm, date, title, wifiPill, appsLabel;
    private int glowColor = 0xFF3A3A3A;
    private ValueAnimator glowAnim;
    private int lastFocusedId = View.NO_ID;
    private String appsSig = "";
    private int rememberedId = View.NO_ID;   // where focus really was (never the default chip Android grabs on return)
    private int lastDockId = View.NO_ID;
    private boolean firstShow = true;
    private int packageSeq;
    private PopupWindow inputsPopup;

    // Vitals strip (top right): CPU, RAM, ping, traffic.
    private TextView cpuVal, cpuSub, ramVal, ramSub, pingVal, pingSub, netVal, netSub;
    private Bar cpuBar, ramBar;
    private boolean visible;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable sampleTick = new Runnable() {
        @Override public void run() {
            sample();
            handler.postDelayed(this, visible ? 3000 : 15000);
        }
    };

    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateClock(); updateWifi(); }
    };
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { buildApps(); }
    };

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dockApps = getResources().getStringArray(R.array.dock_apps);
        hidden.addAll(Arrays.asList(getResources().getStringArray(R.array.hidden_apps)));
        hidden.add(getPackageName());
        liveTvPkg = getString(R.string.live_tv_package);
        inputPickerPkg = getString(R.string.input_picker_package);
        cols = getResources().getInteger(R.integer.columns);
        demo = getResources().getBoolean(R.bool.demo_mode);
        showRd = getResources().getBoolean(R.bool.show_rd);
        if (demo) { rdText = "RD \u00b7 87 d"; rdColor = 0xFF30D158; }
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        setContentView(buildUi());
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> {
            android.util.Log.i("tvhome", "focus " + focusName(o) + " -> " + focusName(n));
            if (n == null) return;
            if (movingBusy) { if (n.getTag() instanceof App) rememberedId = n.getId(); return; }
            if (o == null) {
                // Focus came from nowhere: Android handed it to its default (the first chip). Send it back to where the user was.
                View back = rememberedId == View.NO_ID ? null : findViewById(rememberedId);
                if (back == null && !dockCards.isEmpty()) back = dockCards.get(0);
                if (back != null && back != n && !(n.getTag() instanceof App)) {
                    final View target = back;
                    lastFocusedId = target.getId();
                    handler.post(target::requestFocus);
                    return;
                }
            }
            rememberedId = n.getId();
        });
        ensureMediaListener();
        HomeGuard.ensureEnabled(this);
        buildApps();

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(packages, pf);
        handler.post(sampleTick); // traffic history keeps filling (every 15 s) while Home is in the background
    }

    @Override
    protected void onResume() {
        super.onResume();
        setAnimScale(false);   // back from a 1x-animation app (see FULL_ANIM_PKGS)
        IntentFilter tf = new IntentFilter(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        tf.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        registerReceiver(tick, tf);
        updateClock();
        updateWifi();
        visible = true;
        handler.removeCallbacks(sampleTick);
        handler.post(sampleTick);
        View last = lastFocusedId == View.NO_ID ? null : findViewById(lastFocusedId);
        if (last == null && !dockCards.isEmpty()) last = dockCards.get(0);
        if (last != null) last.requestFocus();
        // Catch installs/removals that happened while another app was in front.
        if (getPackageManager().getChangedPackages(packageSeq) != null) buildApps();
        if (firstShow) { firstShow = false; playEntrance(); }
        // New photo on return if the current one has been up for the full interval.
        if (wallIndex < 0 || SystemClock.elapsedRealtime() - wallChangedAt >= WALLPAPER_INTERVAL_MS) nextWallpaper();
        else scheduleWallpaper(WALLPAPER_INTERVAL_MS - (SystemClock.elapsedRealtime() - wallChangedAt));
    }

    /** The system drops our media listener from enabled_notification_listeners at every boot; put it back (needs the adb-granted WRITE_SECURE_SETTINGS). */
    private void ensureMediaListener() {
        try {
            String me = new ComponentName(this, MediaListener.class).flattenToString();
            String cur = android.provider.Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            if (cur != null && cur.contains(me)) return;
            android.provider.Settings.Secure.putString(getContentResolver(), "enabled_notification_listeners",
                    cur == null || cur.isEmpty() ? me : cur + ":" + me);
        } catch (SecurityException ignored) { }
    }
    /** A fresh process lets Android pick the first focusable view (the top-left chip); always return to the last tile instead. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || dockCards.isEmpty()) return;
        View target = rememberedId == View.NO_ID ? null : findViewById(rememberedId);
        if (target == null) target = dockCards.get(0);
        if (getCurrentFocus() != target && (rememberedId == View.NO_ID || getCurrentFocus() == null)) target.requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (movingPkg != null) endMove();
        visible = false;
        handler.removeCallbacks(rotateWallpaper);
        unregisterReceiver(tick);
        if (inputsPopup != null) inputsPopup.dismiss();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(packages);
        handler.removeCallbacks(sampleTick);
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: back to the dock tile you were on (not a reset), scrolled to the top.
        if (inputsPopup != null) inputsPopup.dismiss();
        View d = lastDockId == View.NO_ID ? null : findViewById(lastDockId);
        if (d == null && !dockCards.isEmpty()) d = dockCards.get(0);
        if (d != null) d.requestFocus();
        scroll.smoothScrollTo(0, 0);
    }

    @Override
    public void onBackPressed() {
        // Home has nowhere to go back to; Back from the grid returns to the dock.
        if (scroll.getScrollY() > 0 && !dockCards.isEmpty()) dockCards.get(0).requestFocus();
    }

    // ---------------------------------------------------------------- layout

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // Wallpaper: two stacked layers so a new photo can crossfade in over the old one.
        wallBack = wallpaperLayer();
        wallFront = wallpaperLayer();
        root.addView(wallBack, new FrameLayout.LayoutParams(-1, -1));
        root.addView(wallFront, new FrameLayout.LayoutParams(-1, -1));
        // Scrim: darker at the top (clock, pills) and bottom (dock) so text stays readable.
        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xB3000000, 0x40000000, 0x26000000, 0x8C000000, 0xE6000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        gridShade = new View(this);
        gridShade.setBackgroundColor(0xB3000000);
        gridShade.setAlpha(0f);
        root.addView(gridShade, new FrameLayout.LayoutParams(-1, -1));
        try {
            wallpapers = getAssets().list("wallpapers");
        } catch (java.io.IOException ignored) { }

        glow = new View(this);   // global glow removed; kept only so old call sites stay valid
        glow.setVisibility(View.GONE);

        scroll = new HomeScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFillViewport(true);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));

        // Hero: exactly one screen tall, header on top, title + dock at the bottom.
        hero = new FrameLayout(this);
        hero.setClipChildren(false);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        content.addView(hero, new LinearLayout.LayoutParams(-1, screenH));

        hero.addView(buildHeader(), lp(-1, -2, Gravity.TOP, dp(48), dp(36), dp(48), 0));

        // Detail card is switched off for now (felt cluttered); buildDetailCard()/scheduleDetail() are kept to re-enable later.

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setClipChildren(false);
        bottom.setClipToPadding(false);
        hero.addView(bottom, lp(-1, -2, Gravity.BOTTOM, dp(48), 0, dp(48), dp(30)));

        title = text(34, "sans-serif-light", Color.WHITE);
        title.setShadowLayer(dp(18), 0, 0, 0x66000000);
        title.setSingleLine(true);
        bottom.addView(title, new LinearLayout.LayoutParams(-2, -2));
        ((LinearLayout.LayoutParams) title.getLayoutParams()).setMargins(dp(8), 0, 0, dp(14));

        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER);
        dockRow.setClipChildren(false);
        dockRow.setClipToPadding(false);
        dockRow.setPadding(dp(20), dp(22), dp(20), dp(22));
        GradientDrawable band = new GradientDrawable();
        band.setCornerRadius(dp(26));
        band.setColor(0x1FFFFFFF);
        band.setStroke(dp(1), 0x14FFFFFF);
        dockRow.setBackground(band);
        bottom.addView(dockRow, new LinearLayout.LayoutParams(-1, -2));

        appsLabel = text(11, "sans-serif-medium", 0x99FFFFFF);
        appsLabel.setText("ALL APPS");
        appsLabel.setLetterSpacing(0.22f);
        content.addView(appsLabel, llp(-2, -2, dp(68), dp(8), 0, dp(18)));

        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        content.addView(grid, llp(-1, -2, dp(68), 0, dp(68), dp(160)));
        return root;
    }

    private View buildHeader() {
        FrameLayout header = new FrameLayout(this);
        header.setClipChildren(false);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        greeting = text(10, "sans-serif-medium", 0xB3FFFFFF);
        greeting.setLetterSpacing(0.25f);
        greeting.setSingleLine(true);
        greeting.setPadding(0, 0, dp(16), 0);
        left.addView(greeting);

        LinearLayout clockRow = new LinearLayout(this);
        clockRow.setGravity(Gravity.BOTTOM);
        clock = text(54, "sans-serif-thin", Color.WHITE);
        clock.setIncludeFontPadding(false);
        clockRow.addView(clock);
        ampm = text(12, "sans-serif-light", 0xCCFFFFFF);
        clockRow.addView(ampm, llp(-2, -2, dp(6), 0, 0, dp(8)));
        left.addView(clockRow, llp(-2, -2, 0, dp(2), 0, dp(2)));

        date = text(10, "sans-serif-medium", 0x99FFFFFF);
        date.setSingleLine(true);
        date.setPadding(0, 0, dp(16), 0); // letterSpacing is not counted in the measured width
        date.setLetterSpacing(0.22f);
        left.addView(date);
        for (TextView t : new TextView[]{greeting, clock, ampm, date}) t.setShadowLayer(dp(10), 0, dp(1), 0xB3000000);
        header.addView(left, new FrameLayout.LayoutParams(dp(420), -2, Gravity.START | Gravity.TOP));

        LinearLayout right = new LinearLayout(this);
        right.setGravity(Gravity.CENTER_VERTICAL);
        right.setClipChildren(false);
        addStatusChips(right);
        TextView inputs = pill("Inputs", IconDrawable.INPUT);
        inputsPill = inputs;
        inputs.setOnClickListener(v -> showInputs(v));
        wifiPill = pill("Wi-Fi", IconDrawable.WIFI);
        wifiPill.setOnClickListener(v -> showNetwork(v));
        TextView settings = pill("Settings", IconDrawable.GEAR);
        settings.setOnClickListener(v -> launch(new Intent(Settings.ACTION_SETTINGS)));
        for (TextView p : new TextView[]{inputs, wifiPill, settings}) {
            right.addView(p, llp(-2, dp(36), dp(10), 0, 0, 0));
            pills.add(p);
        }
        header.addView(right, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP));

        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        vp.topMargin = dp(50);
        vitalsView = buildVitals();
        header.addView(vitalsView, vp);

        // Now-playing chip: under the date, display only (the Spotify tile in the dock is the way in).
        // One pill: cover art, scrolling title, time left. Hidden unless Spotify has a session.
        spBox = new LinearLayout(this);
        spBox.setOrientation(LinearLayout.HORIZONTAL);
        spBox.setGravity(Gravity.CENTER_VERTICAL);
        // No pill: the line sits softly under the date.
        spBox.setVisibility(View.GONE);
        spArt = new ImageView(this);
        spArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        spArt.setClipToOutline(true);
        spArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(5)); }
        });
        spArt.setVisibility(View.GONE);
        spBox.addView(spArt, llp(dp(22), dp(22), 0, 0, dp(10), 0));
        spChip = text(14, "sans-serif", 0xCCFFFFFF);
        spChip.setSingleLine(true);
        spChip.setHorizontallyScrolling(true);
        spChip.setFocusable(false);
        spChip.setShadowLayer(dp(3), 0, dp(1), 0xAA000000);
        spClip = new FrameLayout(this);   // fixed-width window: the title is measured to fit it, and only bounces inside it as a last resort
        spClip.addView(spChip, new FrameLayout.LayoutParams(-2, -2));
        spBox.addView(spClip, new LinearLayout.LayoutParams(-2, -2));
        spTime = text(14, "sans-serif", 0x80FFFFFF);
        spTime.setSingleLine(true);
        spTime.setGravity(Gravity.END);
        spTime.setShadowLayer(dp(3), 0, dp(1), 0xAA000000);
        spBox.addView(spTime, llp(-2, -2, dp(12), 0, 0, 0));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, dp(28), Gravity.START | Gravity.TOP);
        sp.topMargin = dp(100);
        header.addView(spBox, sp);
        return header;
    }

    private static String focusName(View v) {
        if (v == null) return "none";
        if (v.getTag() instanceof App) return "tile:" + ((App) v.getTag()).label;
        if (v instanceof TextView) return "chip:" + ((TextView) v).getText();
        return v.getClass().getSimpleName();
    }

    private TextView inputsPill;
    private String spNow;
    private LinearLayout detailCard;
    private TextView dName, dSub, dLine1, dLine2;
    private View dBar;
    private App detailApp;
    private final Runnable showDetailRun = new Runnable() { @Override public void run() { showDetail(); } };

    // ---------------------------------------------------------------- detail card

    private void buildDetailCard() {
        detailCard = new LinearLayout(this);
        detailCard.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0x73000000);
        bg.setStroke(dp(1), 0x26FFFFFF);
        detailCard.setBackground(bg);
        dBar = new View(this);
        detailCard.addView(dBar, llp(dp(4), -1, dp(14), dp(14), 0, dp(14)));
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(16), dp(14), dp(22), dp(14));
        in.setMinimumWidth(dp(330));
        dSub = text(10, "sans-serif-medium", 0xB3FFFFFF);
        dSub.setLetterSpacing(0.22f);
        dSub.setPadding(0, 0, dp(16), 0);   // letterSpacing is not counted in the measured width
        dSub.setSingleLine(true);
        dName = text(26, "sans-serif-light", Color.WHITE);
        dName.setSingleLine(true);
        dLine1 = text(13, "sans-serif", 0xE6FFFFFF);
        dLine2 = text(13, "sans-serif", 0xB3FFFFFF);
        in.addView(dSub);
        in.addView(dName, llp(-2, -2, 0, dp(2), 0, dp(6)));
        in.addView(dLine1);
        in.addView(dLine2, llp(-2, -2, 0, dp(2), 0, 0));
        detailCard.addView(in, new LinearLayout.LayoutParams(-2, -2));
        detailCard.setMinimumWidth(dp(340));
        for (TextView x : new TextView[]{dLine1, dLine2}) { x.setSingleLine(true); x.setEllipsize(android.text.TextUtils.TruncateAt.END); x.setMaxWidth(dp(380)); }
        detailCard.setAlpha(0f);
        detailCard.setVisibility(View.INVISIBLE);
    }

    private void scheduleDetail(App app) {
        handler.removeCallbacks(showDetailRun);
        detailApp = app;
        handler.postDelayed(showDetailRun, 700);   // only when the selection rests
    }

    private void hideDetail() {
        handler.removeCallbacks(showDetailRun);
        detailApp = null;
        if (detailCard == null || detailCard.getVisibility() != View.VISIBLE) return;
        detailCard.animate().alpha(0f).translationY(dp(6)).setDuration(140)
                .withEndAction(() -> { if (detailApp == null) detailCard.setVisibility(View.INVISIBLE); }).start();
    }

    private void showDetail() {
        if (detailApp == null || detailCard == null) return;
        fillDetail();
        dBar.setBackgroundColor(detailApp.color | 0xFF000000);
        detailCard.setVisibility(View.VISIBLE);
        detailCard.setTranslationY(dp(8));
        detailCard.animate().alpha(1f).translationY(0).setDuration(260).start();
    }

    private static String stateName(int s) {
        return s == 2 ? "Steam running" : s == 1 ? "on, Steam not running" : s == 0 ? "off" : "checking…";
    }

    private void fillDetail() {
        App a = detailApp;
        if (a == null) return;
        String sub, l1 = "", l2 = "";
        switch (a.pkg) {
            case "com.spotify.tv.android":
                sub = spNow != null ? "NOW PLAYING" : "MUSIC";
                l1 = spNow != null ? spNow : "Nothing playing right now";
                break;
            case "com.valvesoftware.steamlink":
                sub = "STREAM FROM YOUR PCS";
                if (pcs.size() > 0) l1 = pcs.get(0).name + " · " + stateName(pcs.get(0).state);
                if (pcs.size() > 1) l2 = pcs.get(1).name + " · " + stateName(pcs.get(1).state);
                break;
            case "com.stremio.one":
                sub = "STREAMING HUB";
                l1 = "Real-Debrid " + rdText.replaceFirst("^RD · ", "");
                break;
            case "com.google.android.youtube.tv": sub = "VIDEOS & SUBSCRIPTIONS"; break;
            case "com.amazon.amazonvideo.livingroom": sub = "AMAZON"; break;
            case "org.jellyfin.androidtv": sub = "YOUR MEDIA SERVER"; break;
            default: sub = "APP";
        }
        if (l2.isEmpty()) {
            try { l2 = "Version " + getPackageManager().getPackageInfo(a.pkg, 0).versionName.split("[+ -]")[0]; } catch (Exception ignored) { }
        }
        dSub.setText(sub);
        dName.setText(a.label);
        dLine1.setText(l1);
        dLine1.setVisibility(l1.isEmpty() ? View.GONE : View.VISIBLE);
        dLine2.setText(l2);
        dLine2.setVisibility(l2.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void addStatusChips(LinearLayout row) {
        rdDot = new GradientDrawable();
        rdChip = chip("RD …", rdDot);
        rdChip.setOnClickListener(v -> showRealDebrid(v));
        row.addView(rdChip, llp(-2, dp(36), dp(10), 0, 0, 0));
        if (showRd) pills.add(rdChip); else rdChip.setVisibility(View.GONE);
        for (String s : getResources().getStringArray(R.array.pcs)) {
            String[] p = s.split("\\|");
            if (p.length < 2) continue;
            final Pc pc = new Pc();
            pc.name = p[0].trim(); pc.ip = p[1].trim(); pc.mac = p.length > 2 ? p[2].trim() : "";
            pc.dot = new GradientDrawable();
            pc.chip = chip(pc.name, pc.dot);
            pc.chip.setOnClickListener(v -> {
                if (pc.state == 0 && pc.mac.isEmpty()) android.widget.Toast.makeText(this, "No MAC address set for " + pc.name + ", cannot wake it", android.widget.Toast.LENGTH_SHORT).show();
                else if (pc.state == 0) { wake(pc); android.widget.Toast.makeText(this, "Waking " + pc.name + "…", android.widget.Toast.LENGTH_SHORT).show(); }
                else openPackage("com.valvesoftware.steamlink");
            });
            pcs.add(pc);
            row.addView(pc.chip, llp(-2, dp(36), dp(10), 0, 0, 0));
            pills.add(pc.chip);
        }
    }

    // ---------------------------------------------------------------- status chips

    private static final class Pc {
        String name, ip, mac;
        volatile int state = -1;   // -1 unknown, 0 off, 1 online, 2 Steam running
        TextView chip;
        GradientDrawable dot;
    }

    private final List<Pc> pcs = new ArrayList<>();
    private TextView rdChip, spChip, spTime;
    private boolean demo, showRd = true;   // demo: screenshot build with fake data; showRd: Real-Debrid chip on/off (both set at build time)
    private LinearLayout spBox;
    private FrameLayout spClip;
    private View vitalsView;
    private String spFitKey = "";
    private int spGen;
    private ImageView spArt;
    private Bitmap spArtBmp;
    // Own clock: re-synced only when Spotify reports a real change (track, play/pause, seek); otherwise it just counts.
    private long spDurMs, spAnchorPos, spAnchorAt, spLastPsPos, spLastPsUpd;
    private String spTrackKey = "";
    private boolean spPlaying, spTimeOk;
    private final Runnable spTick = new Runnable() {
        @Override public void run() {
            showTimeLeft();
            if (spPlaying && visible && spBox.getVisibility() == View.VISIBLE) handler.postDelayed(this, 1000);
        }
    };
    private void showTimeLeft() {
        if (spDurMs <= 0 || !spTimeOk) { spTime.setText(""); return; }   // none/stopped: no honest number to show
        long pos = spAnchorPos + (spPlaying ? SystemClock.elapsedRealtime() - spAnchorAt : 0);
        long left = Math.max(0, (spDurMs - pos + 999) / 1000);
        spTime.setText(String.format(Locale.US, "-%d:%02d", left / 60, left % 60));
    }
    private GradientDrawable rdDot;

    private volatile String rdText = "RD …";
    private volatile int rdColor = 0xFF8E8E93;
    private long rdCheckedAt = -1;
    private static final String SPOTIFY = "com.spotify.tv.android";

    /** Small glass chip, optionally led by a coloured status dot. */
    private TextView chip(String label, GradientDrawable dot) {
        final TextView c = text(12, "sans-serif-medium", 0xF2FFFFFF);
        c.setText(label);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(12), 0, dp(14), 0);
        if (dot != null) {
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(0xFF8E8E93);
            dot.setSize(dp(9), dp(9));
            dot.setBounds(0, 0, dp(9), dp(9));
            c.setCompoundDrawables(dot, null, null, null);
        }
        c.setCompoundDrawablePadding(dp(8));
        c.setFocusable(true);
        c.setId(View.generateViewId());
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0x66000000);
        bg.setStroke(dp(1), 0x33FFFFFF);
        c.setBackground(bg);
        c.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0xF2FFFFFF : 0x66000000);
            ((TextView) v).setTextColor(has ? 0xFF111111 : 0xF2FFFFFF);
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                    .setInterpolator(new OvershootInterpolator(2f)).setDuration(220).start();
            if (has) { lastFocusedId = v.getId(); scroll.smoothScrollTo(0, 0); fadeGlow(1f); hideDetail(); }
        });
        return c;
    }

    private static int probe(String ip, int port) {   // 1 open, 2 refused (host is up), 0 no answer
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 350);
            return 1;
        } catch (java.net.ConnectException e) {
            return e.getMessage() != null && e.getMessage().toLowerCase(Locale.US).contains("refused") ? 2 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Runs on the io thread. */
    private void pollPcs() {
        if (demo) { int i = 0; for (Pc pc : pcs) pc.state = i++ == 0 ? 2 : 1; return; }   // first PC "Steam running", second "on"
        for (Pc pc : pcs) {
            if (probe(pc.ip, 27036) == 1) { pc.state = 2; continue; }       // Steam client is running
            boolean up = probe(pc.ip, 445) != 0 || probe(pc.ip, 3389) != 0 || probe(pc.ip, 135) != 0;
            pc.state = up ? 1 : 0;
        }
    }

    private void wake(final Pc pc) {
        try {
            io.execute(() -> {
                try {
                    String[] h = pc.mac.split("[:-]");
                    byte[] mac = new byte[6];
                    for (int i = 0; i < 6; i++) mac[i] = (byte) Integer.parseInt(h[i], 16);
                    byte[] pkt = new byte[102];
                    for (int i = 0; i < 6; i++) pkt[i] = (byte) 0xFF;
                    for (int i = 1; i <= 16; i++) System.arraycopy(mac, 0, pkt, i * 6, 6);
                    try (java.net.DatagramSocket ds = new java.net.DatagramSocket()) {
                        ds.setBroadcast(true);
                        for (String dst : new String[]{"255.255.255.255", pc.ip.substring(0, pc.ip.lastIndexOf('.')) + ".255"})
                            for (int port : new int[]{9, 7})
                                ds.send(new java.net.DatagramPacket(pkt, pkt.length, java.net.InetAddress.getByName(dst), port));
                    }
                } catch (Exception e) {
                    android.util.Log.i("tvhome", "wol failed " + e);
                }
            });
        } catch (RuntimeException ignored) { }
    }

    /** Runs on the io thread, at most every 5 minutes. The token is never in the app: push it to the TV with tools\set-rd-token.ps1. */
    private void pollRealDebrid() {
        if (!showRd || demo) return;
        long now = SystemClock.elapsedRealtime();
        if (rdCheckedAt > 0 && now - rdCheckedAt < 300_000) return;
        rdCheckedAt = now;
        java.io.File f = new java.io.File(getExternalFilesDir(null), "rd_token.txt");
        if (!f.exists()) { rdText = "RD · add token"; rdColor = 0xFF8E8E93; return; }
        java.net.HttpURLConnection c = null;
        try {
            String token;
            try (BufferedReader r = new BufferedReader(new FileReader(f))) { token = r.readLine().trim(); }
            c = (java.net.HttpURLConnection) new java.net.URL("https://api.real-debrid.com/rest/1.0/user").openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Authorization", "Bearer " + token);
            int code = c.getResponseCode();
            if (code == 401 || code == 403) { rdText = "RD · bad token"; rdColor = 0xFFFF453A; return; }
            if (code != 200) { rdText = "RD · error " + code; rdColor = 0xFFFFB340; return; }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                String l; while ((l = r.readLine()) != null) sb.append(l);
            }
            org.json.JSONObject j = new org.json.JSONObject(sb.toString());
            long secs = j.optLong("premium", 0);
            if (!"premium".equals(j.optString("type")) || secs <= 0) { rdText = "RD · expired"; rdColor = 0xFFFF453A; return; }
            long days = secs / 86400;
            rdText = "RD · " + days + " d";
            rdColor = days > 14 ? 0xFF30D158 : 0xFFFFB340;
        } catch (Exception e) {
            rdText = "RD · offline"; rdColor = 0xFF8E8E93;
            rdCheckedAt = SystemClock.elapsedRealtime() - 280_000;   // network not up yet (boot): retry in ~20 s, not 5 min
            android.util.Log.i("tvhome", "rd failed " + e);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static int stateColor(int s) {
        return s == 2 ? 0xFF30D158 : s == 1 ? 0xFFFFB340 : s == 0 ? 0xFF6E6E73 : 0xFF8E8E93;
    }

    private void updateChips() {
        for (Pc pc : pcs) {
            pc.dot.setColor(stateColor(pc.state));
            pc.chip.invalidate();
        }
        if (detailApp != null && detailCard != null && detailCard.getVisibility() == View.VISIBLE) fillDetail();
        rdChip.setText(rdText);
        rdDot.setColor(rdColor);
        rdChip.invalidate();
    }

    /**
     * Fit "title · artists" into the room between the date column and the stats card, measured rather than guessed.
     * The time slot is reserved at the widest digits for this track's length, so nothing is wasted on it.
     * Fits: static. Doesn't: bounce right and back twice, then settle on a shorter form (drop the longest extra
     * artist first, then the artists altogether; a title that is still too long is cut with an ellipsis).
     */
    private void fitSpotifyText(String title, String artist, long durMs) {
        View header = (View) spBox.getParent();
        int left = vitalsView != null ? vitalsView.getLeft() : 0;
        int total = (left > 0 ? left : dp(312)) - header.getPaddingLeft() - dp(20);
        long mins = Math.max(0, durMs / 60000);
        String widest = "-" + (mins >= 100 ? "888" : mins >= 10 ? "88" : "8") + ":88";
        int timeW = durMs > 0 ? (int) Math.ceil(spTime.getPaint().measureText(widest)) + dp(2) : 0;
        int artW = spArtBmp != null ? dp(32) : 0;
        int avail = Math.max(dp(80), total - artW - (timeW > 0 ? timeW + dp(12) : 0));
        String key = title + "|" + artist + "|" + avail + "|" + timeW + "|" + artW;
        if (key.equals(spFitKey)) return;
        spFitKey = key;
        final int gen = ++spGen;

        spTime.setMinWidth(timeW);
        spChip.animate().cancel();
        spChip.setTranslationX(0);

        android.graphics.Paint p = spChip.getPaint();
        String prefix = spArtBmp == null ? "♪  " : "";
        String full = prefix + (artist.isEmpty() ? title : title + " · " + artist);
        float w = p.measureText(full);
        if (w <= avail) { showSpotifyText(full, w, avail, false); return; }

        showSpotifyText(full, w, avail, false);
        // shorter form for after the bounces
        List<String> as = new ArrayList<>();
        for (String s : artist.split(",\\s*")) if (!s.trim().isEmpty()) as.add(s.trim());
        String shortText = prefix + title;
        while (!as.isEmpty()) {
            String cand = prefix + title + " · " + String.join(", ", as);
            if (p.measureText(cand) <= avail) { shortText = cand; break; }
            if (as.size() == 1) break;
            int longest = 0;
            for (int i = 1; i < as.size(); i++) if (as.get(i).length() > as.get(longest).length()) longest = i;
            as.remove(longest);
        }
        spBounce(gen, 0, w - avail, shortText, avail);
    }

    private void showSpotifyText(String text, float w, int avail, boolean cut) {
        spChip.setText(text);
        spChip.setEllipsize(cut ? android.text.TextUtils.TruncateAt.END : null);
        int tw = cut ? avail : (int) Math.ceil(w) + dp(2);
        spChip.setLayoutParams(new FrameLayout.LayoutParams(tw, -2));
        spClip.setLayoutParams(new LinearLayout.LayoutParams(Math.min(tw, avail), -2));
    }

    /** Right end, back to the left, twice; then the shorter form. Pauses use the handler and the slide is corrected for the system animation scale. */
    private void spBounce(final int gen, final int step, final float dist, final String shortText, final int avail) {
        if (gen != spGen) return;
        if (step >= 4) {
            float sw = spChip.getPaint().measureText(shortText);
            showSpotifyText(shortText, sw, avail, sw > avail);
            spChip.setTranslationX(0);
            return;
        }
        handler.postDelayed(() -> {
            if (gen != spGen) return;
            float scale = Math.max(0.05f, android.animation.ValueAnimator.getDurationScale());
            long ms = (long) (dist / dp(80) * 1000 / scale);   // about 80 dp per second
            spChip.animate().translationX(step % 2 == 0 ? -dist : 0).setDuration(ms)
                    .setInterpolator(new android.view.animation.LinearInterpolator())
                    .withEndAction(() -> spBounce(gen, step + 1, dist, shortText, avail)).start();
        }, 800);
    }

    /** UI thread. Needs the notification-listener grant (build.ps1 sets it); without it the chip just stays hidden. */
    private void updateSpotify() {
        if (demo) { demoSpotify(); return; }
        try {
            android.media.session.MediaSessionManager msm =
                    (android.media.session.MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            android.media.session.MediaController found = null;
            for (android.media.session.MediaController mc : msm.getActiveSessions(new android.content.ComponentName(this, MediaListener.class)))
                if (SPOTIFY.equals(mc.getPackageName())) { found = mc; break; }
            if (found == null) { spNow = null; spPlaying = false; spBox.setVisibility(View.GONE); return; }
            android.media.MediaMetadata md = found.getMetadata();
            android.media.session.PlaybackState ps = found.getPlaybackState();
            boolean playing = ps != null && ps.getState() == android.media.session.PlaybackState.STATE_PLAYING;
            String t = md == null ? null : md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE);
            String a = md == null ? null : md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST);
            long durMs = md == null ? 0 : md.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION);
            if (t == null || t.isEmpty()) { spNow = null; spPlaying = false; spBox.setVisibility(View.GONE); return; }
            spNow = a == null || a.isEmpty() ? t : t + " · " + a;
            Bitmap art = md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART);
            if (art == null) art = md.getBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (art != spArtBmp) {
                spArtBmp = art;
                if (art != null) spArt.setImageBitmap(art);
                spArt.setVisibility(art != null ? View.VISIBLE : View.GONE);
            }
            fitSpotifyText(t, a == null ? "" : a, durMs);
            spTimeOk = ps != null && (ps.getState() == android.media.session.PlaybackState.STATE_PLAYING || ps.getState() == android.media.session.PlaybackState.STATE_PAUSED);
            long now = SystemClock.elapsedRealtime();
            long psPos = ps == null ? 0 : ps.getPosition();
            long psUpd = ps == null ? 0 : ps.getLastPositionUpdateTime();
            if (!spNow.equals(spTrackKey) || playing != spPlaying || psPos != spLastPsPos || psUpd != spLastPsUpd) {
                float sp = ps == null || ps.getPlaybackSpeed() <= 0 ? 1f : ps.getPlaybackSpeed();   // some players report playing with speed 0
                spAnchorPos = playing && psUpd > 0 && psUpd <= now ? psPos + (long) ((now - psUpd) * sp) : psPos;
                spAnchorAt = now;
            }
            spLastPsPos = psPos; spLastPsUpd = psUpd; spTrackKey = spNow; spPlaying = playing;
            spDurMs = durMs;
            spBox.setVisibility(View.VISIBLE);
            handler.removeCallbacks(spTick);
            spTick.run();
        } catch (SecurityException e) {
            spBox.setVisibility(View.GONE);
        } catch (RuntimeException ignored) { }
    }

    // ---------------------------------------------------------------- demo build (build.ps1 -Demo): fake data for screenshots, nothing real
    private void demoSpotify() {
        String t = "Night Drive", a = "Neon Harbor";
        long dur = 215000;
        if (spArtBmp == null) {
            Bitmap bm = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new android.graphics.LinearGradient(0, 0, 96, 96, 0xFF7B3FE4, 0xFF1ED6C0, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, 0, 96, 96, p);
            p.setShader(null); p.setColor(0x55FFFFFF); c.drawCircle(48, 48, 26, p);
            spArtBmp = bm; spArt.setImageBitmap(bm); spArt.setVisibility(View.VISIBLE);
        }
        spNow = t + " \u00b7 " + a;
        fitSpotifyText(t, a, dur);
        if (!spNow.equals(spTrackKey)) { spAnchorPos = 52000; spAnchorAt = SystemClock.elapsedRealtime(); }
        spTrackKey = spNow; spPlaying = true; spTimeOk = true; spDurMs = dur;
        spBox.setVisibility(View.VISIBLE);
        handler.removeCallbacks(spTick);
        spTick.run();
    }

    private static String demoAgo(long minutesAgo) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'.000Z'", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(System.currentTimeMillis() - minutesAgo * 60000L));
    }

    private static org.json.JSONObject demoTorrent(String id, String name, String status, int progress, long bytes, long speed, int seeders, long agoMin) throws org.json.JSONException {
        org.json.JSONObject o = new org.json.JSONObject();
        o.put("id", id); o.put("filename", name); o.put("status", status); o.put("progress", progress);
        o.put("bytes", bytes); o.put("speed", speed); o.put("seeders", seeders); o.put("added", demoAgo(agoMin));
        return o;
    }

    /** The Blender Foundation's open movies (CC-BY): a safe stand-in for a real download list. */
    private String demoTorrentsJson() {
        try {
            org.json.JSONArray a = new org.json.JSONArray();
            long gb = 1L << 30;
            a.put(demoTorrent("DEMO1", "Tears.of.Steel.2012.2160p.HEVC.HDR.mkv", "downloading", 63, 7 * gb, 7_800_000L, 212, 6));
            a.put(demoTorrent("DEMO2", "Sintel.2010.2160p.HEVC.10bit.mkv", "downloaded", 100, 9 * gb, 0, 0, 95));
            a.put(demoTorrent("DEMO3", "Blender Open Movies (CC-BY collection)", "downloaded", 100, 31 * gb, 0, 0, 1500));
            a.put(demoTorrent("DEMO4", "Elephants.Dream.2006.1080p.BluRay.x264.mkv", "downloading", 8, 2 * gb, 0, 0, 40));
            a.put(demoTorrent("DEMO5", "Cosmos.Laundromat.2015.1080p.WEB.mkv", "queued", 0, 3 * gb, 0, 0, 3));
            a.put(demoTorrent("DEMO6", "Big.Buck.Bunny.2008.1080p.HEVC.mkv", "downloaded", 100, 1 * gb, 0, 0, 4300));
            a.put(demoTorrent("DEMO7", "Spring.2019.2160p.HDR.mkv", "downloaded", 100, 4 * gb, 0, 0, 7200));
            a.put(demoTorrent("DEMO8", "Agent.327.Operation.Barbershop.2017.mkv", "magnet_error", 0, 0, 0, 0, 12000));
            return a.toString();
        } catch (org.json.JSONException e) { return "[]"; }
    }

    private String demoInfoJson(String id) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            org.json.JSONArray files = new org.json.JSONArray(), links = new org.json.JSONArray();
            String[] names = "DEMO3".equals(id)
                    ? new String[]{"Big.Buck.Bunny.2008.1080p.mkv", "Elephants.Dream.2006.1080p.mkv", "Sintel.2010.1080p.mkv", "Tears.of.Steel.2012.1080p.mkv", "Cosmos.Laundromat.2015.1080p.mkv", "Spring.2019.1080p.mkv"}
                    : new String[]{"movie.mkv"};
            for (int i = 0; i < names.length; i++) {
                org.json.JSONObject f = new org.json.JSONObject();
                f.put("id", i + 1); f.put("path", "/" + names[i]); f.put("bytes", 900L << 20); f.put("selected", 1);
                files.put(f); links.put("https://example.invalid/demo" + i);
            }
            o.put("files", files); o.put("links", links);
            return o.toString();
        } catch (org.json.JSONException e) { return null; }
    }
    /** Three bouncing bars; animates itself only while playing and visible. */
    static final class EqDrawable extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean playing;
        private float phase;
        private final Runnable step = new Runnable() {
            @Override public void run() {
                phase += 0.55f;
                invalidateSelf();
                if (playing) scheduleSelf(this, SystemClock.uptimeMillis() + 110);
            }
        };
        EqDrawable() { p.setColor(0xFF30D158); }
        void setPlaying(boolean on) {
            if (on == playing) return;
            playing = on;
            if (on) scheduleSelf(step, SystemClock.uptimeMillis() + 110); else { unscheduleSelf(step); invalidateSelf(); }
        }
        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width() / 5f;
            for (int i = 0; i < 3; i++) {
                float f = playing ? 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(phase * (1f + i * 0.45f) + i * 1.7f)) : 0.4f;
                float h = b.height() * f;
                c.drawRoundRect(b.left + i * 2 * w, b.bottom - h, b.left + i * 2 * w + w, b.bottom, w / 2, w / 2, p);
            }
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private TextView pill(String label, int iconType) {
        TextView p = text(13, "sans-serif-medium", 0xF2FFFFFF);
        p.setText(label);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(14), 0, dp(16), 0);
        final IconDrawable ic = new IconDrawable(iconType, 3f);
        ic.setBounds(0, 0, dp(18), dp(18));
        ic.setColorInt(0xF2FFFFFF);
        p.setCompoundDrawables(ic, null, null, null);
        p.setCompoundDrawablePadding(dp(8));
        p.setFocusable(true);
        p.setId(View.generateViewId());
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(15));
        bg.setColor(0x66000000);
        bg.setStroke(dp(1), 0x33FFFFFF);
        p.setBackground(bg);
        p.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0xF2FFFFFF : 0x66000000);
            ((TextView) v).setTextColor(has ? 0xFF111111 : 0xF2FFFFFF);
            ic.setColorInt(has ? 0xFF111111 : 0xF2FFFFFF);
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                    .setInterpolator(new OvershootInterpolator(2f)).setDuration(220).start();
            if (has) { lastFocusedId = v.getId(); scroll.smoothScrollTo(0, 0); fadeGlow(1f); hideDetail(); }
        });
        return p;
    }

    // ---------------------------------------------------------------- apps

    private void buildApps() {
        PackageManager pm = getPackageManager();
        android.content.pm.ChangedPackages changed = pm.getChangedPackages(packageSeq);
        if (changed != null) packageSeq = changed.getSequenceNumber();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        Map<String, App> byPkg = new HashMap<>();
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (hidden.contains(ai.packageName) || byPkg.containsKey(ai.packageName)) continue;
            App a = new App();
            a.pkg = ai.packageName;
            a.label = String.valueOf(ri.loadLabel(pm));
            a.component = new ComponentName(ai.packageName, ai.name);
            Drawable banner = ai.loadBanner(pm);
            if (banner == null) banner = ai.applicationInfo.loadBanner(pm);
            a.isBanner = banner != null;
            a.art = banner != null ? banner : ri.loadIcon(pm);
            a.color = sampleColor(a.pkg, a.art);
            byPkg.put(a.pkg, a);
        }

        // Nothing changed (package events fire constantly for background updates): leave the views, and focus, alone.
        StringBuilder sigB = new StringBuilder();
        List<String> sigKeys = new ArrayList<>();
        for (App a : byPkg.values()) sigKeys.add(a.pkg + "|" + a.label + "|" + a.isBanner);
        Collections.sort(sigKeys);
        for (String s : sigKeys) sigB.append(s).append(';');
        sigB.append("#").append(String.join(",", dockOrder()));
        String sig = sigB.toString();
        if (sig.equals(appsSig) && !dockCards.isEmpty()) return;
        appsSig = sig;

        List<App> dock = new ArrayList<>();
        for (String p : dockOrder()) if (byPkg.containsKey(p)) dock.add(byPkg.remove(p));
        List<App> rest = new ArrayList<>(byPkg.values());
        Collections.sort(rest, (x, y) -> x.label.compareToIgnoreCase(y.label));

        // Rebuilding the tiles destroys the focused one; remember which app it was (and whether focus was on a tile at all).
        View cf = getCurrentFocus();
        final String keepPkg = cf != null && cf.getTag() instanceof App ? ((App) cf.getTag()).pkg : null;
        final boolean focusOnChip = cf != null && keepPkg == null;
        dockRow.removeAllViews();
        grid.removeAllViews();
        dockCards.clear();
        gridCards.clear();

        for (int i = 0; i < dock.size(); i++) {
            View tile = tile(dock.get(i), true);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
            p.setMargins(i == 0 ? 0 : dp(10), 0, i == dock.size() - 1 ? 0 : dp(10), 0);
            dockRow.addView(tile, p);
        }

        LinearLayout row = null;
        for (int i = 0; i < rest.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                grid.addView(row, llp(-1, -2, 0, 0, 0, dp(26)));
            }
            View tile = tile(rest.get(i), false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
            p.setMargins(i % cols == 0 ? 0 : dp(10), 0, i % cols == cols - 1 ? 0 : dp(10), 0);
            row.addView(tile, p);
        }
        // Pad the last row so tiles keep their width.
        if (row != null) for (int i = rest.size() % cols; i != 0 && i < cols; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 1, 1f);
            p.setMargins(dp(10), 0, i == cols - 1 ? 0 : dp(10), 0);
            row.addView(new View(this), p);
        }
        appsLabel.setVisibility(rest.isEmpty() ? View.GONE : View.VISIBLE);
        wireFocus();

        if (!dock.isEmpty()) { title.setText(dock.get(0).label); animateGlow(dock.get(0).color); }
        if (focusOnChip) return;   // a chip owns focus and is not rebuilt: leave it alone
        View keep = null;
        if (keepPkg != null) {
            for (View v : dockCards) if (v.getTag() instanceof App && keepPkg.equals(((App) v.getTag()).pkg)) keep = v;
            for (View v : gridCards) if (keep == null && v.getTag() instanceof App && keepPkg.equals(((App) v.getTag()).pkg)) keep = v;
        }
        if (keep == null && !dockCards.isEmpty()) keep = dockCards.get(0);
        if (keep != null) keep.requestFocus();
    }

    /** A 16:9 card with the app's banner; the name shows under it while focused. */
    private View tile(App app, boolean inDock) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);

        FrameLayout card = new AspectFrame(this);
        card.setId(View.generateViewId());
        card.setFocusable(true);
        card.setClickable(true);
        card.setTag(app);
        card.setClipToOutline(true);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
            }
        });
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(app.isBanner ? 0xFF1C1C1E : darken(app.color, 0.45f));
        card.setBackground(bg);

        ImageView img = new ImageView(this);
        img.setImageDrawable(app.art);
        if (app.isBanner) {
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-1, -1);   // art runs edge to edge
            ip.setMargins(0, 0, 0, 0);
            card.addView(img, ip);
        } else {
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(img, new FrameLayout.LayoutParams(-1, -1));
            img.setPadding(dp(22), dp(14), dp(22), dp(14));
        }

        // Focus ring and sheen, drawn above the art.
        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(dp(10));
        ring.setOrientation(GradientDrawable.Orientation.TL_BR);
        ring.setColors(new int[]{0x26FFFFFF, 0x00FFFFFF, 0x00FFFFFF});
        View shine = new View(this);
        shine.setBackground(ring);
        shine.setAlpha(0f);
        card.addView(shine, new FrameLayout.LayoutParams(-1, -1));
        // Primary-colour lining: grows when the tile is selected, shrinks when it is left.
        final RingView lining = LINING ? new RingView(this, app.color, dp(10)) : null;
        if (lining != null) card.addView(lining, new FrameLayout.LayoutParams(-1, -1));
        card.setOutlineSpotShadowColor(0x66000000);      // neutral and faint: no colour bleed around the tile
        card.setOutlineAmbientShadowColor(0x00000000);

        box.addView(card, new LinearLayout.LayoutParams(-1, -2));

        TextView label = text(11, "sans-serif-medium", Color.WHITE);
        label.setText(app.label);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setAlpha(0f);
        if (!inDock) box.addView(label, llp(-1, -2, 0, dp(10), 0, 0));

        card.setOnClickListener(v -> launch(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)));
        card.setLongClickable(true);
        card.setOnLongClickListener(v -> { startMove(app, v); return true; });
        card.setOnFocusChangeListener((v, has) -> {
            float s = has ? (inDock ? 1.12f : 1.1f) : 1f;
            v.animate().scaleX(s).scaleY(s).translationZ(has ? dp(5) : 0)
                    .setInterpolator(has ? new OvershootInterpolator(1.8f) : new DecelerateInterpolator())
                    .setDuration(has ? 320 : 200).start();
            shine.animate().alpha(has ? 1f : 0f).setDuration(160).start();
            if (lining != null) lining.animateTo(has ? dp(4) : 0, has ? 300 : 200);
            label.animate().alpha(has ? 1f : 0f).translationY(has ? dp(4) : 0).setDuration(200).start();
            if (!has) { hideDetail(); return; }
            lastFocusedId = v.getId();
            if (inDock) {
                lastDockId = v.getId();
                title.setText(app.label);
                title.animate().alpha(1f).setDuration(200).start();
                animateGlow(app.color);
                fadeGlow(1f);
                scroll.smoothScrollTo(0, 0);
                // scheduleDetail(app);   // detail card off for now
            } else {
                hideDetail();
                fadeGlow(0.35f);
                title.animate().alpha(0f).setDuration(200).start();
                scrollToRow(box);
            }
        });

        (inDock ? dockCards : gridCards).add(card);
        return box;
    }

    /** Explicit D-pad targets: one row per press, ends of rows and of the top bar don't wrap. */
    private void wireFocus() {
        int d = dockCards.size(), g = gridCards.size();
        for (int i = 0; i < pills.size(); i++) {
            View p = pills.get(i);
            p.setNextFocusLeftId(i == 0 ? p.getId() : pills.get(i - 1).getId());
            p.setNextFocusRightId(i == pills.size() - 1 ? p.getId() : pills.get(i + 1).getId());
            p.setNextFocusUpId(p.getId());
            p.setNextFocusDownId(d > 0 ? dockCards.get(Math.min(d - 1, d / 2)).getId() : p.getId());
        }
        int topId = inputsPill.getId();
        for (int i = 0; i < d; i++) {
            View c = dockCards.get(i);
            c.setNextFocusUpId(topId);
            c.setNextFocusLeftId(i == 0 ? c.getId() : dockCards.get(i - 1).getId());
            c.setNextFocusRightId(i == d - 1 ? c.getId() : dockCards.get(i + 1).getId());
            c.setNextFocusDownId(g > 0 ? gridCards.get(Math.min(i, g - 1)).getId() : c.getId());
        }
        int lastRow = (g - 1) / cols;
        for (int j = 0; j < g; j++) {
            View c = gridCards.get(j);
            int r = j / cols, col = j % cols;
            c.setNextFocusUpId(r == 0
                    ? (d > 0 ? dockCards.get(Math.min(col, d - 1)).getId() : topId)
                    : gridCards.get(j - cols).getId());
            c.setNextFocusDownId(j + cols < g ? gridCards.get(j + cols).getId()
                    : r < lastRow ? gridCards.get(g - 1).getId() : c.getId());
            c.setNextFocusLeftId(col == 0 ? c.getId() : gridCards.get(j - 1).getId());
            c.setNextFocusRightId(col == cols - 1 || j == g - 1 ? c.getId() : gridCards.get(j + 1).getId());
        }
    }

    private void scrollToRow(View tileBox) {
        View row = (View) tileBox.getParent();
        int y = grid.getTop() + row.getTop();
        int screenH = getResources().getDisplayMetrics().heightPixels;
        // First grid row: slide the dock band up to the top edge; later rows centre on screen.
        View band = (View) dockRow.getParent();
        int target = grid.indexOfChild(row) == 0
                ? hero.getTop() + band.getTop() + dockRow.getTop() - dp(22)
                : y - (int) (screenH * 0.42f);
        int max = Math.max(0, content.getHeight() - scroll.getHeight());
        scroll.smoothScrollTo(0, Math.max(0, Math.min(target, max)));
    }

    // ---------------------------------------------------------------- inputs

    private void showInputs(View anchor) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0xFA2A2A2E);
        bg.setStroke(dp(1), 0x26FFFFFF);
        list.setBackground(bg);

        PopupWindow pw = new PopupWindow(list, dp(200), -2, true);
        List<TextView> rows = new ArrayList<>();

        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        List<TvInputInfo> inputs = new ArrayList<>();
        if (tim != null && !demo) for (TvInputInfo t : tim.getTvInputList()) {
            if (t.isPassthroughInput() && !t.isHidden(this)) inputs.add(t);
        }
        Collections.sort(inputs, (x, y) -> inputLabel(x).compareToIgnoreCase(inputLabel(y)));
        if (demo) for (String lbl : new String[]{"HDMI 1", "HDMI 2 \u00b7 Game console", "HDMI 3"}) rows.add(inputRow(lbl, () -> { }));
        for (TvInputInfo t : inputs) {
            rows.add(inputRow(inputLabel(t), () -> {
                Intent i = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(t.getId()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (!launch(i)) openPackage(inputPickerPkg);
            }));
        }
        if (isInstalled(liveTvPkg)) rows.add(inputRow("Live TV", () -> openPackage(liveTvPkg)));
        if (inputs.isEmpty() && !demo && isInstalled(inputPickerPkg)) rows.add(inputRow("All sources…", () -> openPackage(inputPickerPkg)));

        if (rows.isEmpty()) rows.add(inputRow("Settings", () -> launch(new Intent(Settings.ACTION_SETTINGS))));
        for (TextView r : rows) {
            r.setOnClickListener(v -> { pw.dismiss(); ((Runnable) v.getTag()).run(); });
            list.addView(r, new LinearLayout.LayoutParams(-1, dp(36)));
        }
        for (int i = 0; i < rows.size(); i++) {
            TextView r = rows.get(i);
            r.setNextFocusUpId(rows.get(Math.max(0, i - 1)).getId());
            r.setNextFocusDownId(rows.get(Math.min(rows.size() - 1, i + 1)).getId());
            r.setNextFocusLeftId(r.getId());
            r.setNextFocusRightId(r.getId());
        }
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(16));
        pw.setOnDismissListener(() -> { inputsPopup = null; anchor.requestFocus(); });
        inputsPopup = pw;
        pw.showAsDropDown(anchor, 0, dp(8), Gravity.START);
        rows.get(0).requestFocus();
    }

    // ---------------------------------------------------------------- Real-Debrid card

    private String readRdToken() {
        java.io.File f = new java.io.File(getExternalFilesDir(null), "rd_token.txt");
        if (!f.exists()) return null;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) { return r.readLine().trim(); } catch (Exception e) { return null; }
    }

    /** GET on the io thread. Returns the body (or null); code[0] = HTTP status (0 = no connection), ms[0] = time to the response headers. */
    private String httpReq(String url, String token, String postBody, int[] code, long[] ms) {
        java.net.HttpURLConnection c = null;
        long t0 = System.nanoTime();
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(10000);
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (postBody != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (java.io.OutputStream o = c.getOutputStream()) { o.write(postBody.getBytes("UTF-8")); }
            }
            code[0] = c.getResponseCode();
            ms[0] = (System.nanoTime() - t0) / 1000000;
            if (code[0] != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                String l; while ((l = r.readLine()) != null) sb.append(l);
            }
            return sb.toString();
        } catch (Exception e) {
            code[0] = 0; ms[0] = (System.nanoTime() - t0) / 1000000;
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String fmtSize(long b) {
        if (b >= 1L << 30) return String.format(Locale.US, "%.1f GB", b / (double) (1L << 30));
        return String.format(Locale.US, "%d MB", Math.max(1, b >> 20));
    }

    private static String agoText(String iso) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            long m = (System.currentTimeMillis() - f.parse(iso.substring(0, 19)).getTime()) / 60000;
            if (m < 1) return "now";
            if (m < 60) return m + " min ago";
            if (m < 1440) return m / 60 + " h ago";
            return m / 1440 + " d ago";
        } catch (Exception e) { return ""; }
    }

    private static int latencyColor(int code, long ms) {
        return code != 200 ? 0xFFFF453A : ms < 800 ? 0xFF30D158 : ms < 2000 ? 0xFFFFB340 : 0xFFFF453A;
    }

    /** One line per download: name, then state. Stalled = still "downloading" but no speed or no seeds. */
    private View downloadRow(org.json.JSONObject t) {
        String status = t.optString("status");
        int prog = t.optInt("progress", 0);
        long speed = t.optLong("speed", 0);
        int seeds = t.optInt("seeders", 0);
        String right; int col;
        switch (status) {
            case "downloaded": right = "Done · " + fmtSize(t.optLong("bytes")); col = 0xFF30D158; break;
            case "downloading":
                if (speed <= 0 || seeds <= 0) { right = prog + "% · stalled" + (seeds <= 0 ? " · no seeds" : ""); col = 0xFFFF453A; }
                else { right = prog + "% · " + fmtSize(speed) + "/s · " + seeds + " seeds"; col = 0xFFFFB340; }
                break;
            case "queued": right = "Queued"; col = 0xFFFFB340; break;
            case "magnet_conversion": right = "Fetching magnet…"; col = 0xFFFFB340; break;
            case "waiting_files_selection": right = "Waiting for file choice"; col = 0xFFFFB340; break;
            case "compressing": case "uploading": right = prog + "% · " + status; col = 0xFFFFB340; break;
            case "magnet_error": case "error": case "dead": case "virus": right = "Failed · " + status.replace('_', ' '); col = 0xFFFF453A; break;
            default: right = status; col = 0xFF8E8E93;
        }
        String ago = agoText(t.optString("added"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(5), dp(14), dp(5));
        TextView n = text(12, "sans-serif-medium", Color.WHITE);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setText(t.optString("filename", "?"));
        TextView s = text(12, "sans-serif-medium", col);
        s.setGravity(Gravity.END);
        s.setText(right + (ago.isEmpty() ? "" : "  ·  " + ago));
        s.setSingleLine(true);
        row.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(s, llp(-2, -2, dp(12), 0, 0, 0));
        if ("downloaded".equals(status) && !t.optString("id").isEmpty()) {   // OK = choose a file and play it
            final String id = t.optString("id"), nm = t.optString("filename", "?");
            row.setId(View.generateViewId());
            row.setFocusable(true);
            final GradientDrawable fbg = new GradientDrawable();
            fbg.setCornerRadius(dp(10));
            fbg.setColor(Color.TRANSPARENT);
            row.setBackground(fbg);
            row.setOnFocusChangeListener((v, has) -> {
                fbg.setColor(has ? 0xF2FFFFFF : Color.TRANSPARENT);
                n.setTextColor(has ? 0xFF111111 : Color.WHITE);
            });
            row.setOnClickListener(v -> { if (inputsPopup != null) inputsPopup.dismiss(); handler.post(() -> showRdFiles(id, nm)); });
        }
        return row;
    }

    /** Opens from the RD chip: account, RD API and Stremio-addon response times, and the latest downloads. */
    private void showRealDebrid(View anchor) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), dp(10), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0xFA2A2A2E);
        bg.setStroke(dp(1), 0x26FFFFFF);
        list.setBackground(bg);

        TextView title = text(10, "sans-serif-medium", 0x99FFFFFF);
        title.setText("REAL-DEBRID");
        title.setLetterSpacing(0.22f);
        title.setPadding(dp(14), 0, dp(14), dp(4));
        list.addView(title);

        infoRows.clear();
        final TextView vAcct = infoRow("Account", rdText.replace("RD · ", ""));
        final TextView vApi = infoRow("Real-Debrid API", "…");
        final TextView vAddon = infoRow("Stremio addon", "…");
        for (LinearLayout r : infoRows) list.addView(r, new LinearLayout.LayoutParams(-1, -2));

        TextView sub = text(10, "sans-serif-medium", 0x99FFFFFF);
        sub.setText("LAST DOWNLOADS");
        sub.setLetterSpacing(0.22f);
        sub.setPadding(dp(14), dp(10), dp(14), dp(2));
        list.addView(sub);
        final LinearLayout dl = new LinearLayout(this);
        dl.setOrientation(LinearLayout.VERTICAL);
        TextView loading = text(12, "sans-serif", 0x99FFFFFF);
        loading.setText("Loading…");
        loading.setPadding(dp(14), dp(5), dp(14), dp(5));
        dl.addView(loading);
        list.addView(dl, new LinearLayout.LayoutParams(-1, -2));

        final PopupWindow pw = new PopupWindow(list, dp(640), -2, true);
        TextView refresh = inputRow("Refresh", () -> { pw.dismiss(); handler.post(() -> showRealDebrid(rdChip)); });
        refresh.setOnClickListener(v -> { pw.dismiss(); ((Runnable) v.getTag()).run(); });
        refresh.setNextFocusUpId(refresh.getId());
        refresh.setNextFocusDownId(refresh.getId());
        list.addView(refresh, llp(-1, dp(36), 0, dp(6), 0, 0));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(16));
        pw.setOnDismissListener(() -> { inputsPopup = null; anchor.requestFocus(); });
        inputsPopup = pw;
        pw.showAsDropDown(anchor, 0, dp(8), Gravity.START);
        refresh.requestFocus();

        final String token = readRdToken();
        try {
            io.execute(() -> {   // Real-Debrid: account is already in rdText; time the API and read the torrent list
                if (token == null && !demo) { runOnUiThread(() -> { vApi.setText("add token"); dl.removeAllViews(); TextView t = text(12, "sans-serif", 0x99FFFFFF); t.setText("Run tools\\set-rd-token.ps1 on the PC."); t.setPadding(dp(14), dp(5), dp(14), dp(5)); dl.addView(t); }); return; }
                int[] code = new int[1]; long[] ms = new long[1];
                String body = demo ? demoTorrentsJson() : httpGet("https://api.real-debrid.com/rest/1.0/torrents?limit=8", token, code, ms);
                if (demo) { code[0] = 200; ms[0] = 184; }
                final int c = code[0]; final long m = ms[0];
                final String res = c == 200 ? m + " ms" : c == 0 ? "no connection" : c == 401 || c == 403 ? "bad token" : "error " + c + (c >= 500 ? " (RD down?)" : "");
                final List<View> rows = new ArrayList<>();
                String note = null;
                if (body != null) try {
                    org.json.JSONArray a = new org.json.JSONArray(body);
                    for (int i = 0; i < a.length(); i++) rows.add(downloadRow(a.getJSONObject(i)));
                    if (rows.isEmpty()) note = "No downloads yet.";
                } catch (Exception e) { note = "Could not read the list."; }
                else note = c == 0 ? "Real-Debrid is not reachable from the TV." : "Real-Debrid answered " + c + ".";
                final String fn = note;
                runOnUiThread(() -> {
                    if (isDestroyed() || inputsPopup != pw) return;
                    vApi.setText(res); vApi.setTextColor(latencyColor(c, m));
                    dl.removeAllViews();
                    for (View r : rows) dl.addView(r, new LinearLayout.LayoutParams(-1, -2));
                    for (View r : rows) if (r.isFocusable()) { if (refresh.hasFocus()) r.requestFocus(); break; }
                    if (fn != null) { TextView t = text(12, "sans-serif", 0x99FFFFFF); t.setText(fn); t.setPadding(dp(14), dp(5), dp(14), dp(5)); dl.addView(t); }
                });
            });
            io.execute(() -> {   // Stremio's usual stream source: the Torrentio addon manifest (tiny file), timed
                int[] code = new int[1]; long[] ms = new long[1];
                if (demo) { code[0] = 200; ms[0] = 212; } else httpGet("https://torrentio.strem.fun/manifest.json", null, code, ms);
                final int c = code[0]; final long m = ms[0];
                runOnUiThread(() -> {
                    if (isDestroyed() || inputsPopup != pw) return;
                    vAddon.setText(c == 200 ? m + " ms" : c == 0 ? "no connection" : "error " + c);
                    vAddon.setTextColor(latencyColor(c, m));
                });
            });
        } catch (RuntimeException ignored) { vApi.setText("–"); vAddon.setText("–"); }
    }

    private String httpGet(String url, String token, int[] code, long[] ms) { return httpReq(url, token, null, code, ms); }

    /** Direct play from the card: pick a file of a finished download, have Real-Debrid unrestrict it, open the stream in a player. */
    private View fileRow(String name, String info, int infoColor, final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(5), dp(14), dp(5));
        final TextView n = text(12, "sans-serif-medium", Color.WHITE);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setText(name);
        final TextView s = text(12, "sans-serif-medium", infoColor);
        s.setText(info);
        s.setSingleLine(true);
        row.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(s, llp(-2, -2, dp(12), 0, 0, 0));
        row.setId(View.generateViewId());
        row.setFocusable(true);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(Color.TRANSPARENT);
        row.setBackground(bg);
        row.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0xF2FFFFFF : Color.TRANSPARENT);
            n.setTextColor(has ? 0xFF111111 : Color.WHITE);
            s.setTextColor(has ? 0xFF555555 : infoColor);
        });
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private static boolean isVideoName(String p) {
        String l = p.toLowerCase(Locale.US);
        for (String e : new String[]{".mkv", ".mp4", ".avi", ".mov", ".m4v", ".ts", ".m2ts", ".wmv", ".webm", ".mpg", ".mpeg"}) if (l.endsWith(e)) return true;
        return false;
    }

    /** Files of one finished download. A single video starts playing straight away. */
    private void showRdFiles(final String id, final String name) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), dp(10), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0xFA2A2A2E);
        bg.setStroke(dp(1), 0x26FFFFFF);
        list.setBackground(bg);

        TextView title = text(10, "sans-serif-medium", 0x99FFFFFF);
        title.setText("PLAY FROM REAL-DEBRID");
        title.setLetterSpacing(0.22f);
        title.setPadding(dp(14), 0, dp(14), dp(2));
        list.addView(title);
        TextView sub = text(12, "sans-serif-medium", Color.WHITE);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setText(name);
        sub.setPadding(dp(14), 0, dp(14), dp(6));
        list.addView(sub);

        final PopupWindow pw = new PopupWindow(list, dp(640), -2, true);
        TextView back = inputRow("\u2190  Downloads", () -> { pw.dismiss(); handler.post(() -> showRealDebrid(rdChip)); });
        back.setOnClickListener(v -> { pw.dismiss(); ((Runnable) v.getTag()).run(); });
        list.addView(back, new LinearLayout.LayoutParams(-1, dp(36)));
        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        final LinearLayout fl = new LinearLayout(this);
        fl.setOrientation(LinearLayout.VERTICAL);
        TextView loading = text(12, "sans-serif", 0x99FFFFFF);
        loading.setText("Loading\u2026");
        loading.setPadding(dp(14), dp(5), dp(14), dp(5));
        fl.addView(loading);
        sv.addView(fl, new FrameLayout.LayoutParams(-1, -2));
        list.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        back.setNextFocusUpId(back.getId());

        pw.setOutsideTouchable(true);
        pw.setElevation(dp(16));
        pw.setOnDismissListener(() -> { inputsPopup = null; rdChip.requestFocus(); });
        inputsPopup = pw;
        pw.showAsDropDown(rdChip, 0, dp(8), Gravity.START);
        back.requestFocus();

        final String token = readRdToken();
        try {
            io.execute(() -> {
                int[] code = new int[1]; long[] ms = new long[1];
                String body = demo ? demoInfoJson(id) : token == null ? null : httpGet("https://api.real-debrid.com/rest/1.0/torrents/info/" + id, token, code, ms);
                final List<String[]> ents = new ArrayList<>();   // {path, bytes, link}
                String err = null;
                if (body != null) try {
                    org.json.JSONObject j = new org.json.JSONObject(body);
                    org.json.JSONArray files = j.optJSONArray("files"), links = j.optJSONArray("links");
                    int k = 0;
                    List<String[]> all = new ArrayList<>();
                    for (int i = 0; files != null && i < files.length(); i++) {
                        org.json.JSONObject f = files.getJSONObject(i);
                        if (f.optInt("selected") != 1) continue;
                        if (links != null && k < links.length()) all.add(new String[]{f.optString("path"), String.valueOf(f.optLong("bytes")), links.getString(k)});
                        k++;
                    }
                    for (String[] e : all) if (isVideoName(e[0])) ents.add(e);
                    Collections.sort(ents, (a, b) -> a[0].compareToIgnoreCase(b[0]));
                    if (ents.size() > 300) while (ents.size() > 300) ents.remove(ents.size() - 1);
                    if (ents.isEmpty()) err = "No video files in this download.";
                } catch (Exception e) { err = "Could not read the file list."; }
                else err = token == null ? "No token on the TV." : code[0] == 0 ? "Real-Debrid is not reachable." : "Real-Debrid answered " + code[0] + ".";
                final String fe = err;
                runOnUiThread(() -> {
                    if (isDestroyed() || inputsPopup != pw) return;
                    fl.removeAllViews();
                    if (fe != null) { TextView t = text(12, "sans-serif", 0x99FFFFFF); t.setText(fe); t.setPadding(dp(14), dp(5), dp(14), dp(5)); fl.addView(t); return; }
                    if (ents.size() == 1) {   // one video: no choice to make
                        pw.dismiss();
                        playRdLink(ents.get(0)[2], ents.get(0)[0].substring(ents.get(0)[0].lastIndexOf('/') + 1));
                        return;
                    }
                    View first = null;
                    for (String[] e : ents) {
                        final String base = e[0].substring(e[0].lastIndexOf('/') + 1), link = e[2];
                        View r = fileRow(base, fmtSize(Long.parseLong(e[1])), 0x99FFFFFF, () -> { pw.dismiss(); playRdLink(link, base); });
                        fl.addView(r, new LinearLayout.LayoutParams(-1, -2));
                        if (first == null) first = r;
                    }
                    sv.getLayoutParams().height = Math.min(ents.size() * dp(34), dp(340));
                    sv.requestLayout();
                    if (first != null) first.requestFocus();
                });
            });
        } catch (RuntimeException ignored) { }
    }

    /** Unrestrict a Real-Debrid link (gives a time-limited direct URL), then hand it to a player. */
    private void playRdLink(final String link, final String title) {
        if (demo) { android.widget.Toast.makeText(this, "Demo build: playback is disabled", android.widget.Toast.LENGTH_SHORT).show(); return; }
        android.widget.Toast.makeText(this, "Starting \u201c" + title + "\u201d\u2026", android.widget.Toast.LENGTH_SHORT).show();
        final String token = readRdToken();
        try {
            io.execute(() -> {
                int[] code = new int[1]; long[] ms = new long[1];
                String url = null, fn = title;
                String body = null;
                try { body = token == null ? null : httpReq("https://api.real-debrid.com/rest/1.0/unrestrict/link", token, "link=" + java.net.URLEncoder.encode(link, "UTF-8"), code, ms); } catch (Exception ignored) { }
                if (body != null) try {
                    org.json.JSONObject j = new org.json.JSONObject(body);
                    url = j.optString("download", null);
                    fn = j.optString("filename", title);
                } catch (Exception ignored) { }
                final String fu = url, ft = fn; final int c = code[0];
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (fu == null || fu.isEmpty()) android.widget.Toast.makeText(this, c == 0 ? "Real-Debrid is not reachable" : "Real-Debrid refused the link (" + c + ")", android.widget.Toast.LENGTH_LONG).show();
                    else openInPlayer(fu, ft);
                });
            });
        } catch (RuntimeException ignored) { }
    }

    /** Just Player first (hardware decoding, HDR), VLC as the backup. */
    private void openInPlayer(String url, String title) {
        for (String p : new String[]{"com.brouken.player", "org.videolan.vlc"}) {
            if (!isInstalled(p)) continue;
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(url), "video/*").setPackage(p).putExtra("title", title);
            if (launch(i)) return;
        }
        android.widget.Toast.makeText(this, "Install Just Player or VLC to play from here", android.widget.Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- network card

    private TextView infoRow(String key, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView k = text(11, "sans-serif", 0x99FFFFFF);
        k.setText(key);
        TextView v = text(12, "sans-serif-medium", Color.WHITE);
        v.setText(value);
        v.setGravity(Gravity.END);
        row.addView(k, new LinearLayout.LayoutParams(dp(110), -2));
        row.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setPadding(dp(14), dp(5), dp(14), dp(5));
        // Return the value view through a tag so the caller can update it later (LAN ping).
        row.setTag(v);
        infoRows.add(row);
        return v;
    }

    private final List<LinearLayout> infoRows = new ArrayList<>();

    /** Quick network glance: opens from the Wi-Fi pill; the full Wi-Fi settings page is one deliberate row below. */
    private void showNetwork(View anchor) {
        infoRows.clear();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), dp(10), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0xFA2A2A2E);
        bg.setStroke(dp(1), 0x26FFFFFF);
        list.setBackground(bg);

        String name = "Offline", band = "–", signal = null, ip = "–", gw = "–", gwHost = null;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            android.net.LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) {
                for (android.net.LinkAddress la : lp.getLinkAddresses())
                    if (la.getAddress() instanceof java.net.Inet4Address) ip = la.getAddress().getHostAddress();
                for (android.net.RouteInfo ri : lp.getRoutes())
                    if (ri.isDefaultRoute() && ri.getGateway() instanceof java.net.Inet4Address) { gwHost = ri.getGateway().getHostAddress(); gw = gwHost; }
            }
            if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                name = "Ethernet";
                band = nc.getLinkDownstreamBandwidthKbps() / 1000 + " Mb/s link";
            } else if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                name = "Wi-Fi";
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                WifiInfo wi = wm.getConnectionInfo();
                String s = wi.getSSID();
                if (s != null && s.length() > 2 && !s.contains("unknown ssid")) name = s.replace("\"", "");
                int rssi = wi.getRssi();
                band = (wi.getFrequency() > 4900 ? "5 GHz" : "2.4 GHz") + " · " + wi.getLinkSpeed() + " Mb/s";
                signal = rssi + " dBm · " + (rssi > -55 ? "excellent" : rssi > -67 ? "good" : rssi > -75 ? "fair" : "weak");
            }
        } catch (RuntimeException ignored) { }

        if (demo) { ip = "192.168.1.20"; gw = "192.168.1.1"; if (!name.equals("Ethernet")) name = "Wi-Fi"; }
        TextView title = text(10, "sans-serif-medium", 0x99FFFFFF);
        title.setText("NETWORK");
        title.setLetterSpacing(0.22f);
        title.setPadding(dp(14), 0, dp(14), dp(4));
        list.addView(title);

        infoRow("Network", name);
        infoRow("Link", band);
        if (signal != null) infoRow("Signal", signal);
        infoRow("Address", ip + (gwHost == null ? "" : "  →  " + gw));
        infoRow("Internet ping", pingMs < 0 ? "–" : pingMs + " ms");
        TextView vLan = infoRow("Router ping", "…");
        infoRow("15 min traffic", netSub.getText().toString().replace(" · peak", "  ·  peak"));
        for (LinearLayout r : infoRows) list.addView(r, new LinearLayout.LayoutParams(-1, -2));

        TextView more = inputRow("Wi-Fi settings…", () -> launch(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        PopupWindow pw = new PopupWindow(list, dp(330), -2, true);
        more.setOnClickListener(v -> { pw.dismiss(); ((Runnable) v.getTag()).run(); });
        more.setNextFocusUpId(more.getId());
        more.setNextFocusDownId(more.getId());
        list.addView(more, llp(-1, dp(36), 0, dp(6), 0, 0));

        pw.setOutsideTouchable(true);
        pw.setElevation(dp(16));
        pw.setOnDismissListener(() -> { inputsPopup = null; anchor.requestFocus(); });
        inputsPopup = pw;
        pw.showAsDropDown(anchor, 0, dp(8), Gravity.END);
        more.requestFocus();

        final String host = gwHost;
        if (host != null) try {
            io.execute(() -> {
                long t0 = System.nanoTime();
                String res;
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress(host, 80), 800);
                    res = Math.max(1, (System.nanoTime() - t0) / 1000000) + " ms";
                } catch (java.net.ConnectException e) { // refused still proves the round trip
                    res = Math.max(1, (System.nanoTime() - t0) / 1000000) + " ms";
                } catch (Exception e) {
                    res = "no reply";
                }
                String out = res;
                runOnUiThread(() -> { if (!isDestroyed()) vLan.setText(out); });
            });
        } catch (RuntimeException ignored) { vLan.setText("–"); }
        else vLan.setText("–");
    }

    private String inputLabel(TvInputInfo t) {
        CharSequence c = t.loadCustomLabel(this);
        boolean custom = c != null && c.length() > 0;
        if (!custom) c = t.loadLabel(this);
        String s = String.valueOf(c).trim();
        if (t.getType() == TvInputInfo.TYPE_COMPONENT || s.equalsIgnoreCase("YPbPr")) return "Component video";
        if (t.getType() == TvInputInfo.TYPE_COMPOSITE && s.toLowerCase(Locale.US).startsWith("video")) return "Composite video";
        if (custom) {
            // The TV stores custom names as "Name&secondField"; the second field is often the literal "null".
            int amp = s.indexOf('&');
            if (amp > 0) s = s.substring(0, amp).trim();
            s = s.replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");   // "NintendoSwitch" -> "Nintendo Switch"
        }
        return s;
    }

    private TextView inputRow(String label, Runnable action) {
        TextView r = text(13, "sans-serif", Color.WHITE);
        r.setText(label);
        r.setTag(action);
        r.setId(View.generateViewId());
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), 0, dp(14), 0);
        r.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(Color.TRANSPARENT);
        r.setBackground(bg);
        r.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? 0xF2FFFFFF : Color.TRANSPARENT);
            r.setTextColor(has ? 0xFF111111 : Color.WHITE);
        });
        return r;
    }

    // ---------------------------------------------------------------- status

    private void updateClock() {
        Calendar now = Calendar.getInstance();
        int h = now.get(Calendar.HOUR_OF_DAY);
        greeting.setText(h < 5 ? "GOOD NIGHT" : h < 12 ? "GOOD MORNING" : h < 17 ? "GOOD AFTERNOON" : "GOOD EVENING");
        boolean is24 = android.text.format.DateFormat.is24HourFormat(this);
        clock.setText(new SimpleDateFormat(is24 ? "H:mm" : "h:mm", Locale.getDefault()).format(now.getTime()));
        ampm.setText(is24 ? "" : (h < 12 ? "AM" : "PM"));
        date.setText(new SimpleDateFormat("EEEE  d MMMM", Locale.getDefault()).format(now.getTime()).toUpperCase(Locale.getDefault()));
    }

    /** Wi-Fi / Ethernet / Offline from the system's own connectivity state (the old SSID-only check said Offline on Android 12). */
    private void updateWifi() {
        String name = "Offline";
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) name = "Ethernet";
                else {
                    name = "Wi-Fi";
                    try {
                        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                        String s = wm.getConnectionInfo().getSSID();
                        if (s != null && s.length() > 2 && !s.contains("unknown ssid")) name = s.replace("\"", "");
                    } catch (RuntimeException ignored) { }
                }
            }
        } catch (RuntimeException ignored) { }
        wifiPill.setText(demo && !name.equals("Ethernet") && !name.equals("Offline") ? "Wi-Fi" : name);
    }

    // ---------------------------------------------------------------- vitals

    private static final int AMBER = 0xFFF0B25E, SOFT_WHITE = 0xCCFFFFFF;
    private static final long WINDOW_MS = 15 * 60 * 1000L;
    private final ArrayDeque<long[]> ring = new ArrayDeque<>();   // {elapsedMs, rxBytes, txBytes}, last 15 min
    private double lastDownMbps, lastUpMbps;
    private float peakMbps;
    private int peakDay = -1;
    private boolean peakLoaded;
    private long pingMs = -2;       // -2 = measuring, -1 = failed
    private int tickCount;

    private View buildVitals() {
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(6), dp(7), dp(6), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0x4D000000);
        bg.setStroke(dp(1), 0x26FFFFFF);
        strip.setBackground(bg);

        TextView[] a = new TextView[2], b = new TextView[2], c = new TextView[2], d = new TextView[2];
        Bar[] ba = new Bar[1], bb = new Bar[1];
        LinearLayout cCpu = cell("CPU CLOCK", a, ba), cRam = cell("RAM", b, bb), cPing = cell("PING", c, null), cNet = cell("TRAFFIC", d, null);
        cpuVal = a[0]; cpuSub = a[1]; cpuBar = ba[0];
        ramVal = b[0]; ramSub = b[1]; ramBar = bb[0];
        pingVal = c[0]; pingSub = c[1];
        netVal = d[0]; netSub = d[1];
        LinearLayout[] cells = {cCpu, cRam, cPing, cNet};
        int[] widths = {132, 118, 130, 206};
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                View div = new View(this);
                div.setBackgroundColor(0x24FFFFFF);
                strip.addView(div, llp(dp(1), dp(30), 0, 0, 0, 0));
            }
            strip.addView(cells[i], new LinearLayout.LayoutParams(dp(widths[i]), -2));
        }
        cpuVal.setText("…"); ramVal.setText("…"); pingVal.setText("…"); netVal.setText("…");
        return strip;
    }

    private LinearLayout cell(String label, TextView[] out, Bar[] barOut) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(11), dp(1), dp(8), dp(1));
        TextView l = text(9, "sans-serif-medium", 0x99FFFFFF);
        l.setText(label);
        l.setLetterSpacing(0.22f);
        c.addView(l);
        TextView v = text(16, "sans-serif-medium", Color.WHITE);
        v.setSingleLine(true);
        c.addView(v, llp(-2, -2, 0, dp(1), 0, 0));
        if (barOut != null) {
            Bar bar = new Bar(this);
            c.addView(bar, llp(-1, dp(3), 0, dp(3), dp(8), 0));
            barOut[0] = bar;
        }
        TextView s = text(9, "sans-serif", 0xB3FFFFFF);
        s.setSingleLine(true);
        c.addView(s, llp(-2, -2, 0, dp(2), 0, 0));
        out[0] = v;
        out[1] = s;
        return c;
    }

    /** One tick: records traffic always; refreshes the strip only while Home is visible. */
    private void sample() {
        long now = SystemClock.elapsedRealtime();
        long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes();
        if (rx != TrafficStats.UNSUPPORTED && tx != TrafficStats.UNSUPPORTED) {
            long[] last = ring.peekLast();
            if (last != null && now > last[0]) {
                double dt = (now - last[0]) / 1000.0;
                lastDownMbps = Math.max(0, (rx - last[1]) * 8 / 1e6 / dt);
                lastUpMbps = Math.max(0, (tx - last[2]) * 8 / 1e6 / dt);
                notePeak(lastDownMbps);
            }
            ring.addLast(new long[]{now, rx, tx});
            while (ring.size() > 2 && now - ring.peekFirst()[0] > WINDOW_MS) ring.removeFirst();
        }
        if (!visible) return;
        updateWifi();
        tickCount++;

        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
        double totalGb = mi.totalMem / 1073741824.0, usedGb = (mi.totalMem - mi.availMem) / 1073741824.0;
        ramVal.setText(String.format(Locale.US, "%.2f / %.1f GB", usedGb, totalGb));
        ramBar.set((float) (usedGb / totalGb), usedGb / totalGb > 0.88 ? AMBER : SOFT_WHITE);
        ramSub.setText((mi.availMem >> 20) + " MB available");
        updateTrafficViews();
        updateSpotify();

        final boolean doPing = tickCount % 2 == 1;
        try {
            io.execute(() -> {
                readClock();
                long ms = doPing ? ping() : Long.MIN_VALUE;
                if (doPing) { pollPcs(); pollRealDebrid(); }
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (ms != Long.MIN_VALUE) pingMs = ms;
                    updateCpuPingViews();
                    updateChips();
                });
            });
        } catch (RuntimeException ignored) { }
    }

    private void updateCpuPingViews() {
        double khz = cpuAvgKhz, max = cpuMaxKhz;
        float frac = khz > 0 ? (float) Math.min(1.0, khz / max) : 0f;
        cpuVal.setText(khz > 0 ? String.format(Locale.US, "%.2f GHz", khz / 1e6) : khz == -2 ? "…" : "n/a");
        cpuBar.set(frac, frac > 0.85f ? AMBER : SOFT_WHITE);
        cpuSub.setText(khz > 0 ? Math.round(frac * 100) + "% of max · " + cpuCores + " cores" : cpuCores + " cores");
        pingVal.setText(pingMs == -2 ? "…" : pingMs < 0 ? "offline" : pingMs + " ms");
        pingVal.setTextColor(pingMs < 0 && pingMs != -2 || pingMs > 100 ? AMBER : Color.WHITE);
        pingSub.setText(netDetail());
    }

    private void updateTrafficViews() {
        netVal.setText("↓ " + fmtRate(lastDownMbps) + "  ↑ " + fmtRate(lastUpMbps) + " Mb/s");
        long[] first = ring.peekFirst(), last = ring.peekLast();
        String avg = "avg …";
        if (first != null && last != null && last[0] - first[0] >= 5000) {
            double dt = (last[0] - first[0]) / 1000.0;
            double mbps = (last[1] - first[1]) * 8 / 1e6 / dt;
            double mb = ((last[1] - first[1]) + (last[2] - first[2])) / 1048576.0;
            String win = dt >= 14 * 60 ? "15m" : Math.max(1, Math.round(dt / 60)) + "m";
            avg = win + " avg " + fmtRate(mbps) + " · " + (mb >= 1024 ? String.format(Locale.US, "%.1f GB", mb / 1024) : String.format(Locale.US, "%.0f MB", mb));
        }
        netSub.setText(avg + " · peak " + fmtRate(currentPeak()));
    }

    private static String fmtRate(double v) {
        return v >= 100 ? String.format(Locale.US, "%.0f", v) : String.format(Locale.US, "%.1f", v);
    }

    private int today() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

    private void loadPeak() {
        if (peakLoaded) return;
        peakLoaded = true;
        android.content.SharedPreferences sp = getPreferences(MODE_PRIVATE);
        peakDay = sp.getInt("peakDay", -1);
        peakMbps = sp.getFloat("peakMbps", 0f);
    }

    private float currentPeak() {
        loadPeak();
        return peakDay == today() ? peakMbps : 0f;
    }

    /** Highest download rate seen today (observed throughput, not a speed test). */
    private void notePeak(double v) {
        loadPeak();
        int day = today();
        boolean changed = false;
        if (day != peakDay) { peakDay = day; peakMbps = 0f; changed = true; }
        if (v > peakMbps) { peakMbps = (float) v; changed = true; }
        if (changed) getPreferences(MODE_PRIVATE).edit().putInt("peakDay", peakDay).putFloat("peakMbps", peakMbps).apply();
    }

    // CPU clock. Apps cannot read CPU *load* on this firmware (/proc/stat, loadavg, PSI and the cpuinfo service are all
    // blocked), but the per-core time-in-state table is readable. With the `interactive` governor the clock follows load,
    // so the time-weighted average clock over the last few seconds, as a share of the maximum, is a fair stand-in.
    private long[][] prevTis;           // per core: {khz0, time0, khz1, time1, ...}
    private volatile double cpuAvgKhz = -2;   // -2 = measuring, -1 = unavailable
    private volatile double cpuMaxKhz = 1500000;
    private volatile int cpuCores = 4;

    private long[] readTimeInState(int core) {
        try (BufferedReader r = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu" + core + "/cpufreq/stats/time_in_state"))) {
            List<Long> v = new ArrayList<>();
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length == 2) { v.add(Long.parseLong(p[0])); v.add(Long.parseLong(p[1])); }
            }
            long[] out = new long[v.size()];
            for (int i = 0; i < out.length; i++) out[i] = v.get(i);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private void readClock() {
        int n = Runtime.getRuntime().availableProcessors();
        cpuCores = n;
        try (BufferedReader r = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq"))) {
            cpuMaxKhz = Long.parseLong(r.readLine().trim());
        } catch (Exception ignored) { }
        long[][] now = new long[n][];
        boolean any = false;
        for (int i = 0; i < n; i++) { now[i] = readTimeInState(i); any |= now[i] != null; }
        if (!any) { cpuAvgKhz = -1; return; }
        double sumFT = 0, sumT = 0;
        if (prevTis != null) {
            for (int i = 0; i < n; i++) {
                long[] a = prevTis[i], b = now[i];
                if (a == null || b == null || a.length != b.length) continue;
                for (int j = 0; j + 1 < b.length; j += 2) {
                    long dt = b[j + 1] - a[j + 1];
                    if (dt > 0) { sumFT += (double) b[j] * dt; sumT += dt; }
                }
            }
        }
        prevTis = now;
        if (sumT > 0) cpuAvgKhz = sumFT / sumT;
    }

    /** Round trip of one TCP connect to Cloudflare's resolver. */
    private long ping() {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("1.1.1.1", 443), 1500);
            return Math.max(1, (System.nanoTime() - t0) / 1000000);
        } catch (Exception e) {
            return -1;
        }
    }

    private String netDetail() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return "no network";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
                if (wi != null && wi.getRssi() > -127)
                    return "Wi-Fi " + (wi.getFrequency() > 4900 ? "5 GHz" : "2.4 GHz") + " · " + wi.getRssi() + " dBm";
                return "Wi-Fi";
            }
        } catch (RuntimeException ignored) { }
        return "online";
    }

    /** Thin rounded progress bar. */
    /** Rounded stroke in the app's colour whose thickness animates; drawn inside the tile so the clip keeps it tidy. */
    static final class RingView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius;
        private float w;
        private android.animation.ValueAnimator anim;
        RingView(Context c, int color, float radius) {
            super(c);
            this.radius = radius;
            gp.setStyle(Paint.Style.STROKE);
            gp.setColor(0xFF161618);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(color | 0xFF000000);
        }
        void animateTo(float to, long ms) {
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(w, to);
            anim.setDuration(ms);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> { w = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }
        @Override protected void onDraw(Canvas c) {
            if (w < 0.5f) return;
            p.setStrokeWidth(w);
            float r = Math.max(0f, radius - w / 2);   // outer edge of the stroke follows the tile's clip radius exactly
            c.drawRoundRect(w / 2, w / 2, getWidth() - w / 2, getHeight() - w / 2, r, r, p);
        }
    }

    static final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float frac;
        private int color = SOFT_WHITE;
        Bar(Context c) { super(c); }
        void set(float f, int col) { frac = Math.max(0f, Math.min(1f, f)); color = col; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setColor(0x2EFFFFFF);
            c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
            p.setColor(color);
            c.drawRoundRect(0, 0, Math.max(h, w * frac), h, h / 2, h / 2, p);
        }
    }

    /** Line icons for the top pills, drawn on a 24-unit grid so they stay crisp at any size. */
    static final class IconDrawable extends Drawable {
        static final int INPUT = 0, WIFI = 1, GEAR = 2;
        private final int type;
        private final float stroke;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        IconDrawable(int type, float stroke) {
            this.type = type;
            this.stroke = stroke;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        void setColorInt(int c) { p.setColor(c); invalidateSelf(); }
        @Override public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float s = b.width() / 24f;
            c.save();
            c.translate(b.left, b.top);
            c.scale(s, s);
            p.setStrokeWidth(stroke / s * 0.55f * 2f);
            p.setStyle(Paint.Style.STROKE);
            switch (type) {
                case INPUT: // a screen with an arrow pointing into it
                    c.drawRoundRect(10, 4, 21, 20, 2.5f, 2.5f, p);
                    c.drawLine(2, 12, 15, 12, p);
                    c.drawLine(11, 8, 15, 12, p);
                    c.drawLine(11, 16, 15, 12, p);
                    break;
                case WIFI: // three arcs and a dot
                    for (float r : new float[]{4.5f, 8.5f, 12.5f})
                        c.drawArc(new android.graphics.RectF(12 - r, 19 - r, 12 + r, 19 + r), 225, 90, false, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(12, 19, 1.7f, p);
                    break;
                default: // gear
                    c.drawCircle(12, 12, 6.5f, p);
                    c.drawCircle(12, 12, 2.6f, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.toRadians(i * 45);
                        c.drawLine((float) (12 + 6.5 * Math.cos(a)), (float) (12 + 6.5 * Math.sin(a)),
                                (float) (12 + 10.2 * Math.cos(a)), (float) (12 + 10.2 * Math.sin(a)), p);
                    }
            }
            c.restore();
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // ---------------------------------------------------------------- glow

    private void animateGlow(int to) {
        glowColor = to;   // the global glow is gone; the accent now drives the per-tile lining and detail card
    }

    private void fadeGlow(float alpha) {
        // The grid sits over the photo's busiest middle part, so dim it while browsing apps.
        gridShade.animate().alpha(alpha < 1f ? 1f : 0f).setDuration(300).start();
    }

    // ---------------------------------------------------------------- wallpaper

    private ImageView wallpaperLayer() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        return v;
    }

    /** Decode the next photo off the main thread, then crossfade it in over the current one. */
    private void nextWallpaper() {
        handler.removeCallbacks(rotateWallpaper);
        if (wallpapers.length == 0) return;
        if (wallIndex < 0) wallIndex = getPreferences(MODE_PRIVATE).getInt("wallpaper", -1);
        wallIndex = (wallIndex + 1) % wallpapers.length;
        getPreferences(MODE_PRIVATE).edit().putInt("wallpaper", wallIndex).apply();
        wallChangedAt = SystemClock.elapsedRealtime();
        String name = "wallpapers/" + wallpapers[wallIndex];
        new Thread(() -> {
            Bitmap bm = null;
            try (java.io.InputStream in = getAssets().open(name)) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                bm = BitmapFactory.decodeStream(in, null, o);
            } catch (java.io.IOException e) {
                android.util.Log.e("tvhome", "wallpaper open failed: " + name, e);
            } catch (Throwable t) {
                android.util.Log.e("tvhome", "wallpaper decode failed: " + name, t);
            }
            android.util.Log.i("tvhome", "wallpaper " + name + " -> " + (bm == null ? "null" : bm.getWidth() + "x" + bm.getHeight()));
            Bitmap result = bm;
            runOnUiThread(() -> showWallpaper(result));
        }).start();
        scheduleWallpaper(WALLPAPER_INTERVAL_MS);
    }

    private void showWallpaper(Bitmap bm) {
        if (bm == null || isDestroyed()) return;
        // Swap roles: the old front becomes the back, the new photo fades in on top.
        ImageView old = wallFront;
        wallFront = wallBack;
        wallBack = old;
        ViewGroup root = (ViewGroup) wallFront.getParent();
        root.removeView(wallFront);
        root.addView(wallFront, 1, new FrameLayout.LayoutParams(-1, -1));
        wallFront.setImageBitmap(bm);
        wallFront.setAlpha(0f);
        wallFront.animate().alpha(1f).setDuration(firstWallpaper ? 600 : 2000).withEndAction(() -> {
            wallBack.setImageDrawable(null); // release the previous photo
        }).start();
        firstWallpaper = false;
    }

    private boolean firstWallpaper = true;

    private void scheduleWallpaper(long delay) {
        handler.removeCallbacks(rotateWallpaper);
        handler.postDelayed(rotateWallpaper, Math.max(1000, delay));
    }

    /** Average the banner's vivid pixels, then push saturation so the glow reads as a colour. */
    private int sampleColor(String pkg, Drawable d) {
        Integer cached = colorCache.get(pkg);
        if (cached != null) return cached;
        int color = 0xFF3A3A3A;
        try {
            Bitmap bm = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            d.setBounds(0, 0, 24, 14);
            d.draw(c);
            float[] hsv = new float[3];
            double r = 0, g = 0, b = 0, w = 0;
            for (int y = 0; y < 14; y++) for (int x = 0; x < 24; x++) {
                int p = bm.getPixel(x, y);
                if (Color.alpha(p) < 128) continue;
                Color.colorToHSV(p, hsv);
                double weight = 0.05 + hsv[1] * hsv[2];
                r += Color.red(p) * weight; g += Color.green(p) * weight; b += Color.blue(p) * weight; w += weight;
            }
            bm.recycle();
            if (w > 0) {
                Color.colorToHSV(Color.rgb((int) (r / w), (int) (g / w), (int) (b / w)), hsv);
                if (hsv[1] > 0.12f) { hsv[1] = Math.max(hsv[1], 0.75f); hsv[2] = 0.85f; }
                else { hsv[1] = 0f; hsv[2] = 0.45f; }
                color = Color.HSVToColor(hsv);
            }
        } catch (RuntimeException ignored) { }
        colorCache.put(pkg, color);
        return color;
    }

    // ---------------------------------------------------------------- entrance

    private void playEntrance() {
        View header = hero.getChildAt(0);
        header.setAlpha(0f);
        header.setTranslationY(-dp(12));
        header.animate().alpha(1f).translationY(0).setDuration(500).setStartDelay(80).start();
        title.setAlpha(0f);
        title.animate().alpha(1f).setDuration(500).setStartDelay(200).start();
        for (int i = 0; i < dockRow.getChildCount(); i++) {
            View t = dockRow.getChildAt(i);
            t.setAlpha(0f);
            t.setTranslationY(dp(24));
            t.animate().alpha(1f).translationY(0).setInterpolator(new DecelerateInterpolator(2f))
                    .setDuration(450).setStartDelay(160 + i * 60L).start();
        }
    }

    // ---------------------------------------------------------------- helpers

    private boolean launch(Intent i) {
        String target = i.getComponent() != null ? i.getComponent().getPackageName() : i.getPackage();
        for (String p : FULL_ANIM_PKGS) if (p.equals(target)) { setAnimScale(true); break; }
        try {
            if (!i.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean isInstalled(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // Apps that misbehave under the lowered system animation scale (Stremio): run them at 1x, and put the scale back when Home returns.
    private static final String[] FULL_ANIM_PKGS = { "com.stremio.one" };
    private static final String[] ANIM_KEYS = { "window_animation_scale", "transition_animation_scale", "animator_duration_scale" };

    private void setAnimScale(boolean full) {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("tvhome", MODE_PRIVATE);
            android.content.ContentResolver cr = getContentResolver();
            if (full) {
                float cur = Settings.Global.getFloat(cr, ANIM_KEYS[0], 1f);
                if (cur != 1f) sp.edit().putFloat("anim_base", cur).apply();
                for (String k : ANIM_KEYS) Settings.Global.putFloat(cr, k, 1f);
            } else if (sp.contains("anim_base") && Settings.Global.getFloat(cr, ANIM_KEYS[0], 1f) == 1f) {
                float base = sp.getFloat("anim_base", 0.25f);
                for (String k : ANIM_KEYS) Settings.Global.putFloat(cr, k, base);
            }
        } catch (RuntimeException e) { /* needs the adb-granted WRITE_SECURE_SETTINGS; without it the scale just stays as is */ }
    }

    private void openPackage(String pkg) {
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) launch(i);
    }

    private TextView text(float sp, String family, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(family, Typeface.NORMAL));
        t.setTextColor(color);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static FrameLayout.LayoutParams lp(int w, int h, int gravity, int l, int t, int r, int b) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h, gravity);
        p.setMargins(l, t, r, b);
        return p;
    }

    private static LinearLayout.LayoutParams llp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private static int withAlpha(int c, float a) {
        return Color.argb(Math.round(a * 255), Color.red(c), Color.green(c), Color.blue(c));
    }

    private static int darken(int c, float f) {
        return Color.rgb((int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (movingPkg != null && e.getKeyCode() != KeyEvent.KEYCODE_HOME) {   // move mode owns every key until OK/Back
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) handleMoveKey(e.getKeyCode());
            return true;
        }
        // Menu key on the remote opens the Inputs dropdown.
        if (e.getKeyCode() == KeyEvent.KEYCODE_MENU && e.getAction() == KeyEvent.ACTION_UP && !pills.isEmpty()) {
            showInputs(pills.get(0));
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------------------------------------------------------------- move mode (long-press OK on a tile)

    private String movingPkg;
    private boolean movingBusy;   // true while tiles are being rearranged: focus churn must not be "corrected"

    private String[] dockOrder() {
        String s = getSharedPreferences("tvhome", MODE_PRIVATE).getString("dock", null);
        return s == null ? dockApps : s.isEmpty() ? new String[0] : s.split(",");
    }

    private void saveDockOrder(List<String> pkgs) {
        getSharedPreferences("tvhome", MODE_PRIVATE).edit().putString("dock", String.join(",", pkgs)).apply();
    }

    private List<String> dockPkgs() {
        List<String> l = new ArrayList<>();
        for (View c : dockCards) if (c.getTag() instanceof App) l.add(((App) c.getTag()).pkg);
        return l;
    }

    private void startMove(App app, View card) {
        movingPkg = app.pkg;
        markMoving();
        title.setText("Move " + app.label);
        android.widget.Toast.makeText(this, "◀ ▶ reorder    ▼ app drawer    ▲ dock    OK when done", android.widget.Toast.LENGTH_LONG).show();
    }

    private void markMoving() {
        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(dp(10));
        ring.setStroke(dp(3), 0xFFFFFFFF);
        ring.setColor(0);
        for (List<View> l : java.util.Arrays.asList(dockCards, gridCards))
            for (View c : l) {
                boolean mine = c.getTag() instanceof App && ((App) c.getTag()).pkg.equals(movingPkg);
                ((FrameLayout) c).setForeground(mine ? ring : null);
                if (!mine) c.setPressed(false);
            }
    }

    private void endMove() {
        View cur = getCurrentFocus();
        movingPkg = null;
        markMoving();
        if (cur != null) { cur.setPressed(false); if (cur.getTag() instanceof App) title.setText(((App) cur.getTag()).label); }
    }

    private void handleMoveKey(int k) {
        View cur = getCurrentFocus();
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || !(cur != null && cur.getTag() instanceof App)) { endMove(); return; }
        int di = dockCards.indexOf(cur);
        App a = (App) cur.getTag();
        movingBusy = true;
        try {
            if ((k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) && di >= 0) {
                int dj = di + (k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                if (dj < 0 || dj >= dockCards.size()) return;
                View box = dockRow.getChildAt(di);
                dockRow.removeViewAt(di);
                dockRow.addView(box, dj, new LinearLayout.LayoutParams(0, -2, 1f));
                dockCards.remove(di);
                dockCards.add(dj, cur);
                for (int i = 0; i < dockRow.getChildCount(); i++) {
                    LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) dockRow.getChildAt(i).getLayoutParams();
                    p.setMargins(i == 0 ? 0 : dp(10), 0, i == dockRow.getChildCount() - 1 ? 0 : dp(10), 0);
                    dockRow.getChildAt(i).setLayoutParams(p);
                }
                wireFocus();
                saveDockOrder(dockPkgs());
                cur.requestFocus();
            } else if (k == KeyEvent.KEYCODE_DPAD_DOWN && di >= 0) {
                if (dockCards.size() <= 1) return;   // the dock keeps at least one app
                List<String> l = dockPkgs();
                l.remove(a.pkg);
                saveDockOrder(l);
                buildApps();
            } else if (k == KeyEvent.KEYCODE_DPAD_UP && di < 0) {
                if (dockCards.size() >= 7) return;   // tiles get too small beyond seven
                List<String> l = dockPkgs();
                l.add(a.pkg);
                saveDockOrder(l);
                buildApps();
            }
            markMoving();
        } finally {
            movingBusy = false;
        }
    }

    /** 16:9 container. */
    static final class AspectFrame extends FrameLayout {
        AspectFrame(Context c) { super(c); }
        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(width * 9 / 16, MeasureSpec.EXACTLY));
        }
    }

    /** ScrollView that never auto-scrolls to the focused child; the activity scrolls it by row. */
    static final class HomeScrollView extends android.widget.ScrollView {
        HomeScrollView(Context c) { super(c); }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
    }
}
