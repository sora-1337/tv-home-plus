# Architecture

Three classes in `launcher/src/com/mihir/tvhome/`, all plain framework Java (no AndroidX, no layout XML: the UI is built in code).

| Class | Role |
|---|---|
| `MainActivity` | The whole home screen (~2000 lines). HOME-category launcher activity. |
| `HomeGuard` | `AccessibilityService`. Presses `GLOBAL_ACTION_HOME` when the TV tuner (`org.droidtv.playtv`) comes to the front after boot/wake. Static `ensureEnabled(Context)` re-adds itself to the secure settings. |
| `MediaListener` | Empty `NotificationListenerService`. Exists only so the app is allowed to read `MediaSessionManager` (Spotify now-playing). Its `onCreate` also calls `HomeGuard.ensureEnabled`. |

## MainActivity map (search for these names)

- **Layout:** `buildUi` (wallpaper layers, header, scroll area) > `buildHeader` (clock, pills, Spotify line, vitals) > `buildApps` (dock + drawer grid) > `tile`.
- **Dock/drawer:** `dockOrder`/`saveDockOrder` (prefs `tvhome`/`dock`), `dockPkgs`. `buildApps` has an `appsSig` signature: if the package list and dock order are unchanged it does nothing, and it restores focus by package after a real rebuild.
- **Move mode:** long-press OK on a tile = `startMove`; D-pad moves it, OK/Back confirms. `dispatchKeyEvent` swallows everything but HOME while moving; `onPause` ends it; the global focus listener ignores changes while `movingBusy`.
- **Focus:** `wireFocus` (lift + sheen only), a global focus listener that logs `focus A -> B` to logcat tag `tvhome` and puts focus back when Android hands it to the first chip.
- **Status chips:** `addStatusChips`/`updateChips`. PC chips poll with a short TCP connect (`pollPcs`), `wake` sends a Wake-on-LAN packet, `pollRealDebrid` reads the premium expiry (5 min throttle, 20 s retry after a failure).
- **Spotify line:** `updateSpotify` (reads the active `MediaController`), `fitSpotifyText` (measure, then static / bounce / shorten), `spBounce`, own clock `spTick`/`showTimeLeft`.
- **Vitals:** `buildVitals`, `sample` (RAM, ping, traffic), `readClock` (average CPU clock from `cpufreq/time_in_state`), peak/average history in prefs.
- **Wallpapers:** `nextWallpaper`/`showWallpaper`, crossfade between bundled JPEGs, accent colour sampled per app icon (`sampleColor`).
- **Network/Inputs cards:** `showNetwork`, `showInputs` (maps raw TV inputs to readable names).

## Dormant code (kept on purpose)
- Detail card (`buildDetailCard`, `showDetail`): rejected as too busy; code stays, nothing triggers it.
- `RingView` + `LINING` flag: animated focus outline. Rejected (cost + light tiles looked wrong). Archived in `launcher/variants/`.
- `EqDrawable`: an animated equaliser used by an earlier now-playing design; unused. Safe to delete.

## Spotify line fit rules
Available width = header width up to the vitals pill, minus cover and a reserved time slot sized for the widest possible `-M:SS`/`-MM:SS` for this track length. Then:
1. `title · artists` fits: static.
2. Otherwise bounce right then left, twice (about 80 dp/s with a pause at each end).
3. Then settle on a shortened text: drop the longest extra artist; if still too wide, title only; if still too wide, ellipsize.
Durations are divided by `ValueAnimator.getDurationScale()` because the system animator scale is lowered.

## Build
`launcher/build.ps1`: aapt2 compile+link > fix asset paths (backslash to slash) > javac `--release 11 -encoding UTF-8` > d8 > aapt add dex > zipalign > apksigner (self-generated debug keystore, git-ignored). `-Install` then does the device setup in docs/SETUP.md. `minSdk/targetSdk 30`.