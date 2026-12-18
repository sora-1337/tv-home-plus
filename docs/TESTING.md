# Testing (manual, on the TV; there is no emulator path for this firmware)

## After any UI change
1. `build.ps1 -Install`.
2. `screencap` a screenshot and look at it (see CLAUDE.md for the command). Check focus ring, text clipping, the Spotify line against the vitals pill.
3. `adb shell logcat -d -v time -s tvhome:*` for the focus log and exceptions; `logcat -d *:E | findstr tvhome` for crashes.

## After anything touching boot, a11y, listeners or focus
1. `adb reboot`; wait for `sys.boot_completed=1`, then another ~75 s.
2. Check: Home (not the tuner) is on screen; `settings get secure enabled_accessibility_services` contains HomeGuard and `accessibility_enabled` is 1; `dumpsys notification | findstr MediaListener` shows it bound.
3. Deliberately clear the a11y setting and reboot once: it must come back by itself.

## Focus
Idle on a dock tile for 3+ minutes (the package-changed spam is about once a minute): focus must stay put.

## Spotify line
Play on the TV's own Spotify. Try a short title, a long title, many artists. Expect: static if it fits; otherwise two bounces then a shortened line; the time slot never overlaps text; paused shows time frozen.

## Power
Standby from the remote (not adb), wake with Wake-on-LAN + `KEYCODE_WAKEUP`; Home must be on screen.

## Scripts
`scripts\debloat.ps1 -DryRun` lists what would change without touching the TV. `perf-tune.ps1` and the restore scripts are idempotent.