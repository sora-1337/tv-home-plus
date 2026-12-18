<#
.SYNOPSIS
  Optional speed-ups for a 2 GB Android TV. All reversible with scripts\restore\restore-perf.ps1.
  - system animation scales 0.25 (transitions twice as quick as the 0.5 preset)
  - cached-process cap 10 via device_config (Android 12; the older activity_manager_constants setting is ignored)
  - launcher compiled fully ahead of time ("speed"); build.ps1 -Install repeats this because a reinstall resets it
  Measured on a TPM191E, cold start ms before -> after: launcher 885 -> 556, YouTube 1990 -> 1590, Jellyfin 1248 -> 768, Steam Link 703 -> 484.
#>
param([string]$Tv = $env:TV_ADDR, [double]$AnimScale = 0.25, [int]$CachedProcesses = 10)
. "$PSScriptRoot\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
foreach ($k in 'window_animation_scale','transition_animation_scale','animator_duration_scale') { & $adb -s $Tv shell settings put global $k $AnimScale }
& $adb -s $Tv shell device_config put activity_manager max_cached_processes $CachedProcesses
& $adb -s $Tv shell cmd package compile -f -m speed com.mihir.tvhome
'applied'