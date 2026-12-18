package com.mihir.tvhome;

import android.service.notification.NotificationListenerService;

/**
 * Empty on purpose. Android only lets an app read what other apps are playing (MediaSessionManager) if it holds an
 * enabled notification listener. This service never reads or stores any notification.
 */
public class MediaListener extends NotificationListenerService {
    /** Bound by the system at every boot, so this is the first of our code to run: make sure HomeGuard is switched on. */
    @Override public void onCreate() {
        super.onCreate();
        HomeGuard.ensureEnabled(this);
    }
}
