<#
.SYNOPSIS
  Guided first install of tv-home-plus. Asks a few questions, then runs the repo's own scripts.
  Nothing is uninstalled; every step has an undo (see the summary it prints).
.EXAMPLES
  .\install.ps1 -DryRun            ask the questions, print what WOULD happen, touch nothing (not even adb connect)
  .\install.ps1 -DryRun -Demo      same, but answers every question with its default so you can read the whole flow
  .\install.ps1                    the real thing
#>
param(
  [string]$Tv = $env:TV_ADDR,
  [switch]$DryRun,
  [switch]$Demo
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot\..").Path
. "$PSScriptRoot\lib.ps1"

function Say([string]$m, [string]$c = 'Gray') { Write-Host $m -ForegroundColor $c }
function Step([string]$m) { Write-Host ''; Write-Host "== $m" -ForegroundColor Cyan }
function Ask([string]$q, [string]$default) {
  if ($Demo) { Write-Host "? $q [$default] > $default" -ForegroundColor Yellow; return $default }
  $a = Read-Host "? $q [$default]"; if ([string]::IsNullOrWhiteSpace($a)) { $default } else { $a.Trim() }
}
function AskYN([string]$q, [bool]$default) {
  $d = if ($default) { 'Y/n' } else { 'y/N' }
  if ($Demo) { $r = if ($default) { 'y' } else { 'n' }; Write-Host "? $q [$d] > $r" -ForegroundColor Yellow; return $default }
  $a = Read-Host "? $q [$d]"; if ([string]::IsNullOrWhiteSpace($a)) { return $default }; return $a.Trim().ToLower().StartsWith('y')
}
function Invoke-Step([string]$what, [scriptblock]$do) {
  if ($DryRun) { Say "  [dry-run] would: $what" 'DarkGray' } else { Say "  $what" 'White'; & $do }
}
function Get-PkgCount([string]$f) { @(Get-Content (Join-Path $root "device-notes\philips-tpm191e\$f") | Where-Object { $_ -notmatch '^\s*#' -and $_.Trim() }).Count }

Say "tv-home-plus installer$(if ($DryRun) { '  (DRY RUN: nothing will be changed)' })" 'Green'

# ---- 1. what this PC already has (read-only checks)
Step '1/6  Checking this PC'
$problems = 0
try { $null = Get-Adb; Say '  adb ............ found' 'Green' } catch { Say '  adb ............ MISSING  ->  winget install Google.PlatformTools' 'Red'; $problems++ }
$jdk = $env:JAVA_HOME
if (-not $jdk -or -not (Test-Path "$jdk\bin\javac.exe")) {
  $jdk = (Get-ChildItem 'C:\Program Files\Microsoft', 'C:\Program Files\Eclipse Adoptium', 'C:\Program Files\Java' -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
}
if ($jdk) { Say '  JDK 17 ......... found' 'Green' } else { Say '  JDK 17 ......... MISSING  ->  winget install Microsoft.OpenJDK.17' 'Red'; $problems++ }
$sdk = if ($env:ANDROID_SDK_DIR) { $env:ANDROID_SDK_DIR } else { Join-Path $root 'sdk' }
if ((Test-Path "$sdk\build-tools\34.0.0") -and (Test-Path "$sdk\platforms\android-34\android.jar")) { Say '  Android SDK .... found (build-tools 34.0.0, android-34)' 'Green' }
else { Say '  Android SDK .... MISSING  ->  sdkmanager "build-tools;34.0.0" "platforms;android-34", then set $env:ANDROID_SDK_DIR' 'Red'; $problems++ }
if ($problems -and -not $DryRun) { throw "Fix the $problems missing item(s) above and run again." }
if ($problems) { Say "  ($problems item(s) missing; a real run would stop here. Continuing because this is a dry run.)" 'Yellow' }

# ---- 2. the TV
Step '2/6  Your TV'
Say '  On the TV: Settings > Developer options > Network debugging ON. Give the TV a fixed IP in your router.' 'Gray'
if (-not $Tv) { $Tv = Ask 'TV address (ip:5555)' '192.168.1.50:5555' } else { Say "  Using TV_ADDR = $Tv" 'Gray' }
if ($DryRun) {
  Say "  [dry-run] would: adb connect $Tv (accept the prompt on the TV: 'Always allow')" 'DarkGray'
  Say '  [dry-run] would: read model, Android version and free storage; warn if it is not a Philips TPM191E' 'DarkGray'
} else {
  $adb = Get-Adb; Connect-Tv $adb $Tv
  $model = (& $adb -s $Tv shell getprop ro.product.model).Trim()
  $ver = (& $adb -s $Tv shell getprop ro.build.version.release).Trim()
  Say "  Connected: $model, Android $ver" 'Green'
  if ($model -ne 'TPM191E' -and -not (AskYN "This is '$model', not the TPM191E the package lists were made for. Continue anyway?" $false)) { return }
}

# ---- 3. choices
Step '3/6  What do you want?'
$doLauncher = AskYN 'Build and install the launcher, and make it the default Home?' $true
$doPerf     = AskYN 'Apply the speed tuning (animations 0.25x, cached-process cap, full AOT compile)?' $true
Say ''
Say '  Mini status chips at the top of Home for your PCs (up to 2): grey = off, amber = on, green = Steam running.' 'Gray'
Say '  OK on a sleeping PC sends Wake-on-LAN; OK on a running one opens Steam Link. Stored in launcher\local.config.txt (git-ignored).' 'Gray'
$pcLines = @()
if (AskYN 'Show your PCs as mini chips?' ([bool]$Demo)) {
  for ($i = 1; $i -le 2; $i++) {
    do { $pn = Ask "PC $i name (max 24 characters)" $(if ($i -eq 1) { 'Gaming PC' } else { 'Living Room PC' }) } until ($pn -match '^[^|<>&"''\\]{1,24}$')
    do { $pi = Ask "PC $i IP address" "192.168.1.$(40 + $i * 10)" } until ($pi -match '^(\d{1,3}\.){3}\d{1,3}$')
    do { $pm = Ask "PC $i MAC address for Wake-on-LAN (empty = status only)" $(if ($Demo) { "AA:BB:CC:DD:EE:0$i" } else { '' }) } until ($pm -eq '' -or $pm -match '^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$')
    $pcLines += "pc$i=$pn|$pi|$pm".TrimEnd('|') + $(if ($pm -eq '') { '|' } else { '' })
    if ($i -eq 1 -and -not (AskYN 'Add a second PC?' ([bool]$Demo))) { break }
  }
}
$rdChip = AskYN 'Show the Real-Debrid chip and card (account days, API health, last downloads, direct play)?' $true
$core  = AskYN ("Disable the core bloat list ({0} packages: telemetry, vendor stores, recommendation rows)?" -f (Get-PkgCount 'disabled-core.txt')) $true
$opt   = AskYN ("Also disable the optional list ({0}: Netflix, Apple TV, 7TV, voice search)?" -f (Get-PkgCount 'disabled-optional.txt')) $false
$uk    = AskYN ("Also disable UK Freeview Play apps ({0} packages; only for UK sets)?" -f (Get-PkgCount 'disabled-freeview-uk.txt')) $false
$ota   = AskYN 'Freeze automatic OTA updates (soft freeze; Google components cannot be frozen without root)?' $false
$rd    = $rdChip -and (AskYN 'Add your Real-Debrid token now (hidden prompt, goes only to the TV)?' $false)
Say '  (Disabling the stock launcher is NOT offered here: do it later, once you like the new Home, with' 'DarkGray'
Say '   scripts\debloat.ps1 -Lists stock-launcher. It refuses to run unless the custom launcher is Home.)' 'DarkGray'

# ---- 4. plan
Step '4/6  Plan'
$lists = @(); if ($core) { $lists += 'core' }; if ($opt) { $lists += 'optional' }; if ($uk) { $lists += 'freeview-uk' }; if ($ota) { $lists += 'ota-freeze' }
if ($doLauncher) { Say '  1. build + install launcher, grant its permissions, set it as Home' }
if ($doPerf)     { Say '  2. speed tuning' }
if ($lists)      { Say ("  3. disable packages: {0}  (a before-state list is saved first)" -f ($lists -join ', ')) }
if ($pcLines)     { Say ('  4. PC chips: {0}' -f (($pcLines | ForEach-Object { ($_ -replace '^pc\d=', '' -split '\|')[0] }) -join ', ')) }
if (-not $rdChip) { Say '  5. hide the Real-Debrid chip' }
if ($rd)         { Say '  6. push Real-Debrid token' }
if (-not ($doLauncher -or $doPerf -or $lists -or $rd -or $pcLines -or -not $rdChip)) { Say '  Nothing selected.'; return }
if (-not $Demo -and -not $DryRun -and -not (AskYN 'Go?' $true)) { return }

# ---- 5. do it
Step '5/6  Doing it'
if ($pcLines -or -not $rdChip) {
  $cfgText = @("# written by scripts\install.ps1; git-ignored; read by launcher\build.ps1") + $pcLines + @("rd=$(if ($rdChip) { 'on' } else { 'off' })")
  Invoke-Step ("write launcher\local.config.txt ({0} PC chip(s), Real-Debrid chip {1})" -f $pcLines.Count, $(if ($rdChip) { 'on' } else { 'off' })) { Set-Content -Path "$root\launcher\local.config.txt" -Value $cfgText -Encoding ASCII }
}
if ($doLauncher) {
  Invoke-Step 'adb install launcher\build\tvhome.apk, then pm grant ACCESS_FINE_LOCATION + WRITE_SECURE_SETTINGS' { & "$root\launcher\build.ps1" -Install -Tv $Tv }
  Invoke-Step 'enable the HomeGuard accessibility service and allow the now-playing listener (cmd notification allow_listener)' { }
  Invoke-Step 'cmd package compile -f -m speed, set-home-activity, press Home' { }
}
if ($doPerf) { Invoke-Step 'scripts\perf-tune.ps1 (animation scales, device_config max_cached_processes, AOT compile)' { & "$PSScriptRoot\perf-tune.ps1" -Tv $Tv } }
if ($lists)  { Invoke-Step ("scripts\debloat.ps1 -Lists {0}" -f ($lists -join ',')) { & "$PSScriptRoot\debloat.ps1" -Tv $Tv -Lists $lists } }
if ($rd)     { Invoke-Step 'tools\set-rd-token.ps1 (you type the token in a hidden prompt)' { & "$root\tools\set-rd-token.ps1" -Tv $Tv } }

# ---- 6. wrap up
Step '6/6  Done. How to undo, and what to look at'
Say '  Undo the launcher ........ scripts\restore\restore-launcher.ps1'
Say '  Undo package changes ..... scripts\debloat.ps1 -Restore -Lists <same lists>'
Say '  Undo speed tuning ........ scripts\restore\restore-perf.ps1'
Say '  Video players for direct play: install Just Player (first choice) and optionally VLC; see docs\SETUP.md.'
Say '  PC chips and the Real-Debrid chip: change launcher\local.config.txt (git-ignored), then run launcher\build.ps1 -Install.'
Say '  Reboot the TV once and check that Home comes up by itself.'
if ($DryRun) { Say ''; Say 'Dry run finished: no command was sent to the TV and no file was changed.' 'Green' }