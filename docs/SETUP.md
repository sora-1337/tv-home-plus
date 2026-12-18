# Setup

## On the TV
1. Settings > Device preferences > About > press **Build** seven times (developer mode).
2. Settings > Developer options > enable **USB debugging** and **Network debugging** (the second one may be named "ADB over network"). Note the TV's IP address.
3. Give the TV a fixed IP (DHCP reservation in the router). Otherwise `TV_ADDR` changes.
4. The first `adb connect` shows an authorisation prompt on the TV: accept, tick "always allow".

## On the PC (Windows, PowerShell)
- `winget install Google.PlatformTools` (adb). `lib.ps1` also finds it in the WinGet package folder.
- JDK 17 (any vendor). `build.ps1` looks for it under `$env:JAVA_HOME`, then common install folders.
- Android SDK pieces, no Android Studio needed: **build-tools 34.0.0** and **platforms/android-34**. Put them in `<repo>\sdk\` or set `$env:ANDROID_SDK_DIR`. Get them from `commandlinetools` with `sdkmanager "build-tools;34.0.0" "platforms;android-34"`.

## First run
```powershell
$env:TV_ADDR = '192.168.x.x:5555'
.\launcher\build.ps1 -Install
```
`-Install` does, in order: install, grant `ACCESS_FINE_LOCATION` and `WRITE_SECURE_SETTINGS`, enable the HomeGuard accessibility service,
allow the now-playing listener, AOT-compile the app, set it as Home, stop the stock launcher process, press Home.
It does **not** disable the stock launcher. Pressing Home may still open the stock one on this firmware; see docs/FIRMWARE-NOTES.md and
`scripts\debloat.ps1 -Lists stock-launcher` (only allowed once the custom launcher is Home).

## Configure
`launcher/res/values/config.xml`:
- `dock_apps`: package names in the dock, in order (the dock can also be reordered on the TV; that choice is stored on the device and wins).
- `hidden_apps`: packages to leave out of the drawer.
- `live_tv_package`, `input_picker_package`: what the Live TV and Inputs buttons open (defaults match the Philips firmware).
- `pcs`: optional `Name|ip|mac` PC chips. Keep real values out of git (see the comment in the file).

## Optional
- `scripts\debloat.ps1 -DryRun`, then `-Lists core`. Reboot and check the TV. Undo with `-Restore -Lists core`.
- `scripts\perf-tune.ps1` (undo: `scripts\restore\restore-perf.ps1`).
- `tools\set-rd-token.ps1` for the Real-Debrid chip.
- Wake-on-LAN of the TV itself: the TV needs "Wake on Wi-Fi/LAN" on. A magic packet wakes the network and adb but not the screen; send `input keyevent KEYCODE_WAKEUP` afterwards.

## Undo everything
`scripts\restore\restore-launcher.ps1` removes the launcher and re-enables the stock one. Then `debloat.ps1 -Restore -Lists core,optional,ota-freeze,freeview-uk`.

## Video players (for direct play from the Real-Debrid card)
Install **Just Player** (package `com.brouken.player`, first choice: Media3/ExoPlayer, hardware decoding, HDR) and optionally **VLC** (`org.videolan.vlc`, fallback). Use the Play Store, or sideload the developers' APKs and check them first:
- Just Player: GitHub releases of moneytoo/Player, file `Just.Player.vX.apk` (not `-legacy`).
- VLC: the 32-bit `armeabi-v7a` build from VideoLAN's mirror. Check the SHA-256 against the `.sha256` file on the *mirror* (the get.videolan.org links return a web page, not the file) and run `apksigner verify`.
- `adb install -r <file>`. The launcher tries Just Player first, then VLC.
- Know the limits of the chip before blaming a player: the TPM191E decodes H.264/HEVC/VP9 in hardware up to 60 Mbit/s, has no AV1 and no software 4K fallback (docs/FIRMWARE-NOTES.md).
