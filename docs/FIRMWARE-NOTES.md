# Firmware notes: Philips TPM191E (Android TV 12, SDK 31, 2 GB RAM)

Findings from hands-on testing. Likely similar on other TPV/Philips `org.droidtv.*` sets, unverified.

## Home and tuner
- Pressing Home opens the stock launcher (`com.google.android.tvlauncher`) even if another app holds the HOME role. Disabling the stock launcher (`pm disable-user`, reversible) is the only no-root fix.
- On boot and wake the firmware brings up the tuner app `org.droidtv.playtv`. Apps can't start activities from background receivers, so `HomeGuard` (accessibility, `GLOBAL_ACTION_HOME`) does it.
- `org.droidtv.playtv`, `org.droidtv.eum` and `com.phorus.playfi.tv` must NOT be disabled (system needs them, or Philips re-enables them at boot). They are hidden in the drawer via `hidden_apps` instead.

## Settings that don't survive boot
- `enabled_accessibility_services` was wiped once at boot. The launcher re-adds it (`HomeGuard.ensureEnabled`, needs `WRITE_SECURE_SETTINGS` granted over adb).
- `settings put secure enabled_notification_listeners` is stripped and the listener never binds. `cmd notification allow_listener <component>` persists.

## Power and wake
- **Never** `adb shell input keyevent KEYCODE_SLEEP`: deep standby, network down, adb gone until a remote press.
- Wake-on-LAN (WoWLAN) wakes the network and adb but not the screen. Follow with `input keyevent KEYCODE_WAKEUP`.
- Reboot: adb returns after about 65-70 s; Home a minute later.

## Performance
- Governor is locked; no CPU load readable by apps (`/proc/stat` blocked), no temperature/GPU nodes. `cpufreq/time_in_state` is readable, so the app shows an average clock.
- Android 12 ignores `settings put global activity_manager_constants max_cached_processes`; use `device_config put activity_manager max_cached_processes 10`.
- `cmd package compile -f -m speed <pkg>` (full AOT) shortens cold starts; a reinstall resets it.
- Animation scales 0.25 feels much snappier. Measured cold start (ms) before -> after the full pass: launcher 885 -> 556, YouTube 1990 -> 1590, Jellyfin 1248 -> 768, Steam Link 703 -> 484.

## Events and quirks
- `org.droidtv.gel` fires `PACKAGE_CHANGED` about every minute. A launcher that rebuilds on that loses focus every time.
- DNS is not ready right after boot; first network call fails with `UnknownHostException`.
- SSID is hidden from apps while location is off; a connected-network card can't show it without enabling location.
- Spotify (TV app) media session: state 3 and speed 1.0 with a stale position for the whole track, or state 0 with a frozen position when remote-controlled. Needs an own clock; shows no time in state 0.
- Google OTA components can't be disabled from adb shell. The soft freeze is `ota_disable_automatic_update=1` plus the vendor OAD packages (`device-notes/philips-tpm191e/ota-freeze.txt`).
- `com.google.android.katniss` (voice search) is optional to disable: it removes the mic button's function.

## Privacy audit (what was checked)
No ACR/ad-tracking package was found among installed apps; the Philips menus expose no ads/diagnostics/ACR toggles; location is off; Wi-Fi scan-always is off. `org.droidtv.usagelogger` is disabled. A router-side DNS log would be the next check for network-level telemetry.

## Video decoding (from /vendor/etc/media_codecs.xml)
MediaTek MT5887, 32-bit userspace (armeabi-v7a), 2 GB RAM. Hardware decoders: AVC, HEVC, VP9, each up to 4096x2304, 2160p/60 performance point, bitrate capped at 60 Mbit/s, 2 instances. A Dolby Vision decoder is present (profile support unverified; profile 7 is unlikely). No AV1 hardware. Software decoders only reach 2048x2048, so a stream the hardware refuses cannot fall back to software at 4K. Practical rule: 1080p or 4K HEVC at 40 Mbit/s or less; avoid AV1 and 4K remuxes above 60 Mbit/s whatever the player.
