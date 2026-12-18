<#
.SYNOPSIS
  Build the launcher APK with the bare SDK tools (no Gradle), then optionally install it on the TV.
  .\build.ps1             build only
  .\build.ps1 -Install    build, install, grant location, make it the default Home. The stock launcher is NEVER disabled.
  .\build.ps1 -Demo       screenshot build with fake PCs/downloads/track (never use it for real; add -Install to look at it on the TV)
#>
param([switch]$Install, [switch]$Demo, [string]$Tv = $env:TV_ADDR)   # e.g. 192.168.1.50:5555 (set $env:TV_ADDR once, or pass -Tv)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$sdk = if ($env:ANDROID_SDK_DIR) { $env:ANDROID_SDK_DIR } else { Join-Path $PSScriptRoot '..\sdk' }   # needs build-tools 34.0.0 and platforms\android-34
$bt  = "$sdk\build-tools\34.0.0"
$jar = "$sdk\platforms\android-34\android.jar"
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\javac.exe")) {   # else look in the usual JDK 17 install folders
  $env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Microsoft','C:\Program Files\Eclipse Adoptium','C:\Program Files\Java' -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
}
if (-not $env:JAVA_HOME) { throw 'JDK 17 not found. Install one or set $env:JAVA_HOME.' }
$jbin = "$env:JAVA_HOME\bin"
. "$PSScriptRoot\..\scripts\lib.ps1"; $adb = Get-Adb

function Run($exe, [string[]]$a) {
  $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'   # native stderr notes are not errors
  & $exe @a 2>&1 | ForEach-Object { "$_" }
  $code = $LASTEXITCODE; $ErrorActionPreference = $old
  if ($code -ne 0) { throw "$exe failed ($code)" }
}

$B = 'build'
if (Test-Path $B) { Remove-Item $B -Recurse -Force }
New-Item -ItemType Directory "$B\gen", "$B\classes", "$B\dex" | Out-Null

