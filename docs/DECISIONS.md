# Decisions and rejected ideas

Each entry: what, why. Reopen only with new information.

| Decision | Why |
|---|---|
| Own launcher in plain framework Java, no AndroidX/Gradle | Smallest APK, fastest cold start, tiny toolchain. |
| Disable, never uninstall | Reversible; survives OTA; no root. |
| Stock launcher disabled only after the custom one is Home | Avoids a TV with no home screen. |
| Keep package id `com.mihir.tvhome` | Inherited from upstream; scripts and grants refer to it. |
| Tile focus = lift + faint sheen | Cheap on a weak GPU. Rejected: animated colour lining (heavy, light tiles looked off), global glow, detail card, thick pills. |
| Few, light animations; system scale 0.25 | Weak hardware; clarity over flourish. |
| Spotify: one pill-less line with a small cover, not a chip | The pill made the row too thick. Time left shown by an own clock because the session position is stale. |
| Long text: measure first, scroll last | Fit using the worst-case time width; bounce twice at most, then drop the longest artist, then title only. |
| Dock reorder on the TV (move mode) | No rebuild needed to change favourites. |
| Focus restore by package after any rebuild; skip no-op rebuilds | Fixes focus jumping to the first chip every minute. |
| HomeGuard accessibility service for boot/wake | Only background-safe way to beat the tuner. Self-heals its setting. |
| Real-Debrid token only via hidden prompt, stored in app-private external dir | Never in chat, logs or git. |
| Soft OTA freeze only | Google OTA can't be disabled without root. Re-enable deliberately for an intentional update (`restore-ota` via `debloat.ps1 -Restore -Lists ota-freeze`). |
| No Bluetooth/IR volume workaround | Considered and dropped: cost/hassle. Optical audio is the supported path. |
| No YouTube Watch Later widget | Dropped; update apps via the Play Store. |
| No video/animated backgrounds | Software decoders cost too much RAM/CPU on 2 GB. |
| Per-app animation exception (FULL_ANIM_PKGS in MainActivity, currently Stremio) | Stremio misbehaves at the 0.25x system scale. launch() sets the three global scales to 1.0 first and onResume restores the saved value (pref nim_base). Needs WRITE_SECURE_SETTINGS. Android has no real per-app scale. |
