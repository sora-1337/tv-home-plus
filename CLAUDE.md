# CLAUDE.md: start here

Orientation for an AI coding assistant (or a new contributor) picking this project up. Read it fully; it is short on purpose.
Deeper material: `docs/ARCHITECTURE.md`, `docs/FIRMWARE-NOTES.md`, `docs/DECISIONS.md`, `docs/TESTING.md`.

## What this is

A custom Android TV home screen (`launcher/`) for a Philips TPM191E (Android 12, 2 GB RAM, weak SoC) plus debloat/undo scripts.
Package id is `com.mihir.tvhome` (inherited from the upstream project; changing it breaks the permission/grant scripts).
Language: Java, bare Android SDK tools (aapt2, javac, d8, zipalign, apksigner), built by `launcher/build.ps1`. No Gradle, no AndroidX.

## Hard rules

1. **No root, ever.** Only `adb` and normal permissions.
2. **Never uninstall system packages.** Use `pm disable-user --user 0`. Every change batch gets a restore script (`scripts/restore/` or `debloat.ps1 -Restore`).
3. **Never disable the stock launcher** unless the custom one is installed and Home, and a rollback exists (`restore-stock-launcher.ps1`). `debloat.ps1` enforces this.
4. **Never run `adb shell input keyevent KEYCODE_SLEEP`.** It puts this TV into deep standby: network off, adb dead until someone presses the remote. To wake after Wake-on-LAN use `KEYCODE_WAKEUP`.
5. **Secrets:** never ask for, print, log or commit a token. `tools/set-rd-token.ps1` takes it through a hidden prompt on the owner's own terminal.
6. **No personal data in tracked files.** Run `scripts\check-privacy.ps1` before every commit (a local pre-commit hook does it for you; see docs/PRIVACY.md). No LAN IPs, MACs, hostnames, SSIDs, names, e-mails, home paths. `launcher/res/values/config.xml` ships with an empty `pcs` list on purpose; the TV address comes from `$env:TV_ADDR`. Your PCs and the RD chip setting live in git-ignored `launcher/local.config.txt` (written by `scripts/install.ps1`). Screenshots of a real home screen can leak these: only `build.ps1 -Demo` screenshots go to `docs/img/`.
7. **Network adb is part of the design.** The scripts need it; do not add reminders to switch it off.
8. **Performance budget is a feature.** Boot-to-Home and cold app launch times are the point. No video decoders on Home, no continuous animations, no per-frame work. Tile focus is deliberately a plain lift plus a faint sheen. Measure before adding anything animated.

## Build / install / verify loop

```powershell
$env:TV_ADDR = '192.168.x.x:5555'
.\launcher\build.ps1 -Install       # build, install, grants, a11y + listener setup, AOT compile, set Home
adb -s $env:TV_ADDR shell screencap -p /sdcard/s.png ; adb -s $env:TV_ADDR pull /sdcard/s.png    # look at the real screen
adb -s $env:TV_ADDR shell "logcat -d -v time -s tvhome:*"         # focus log: "focus A -> B"
```

Always look at a screenshot after a UI change, and run the reboot check (docs/TESTING.md) after anything touching boot, a11y,
listeners or focus. Keep screenshots in an untracked folder (`.gitignore` covers `screenshots/`).

## Things that already bit us (do not rediscover)

- **Home routing:** this firmware sends Home to the stock launcher even when another app holds the HOME role. Only fix without root: disable the stock launcher (reversible).
- **Tuner at boot/wake:** the firmware opens the TV tuner (`org.droidtv.playtv`). `HomeGuard` (AccessibilityService) presses Home. Background activity starts from receivers are blocked, so a service is the only route.
- **a11y grant gets wiped at boot sometimes.** `HomeGuard.ensureEnabled()` re-adds it; it is called from `MediaListener.onCreate()` (the system binds that at every boot) and `MainActivity.onCreate()`. Needs `WRITE_SECURE_SETTINGS`, granted over adb by `build.ps1`.
- **Notification listener:** `settings put secure enabled_notification_listeners ...` is stripped at boot and never binds. Use `cmd notification allow_listener <component>`.
- **Package-changed spam:** `org.droidtv.gel` fires `PACKAGE_CHANGED` about once a minute. `buildApps()` skips when the app list is unchanged and restores focus by package, otherwise focus falls to the first chip.
- **Focus:** a fresh process gives focus to the first focusable view. `rememberedId`/`lastDockId` plus a global focus listener put it back. Changing views while focused clears focus; guard with `movingBusy` like move mode does.
- **Android 12:** `settings put global activity_manager_constants` is ignored; use `device_config put activity_manager max_cached_processes N`.
- **Animator scale:** `ViewPropertyAnimator` durations are multiplied by the system animator scale (0.25 here). Anything time-based must divide by `ValueAnimator.getDurationScale()` (see `spBounce`).
- **Spotify TV media session:** state 3, speed 1.0, but the reported position is stale for the whole track. Keep an own clock anchored at play/seek/track change. When controlled remotely (Connect) it reports state 0: show no time.
- **Direct play:** RD's torrent info lists files plus links; the k-th link belongs to the k-th file with selected=1. Only video extensions are offered (a game or ISO download is correctly refused). The unrestricted URL is time-limited and is never stored. Players: Just Player first, VLC second, both opened by explicit package.
- **DNS is not up right after boot:** the RD poll fails once; it retries after ~20 s instead of waiting 5 minutes.
- **Windows build quirks:** aapt2 writes backslash asset paths (rewritten post-link in `build.ps1`); `javac` needs `-encoding UTF-8`; a reinstall resets the AOT compile (`build.ps1` repeats it).
- **PowerShell editing traps:** `rd`, `sc`, `rm`, `del`… are aliases that beat your functions; `$` in replacement strings; `String.Split("</tag>")` splits on characters. Prefer exact-match replace helpers that throw on a miss, and re-read the file after bulk edits.
- **Reboot takes ~65-70 s until adb is back,** longer to Home. Wait for `sys.boot_completed`, then ~60-75 s more.

## Conventions

- Source files use CRLF line endings; keep them when scripting edits.
- Comments explain *why* (firmware quirks, rejected approaches), not what.
- Anything you disable or change on the TV gets a line in the matching `device-notes/` list or a restore script.
- Dormant code is kept on purpose and documented in `docs/ARCHITECTURE.md` (detail card, `RingView`/`LINING`, `EqDrawable`).

## Where state lives on the TV

- Dock order: SharedPreferences file `tvhome`, key `dock` (comma-separated package names). Absent = `dock_apps` from `config.xml`.
- Real-Debrid token: `/sdcard/Android/data/com.mihir.tvhome/files/rd_token.txt` (pushed by `tools/set-rd-token.ps1`).
- Traffic peak/average history: the launcher's own preferences.

## If you are unsure

Prefer the reversible option, show the owner a screenshot or measurement, and write down what you changed. Ask before anything
that cannot be undone from this repo.
