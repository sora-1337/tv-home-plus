# tv-home-plus

A flat-pack custom home screen for a **Philips Android TV** (built and tested on a TPM191E, Android 12, 2 GB RAM), plus the
tooling to debloat the TV **without root** and to undo every step.

It is a plain-framework Android launcher (no AndroidX, no Gradle) that starts in about half a second on hardware that takes
many seconds to open the stock one, uses a fraction of the stock launcher's RAM, and keeps animations light on purpose.

Adapted from [mihirgupta0900/tv-home](https://github.com/mihirgupta0900/tv-home) (MIT). See [NOTICE.md](NOTICE.md).

![tv-home-plus home screen: Real-Debrid chip, two PC chips, vitals strip, now playing line and dock](docs/img/hero.jpg)

*Screenshots come from a demo build (`launcher\build.ps1 -Demo`) with invented PCs, downloads and addresses. No real data.*

## How it differs from tv-home

tv-home is the best starting point if you want a clean Apple TV style home fast. **tv-home-plus keeps that look and leans technical and transparent**: you see the TV's vitals, your network, your Real-Debrid account and your gaming PCs, and you can start a stream from Real-Debrid straight from Home.

![Feature comparison between tv-home and tv-home-plus](docs/img/vs-upstream.png)

![What you get: Real-Debrid card, direct play, network card, PC and input chips](docs/img/features.jpg)

## Startup times

Cold start in milliseconds on a 2 GB Philips TPM191E, before and after the tuning pass (animation scale 0.25, cached-process cap 10, launcher compiled ahead of time). Every step is reversible with `scripts\restore\restore-perf.ps1`.

![Cold start before and after tuning: Home screen 885 to 556 ms, YouTube 1990 to 1590 ms, Jellyfin 1248 to 768 ms, Steam Link 703 to 484 ms](docs/img/cold-start.png)

## What you get

- **Launcher**: dock of your favourite apps over rotating nature wallpapers, an "all apps" drawer, a focus ring that stays fast.
- **Top bar**: clock, Inputs picker (with readable names), Wi-Fi/network card, Settings.
- **Vitals strip**: CPU clock, RAM, ping, live traffic with 15-minute average and daily peak.
- **Mini chips for up to 2 PCs** (optional): grey = off, amber = on, green = Steam running. OK on a sleeping PC sends Wake-on-LAN, OK on a running one opens Steam Link. The installer asks for name, IP and MAC and keeps them in a git-ignored file.
- **Real-Debrid chip** (optional, can be switched off): premium days at a glance.
- **Real-Debrid card** (OK on the RD chip): account days, response time of the RD API and of the Torrentio addon, and the last 8 downloads with progress, speed, seeders and age. Stalled downloads show red. **OK on a finished download plays it directly** (one video starts at once, a collection shows a scrolling file list): the launcher asks Real-Debrid for a direct link and opens it in Just Player, or VLC as backup.
- **Now playing line** for Spotify: small cover, title, time left. Text is measured to fit; it only scrolls as a last resort.
- **Edit on the TV**: long-press OK on a tile, then move it with the D-pad. No rebuild needed.
- **Boots straight to Home**: an accessibility helper (`HomeGuard`) pushes the TV tuner aside after boot or wake and heals itself.
- **Debloat + undo**: reversible package disabling (never uninstalling) and a soft OTA freeze, each with a restore script.

## Safety model (read this first)

- **No root.** Everything is `adb` plus normal app permissions. Packages are only ever `pm disable-user`'d, never removed.
- **Reversible.** Every change has a restore script in `scripts/restore/` or a `-Restore` switch.
- **Stock launcher fallback.** `debloat.ps1` refuses to disable the stock launcher unless the custom one is installed and set as Home.
- **Your data stays yours.** No analytics. The launcher talks to: a ping target, your own PCs (if configured), and the Real-Debrid API (if you add a token).

## Quick start

```powershell
# 1. TV: Settings > Developer options > turn on Network debugging; note its IP.
$env:TV_ADDR = '192.168.x.x:5555'

# Fastest way: the guided installer (add -DryRun to see what it would do without touching anything):
.\scripts\install.ps1

# Or by hand:
# 2. Tools: JDK 17, Android SDK build-tools 34.0.0 + platforms/android-34, adb. See docs/SETUP.md.
# 3. Build and install (makes it the default Home, leaves the stock launcher alone):
.\launcher\build.ps1 -Install

# 4. Optional:
.\scripts\debloat.ps1 -DryRun                 # look first
.\scripts\debloat.ps1 -Lists core             # then apply
.\scripts\perf-tune.ps1                       # animation scale, cached-process cap, AOT compile
.\tools\set-rd-token.ps1                      # Real-Debrid chip (type the token yourself, hidden prompt)
```

Edit `launcher/res/values/config.xml` for the dock apps and hidden apps. Your PCs (up to 2) and the Real-Debrid chip live in `launcher/local.config.txt`, which git ignores (the installer writes it for you):

```text
# launcher/local.config.txt
pc1=Gaming PC|192.168.1.50|AA:BB:CC:DD:EE:FF
pc2=Living Room PC|192.168.1.60|AA:BB:CC:DD:EE:02
rd=on
```

The MAC is optional (without it the chip shows status only). Then run `build.ps1 -Install` again.

The Real-Debrid token is never stored in the repo or the APK: `tools\set-rd-token.ps1` asks for it with a hidden prompt and pushes it to the TV only.

## Repository layout

| Path | What |
|---|---|
| `launcher/` | The Android app: `src/`, `res/`, `assets/wallpapers/`, `AndroidManifest.xml`, `build.ps1` |
| `launcher/variants/` | Archived experiments (e.g. the animated focus lining) |
| `scripts/` | `install.ps1` (guided, has `-DryRun`), `debloat.ps1`, `perf-tune.ps1`, `review.ps1` (one-screen commit review), `check-privacy.ps1`, `lib.ps1`, and `restore/` undo scripts |
| `device-notes/philips-tpm191e/` | Package lists for this model, split into core / UK / optional / OTA / stock launcher |
| `tools/` | `set-rd-token.ps1`, `tvtype.ps1` (type into the TV from the PC) |
| `docs/` | Setup, architecture, firmware notes, decisions, testing, privacy, releasing, `img/` (demo screenshots) |
| `CLAUDE.md` | Orientation for an AI coding assistant picking the project up |

## Status and limits

- Built for one model. Other Philips/TPV sets with the same `org.droidtv.*` firmware are likely similar; anything else needs its own `device-notes/`.
- Windows + PowerShell build. `launcher/build-and-install.sh` is the original upstream macOS script and lags behind `build.ps1`.
- The CPU cell shows the average clock, because this firmware blocks reading real CPU load. No temperature or GPU readings are available either.
- The Spotify line needs playback **on the TV's own Spotify app**. Remote-controlled sessions (Spotify Connect from a phone) report no usable position.

## License

MIT. Wallpapers are Wikimedia Commons featured pictures under their own licences; see `launcher/WALLPAPER-CREDITS.md`.
