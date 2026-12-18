package com.mihir.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * The TV firmware opens the tuner (last channel) by itself after boot and after waking from standby.
 * This service presses Home when the tuner window shows up within a short window after those moments.
 * It reads no screen content; it only sees which app's window came to the front.
 */
public class HomeGuard extends AccessibilityService {

    /** The system sometimes drops our accessibility grant at boot. Put it back (needs the adb-granted WRITE_SECURE_SETTINGS). */
    static void ensureEnabled(Context c) {
        try {
            String me = new android.content.ComponentName(c, HomeGuard.class).flattenToString();
            android.content.ContentResolver cr = c.getContentResolver();
            String cur = android.provider.Settings.Secure.getString(cr, "enabled_accessibility_services");
            if (cur == null || !cur.contains(me))
                android.provider.Settings.Secure.putString(cr, "enabled_accessibility_services", cur == null || cur.isEmpty() ? me : cur + ":" + me);
            if (android.provider.Settings.Secure.getInt(cr, "accessibility_enabled", 0) != 1)
                android.provider.Settings.Secure.putInt(cr, "accessibility_enabled", 1);
        } catch (SecurityException ignored) { }
    }
    private static final String TUNER = "org.droidtv.playtv";
    private static final long BOOT_WINDOW_MS = 120_000;   // after boot
    private static final long WAKE_WINDOW_MS = 20_000;    // after screen-on / wake
    private long wakeAt = -1;
    private long lastHomeAt = -1;

    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            wakeAt = SystemClock.elapsedRealtime();
            Log.i("tvhome", "guard: " + i.getAction());
        }
    };

    @Override protected void onServiceConnected() {
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(wake, f);
        Log.i("tvhome", "guard: connected, uptime " + SystemClock.elapsedRealtime() / 1000 + " s");
        // The tuner may already be up before this service connects; Home on Home is a no-op, so just press it a few times.
        if (SystemClock.elapsedRealtime() < BOOT_WINDOW_MS) {
            for (long d : new long[]{500, 6000, 15000})
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (SystemClock.elapsedRealtime() < BOOT_WINDOW_MS) performGlobalAction(GLOBAL_ACTION_HOME);
                }, d);
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence pkg = e.getPackageName();
        if (pkg == null || !TUNER.contentEquals(pkg)) return;
        long now = SystemClock.elapsedRealtime();
        boolean afterBoot = now < BOOT_WINDOW_MS;
        boolean afterWake = wakeAt > 0 && now - wakeAt < WAKE_WINDOW_MS;
        if (!afterBoot && !afterWake) return;
        if (lastHomeAt > 0 && now - lastHomeAt < 1500) return; // do not spam
        lastHomeAt = now;
        Log.i("tvhome", "guard: tuner opened (" + (afterBoot ? "boot" : "wake") + "), going Home");
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        try { unregisterReceiver(wake); } catch (RuntimeException ignored) { }
        super.onDestroy();
    }
}