# Optional local settings, kept out of git: launcher\local.config.txt (or the file named by $env:TVHP_LOCAL_CONFIG). Lines:
#   pc1=Gaming PC|192.168.1.50|AA:BB:CC:DD:EE:FF     pc2=...     rd=on|off
# They are patched into a copy of res\ at build time, so the tracked files never hold real addresses.
$local = if ($env:TVHP_LOCAL_CONFIG) { $env:TVHP_LOCAL_CONFIG } else { Join-Path $PSScriptRoot 'local.config.txt' }
$pcLines = @(); $rdOn = $true; $resDir = 'res'
if (Test-Path $local) {
  foreach ($l in Get-Content $local) {
    if ($l -match '^\s*(#|$)') { continue }
    if ($l -match '^\s*pc[12]\s*=\s*(.+?)\s*$') {
      $v = $Matches[1]
      if ($v -notmatch '^[^|<>&"''\\]{1,24}\|(\d{1,3}\.){3}\d{1,3}(\|(([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2})?)?$') { throw "local config: bad PC entry '$v' (want Name|192.168.x.x|AA:BB:CC:DD:EE:FF; the MAC may be left empty)" }
      $pcLines += $v
    } elseif ($l -match '^\s*rd\s*=\s*(on|off|true|false)\s*$') { $rdOn = $Matches[1] -in 'on', 'true' }
    else { throw "local config: unknown line '$l'" }
  }
  if ($pcLines.Count -gt 2) { throw 'local config: at most 2 PCs are supported (pc1, pc2).' }
}
if ($Demo) {   # screenshot build: invented PCs; the launcher also fakes downloads, track and addresses (MainActivity.demo)
  $pcLines = @('Gaming PC|192.168.1.50|AA:BB:CC:DD:EE:01', 'Living Room PC|192.168.1.60|AA:BB:CC:DD:EE:02'); $rdOn = $true
  Write-Host 'DEMO BUILD: fake PCs, fake downloads, fake track. For screenshots only; rebuild without -Demo for real use.' -ForegroundColor Yellow
}
if ($Demo -or (Test-Path $local)) {
  $resDir = "$B\res-merged"
  Copy-Item 'res' $resDir -Recurse
  $cx = [IO.File]::ReadAllText("$resDir\values\config.xml")
  $items = ($pcLines | ForEach-Object { "        <item>$_</item>" }) -join "`r`n"
  $cx = [regex]::Replace($cx, '(?s)<string-array name="pcs">.*?</string-array>', { param($m) "<string-array name=`"pcs`">`r`n$items`r`n    </string-array>" })
  $cx = [regex]::Replace($cx, '<bool name="show_rd">[^<]*</bool>', { param($m) "<bool name=`"show_rd`">$($rdOn.ToString().ToLower())</bool>" })
  if ($Demo) { $cx = $cx.Replace('<bool name="demo_mode">false</bool>', '<bool name="demo_mode">true</bool>') }
  [IO.File]::WriteAllText("$resDir\values\config.xml", $cx)
}

Run "$bt\aapt2.exe" @('compile', '--dir', $resDir, '-o', "$B\res.zip")
Run "$bt\aapt2.exe" @('link', '-o', "$B\base.apk", '-I', $jar, '--manifest', 'AndroidManifest.xml', '--java', "$B\gen",
                      '-A', 'assets', '--min-sdk-version', '30', '--target-sdk-version', '30', "$B\res.zip")
# aapt2 on Windows writes asset paths with backslashes; Android needs forward slashes or AssetManager.list() finds nothing.
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open((Resolve-Path "$B\base.apk"), 'Update')
foreach ($e in @($zip.Entries)) {
  if ($e.FullName.Contains('\')) {
    $n = $zip.CreateEntry($e.FullName.Replace('\', '/'), 'Optimal')
    $i = $e.Open(); $o = $n.Open(); $i.CopyTo($o); $o.Dispose(); $i.Dispose(); $e.Delete()
  }
}
$zip.Dispose()
$srcs = Get-ChildItem src, "$B\gen" -Recurse -Filter *.java | ForEach-Object FullName
Run "$jbin\javac.exe" (@('-nowarn', '-Xlint:-options', '-encoding', 'UTF-8', '--release', '11', '-classpath', $jar, '-d', "$B\classes") + $srcs)
$classes = Get-ChildItem "$B\classes" -Recurse -Filter *.class | ForEach-Object FullName
Run "$bt\d8.bat" (@('--min-api', '30', '--lib', $jar, '--output', "$B\dex") + $classes)
Copy-Item "$B\base.apk" "$B\unsigned.apk"
Push-Location "$B\dex"; Run "$bt\aapt.exe" @('add', '..\unsigned.apk', 'classes.dex') | Out-Null; Pop-Location
Run "$bt\zipalign.exe" @('-f', '4', "$B\unsigned.apk", "$B\aligned.apk")
if (-not (Test-Path debug.keystore)) {
  Run "$jbin\keytool.exe" @('-genkeypair', '-keystore', 'debug.keystore', '-storepass', 'android', '-keypass', 'android',
    '-alias', 'tvhome', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=tvhome') | Out-Null
}
Run "$bt\apksigner.bat" @('sign', '--ks', 'debug.keystore', '--ks-pass', 'pass:android', '--out', "$B\tvhome.apk", "$B\aligned.apk")
"built $B\tvhome.apk ($((Get-Item "$B\tvhome.apk").Length) bytes)"
if (-not $Install) { return }

if ([string]::IsNullOrWhiteSpace($Tv)) { throw 'Set the TV address: $env:TV_ADDR = "192.168.x.x:5555" or pass -Tv.' }
Run $adb @('connect', $Tv) | Out-Null
Run $adb @('-s', $Tv, 'install', '-r', "$B\tvhome.apk")
& $adb -s $Tv shell pm grant com.mihir.tvhome android.permission.ACCESS_FINE_LOCATION
& $adb -s $Tv shell pm grant com.mihir.tvhome android.permission.WRITE_SECURE_SETTINGS   # lets Home re-add its media listener after every boot
& $adb -s $Tv shell settings put secure enabled_accessibility_services com.mihir.tvhome/com.mihir.tvhome.HomeGuard   # none were enabled before (see scripts\restore\restore-homeguard.ps1)
& $adb -s $Tv shell settings put secure accessibility_enabled 1
# Spotify chip: allow our (empty) notification listener. allow_listener persists across reboots; a plain settings write is stripped at boot.
& $adb -s $Tv shell cmd notification allow_listener com.mihir.tvhome/com.mihir.tvhome.MediaListener
& $adb -s $Tv shell cmd package compile -f -m speed com.mihir.tvhome   # a reinstall resets dex to "verify"; full AOT = faster cold start
& $adb -s $Tv shell cmd package set-home-activity --user 0 com.mihir.tvhome/.MainActivity
& $adb -s $Tv shell am force-stop com.google.android.tvlauncher   # frees the stock launcher's RAM if it is disabled/idle
& $adb -s $Tv shell input keyevent KEYCODE_HOME
"Installed. (Stock launcher state is not changed by this script.)"
