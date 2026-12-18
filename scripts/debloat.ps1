<#
.SYNOPSIS
  Disable (or restore) lists of packages on the TV with `pm disable-user --user 0`. Nothing is ever uninstalled.
.EXAMPLES
  .\debloat.ps1                                   apply the safe core list
  .\debloat.ps1 -Lists core,optional,ota-freeze   apply several lists
  .\debloat.ps1 -Restore -Lists core              undo a list
  .\debloat.ps1 -DryRun                           show what would happen
  Lists live in device-notes\<model>\ : disabled-core, disabled-freeview-uk, disabled-optional, ota-freeze, stock-launcher.
#>
param(
  [string]$Tv = $env:TV_ADDR,
  [string[]]$Lists = @('core'),
  [string]$Device = 'philips-tpm191e',
  [switch]$Restore,
  [switch]$DryRun
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\lib.ps1"
$adb = Get-Adb
$dir = Join-Path $PSScriptRoot "..\device-notes\$Device"
$map = @{ 'core'='disabled-core.txt'; 'freeview-uk'='disabled-freeview-uk.txt'; 'optional'='disabled-optional.txt'; 'ota-freeze'='ota-freeze.txt'; 'stock-launcher'='stock-launcher.txt' }
$Lists = @($Lists | ForEach-Object { $_ -split ',' } | Where-Object { $_ })   # accepts core,optional even via powershell -File
foreach ($l in $Lists) { if (-not $map.ContainsKey($l)) { throw "Unknown list '$l'. Choose from: $($map.Keys -join ', ')" } }
if ($DryRun) { foreach ($l in $Lists) { "--- $l"; Get-Content (Join-Path $dir $map[$l]) | Where-Object { $_ -notmatch '^\s*#' -and $_.Trim() } }; return }
Connect-Tv $adb $Tv

if (-not $Restore -and $Lists -contains 'stock-launcher') {
  $home = "$(& $adb -s $Tv shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME)"
  if ($home -notmatch 'com\.mihir\.tvhome') { throw 'Install the custom launcher and make it Home first (launcher\build.ps1 -Install). Refusing to disable the stock launcher.' }
}

# Record the state before touching anything, so a restore is always possible.
$log = Join-Path $PSScriptRoot "..\device-notes\$Device\before-$(Get-Date -Format yyyyMMdd-HHmmss).txt"
if (-not $Restore) { (& $adb -s $Tv shell pm list packages -d) | Set-Content $log; "Disabled-before list saved: $log" }

foreach ($l in $Lists) {
  "== $l ($(if ($Restore) { 'restore' } else { 'disable' }))"
  Set-PackagesEnabled $adb $Tv (Join-Path $dir $map[$l]) ([bool]$Restore)
  if ($l -eq 'ota-freeze') {
    if ($Restore) { & $adb -s $Tv shell settings delete global ota_disable_automatic_update }
    else          { & $adb -s $Tv shell settings put global ota_disable_automatic_update 1 }
  }
}
'done. A reboot is a good check: some vendor packages re-enable themselves at boot.'