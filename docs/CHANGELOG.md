# Changelog (condensed history)

1. Debloat round 1-5: telemetry, vendor storefronts, recommendation rows, regional catch-up apps disabled; restore lists kept per round.
2. Soft OTA freeze.
3. Custom launcher installed as Home; fast-IP crash loop fixed by disabling `org.droidtv.fastip`.
4. HomeGuard to beat the tuner at boot/wake.
5. Inputs picker with readable names; network/Wi-Fi card; vitals strip; traffic average and daily peak.
6. PC chips with Wake-on-LAN; Real-Debrid chip.
7. Rotating wallpapers with accent colours.
8. Focus bug fixed (package-changed rebuild loop); RD retry after boot DNS failure.
9. Spotify now-playing: chip > pill-less line with cover; own clock for time left.
10. Dock reorder on the TV (move mode).
11. Performance pass: animation 0.25, cached-process cap, AOT compile.
12. Boot reliability: `allow_listener` for the media listener; self-healing HomeGuard; five reboot tests.
13. Spotify line: width measured against worst-case time, bounce twice, then shorten.
14. Privacy audit; this public, sanitized repo.
15. Stremio runs at 1x animation scale (per-app exception in launch()).
16. Real-Debrid card behind the RD chip (downloads, API and addon latency).
17. Direct play from the RD card: finished download > file list > Real-Debrid unrestrict > Just Player (VLC fallback). Players installed from the developers' signed APKs.
18. Release prep: the guided installer asks for up to 2 PC chips and the Real-Debrid chip (stored in git-ignored `launcher/local.config.txt`, patched into a copy of `res/` at build time); `build.ps1 -Demo` builds a screenshot version with invented data; the privacy checker also refuses stray images and the local config; screenshots and a comparison with upstream tv-home in `docs/img/`.
19. Startup-time chart (`docs/img/cold-start.png`) and README section, from the measurements in `docs/FIRMWARE-NOTES.md`.
