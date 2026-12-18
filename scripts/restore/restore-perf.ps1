# Undo scripts\perf-tune.ps1: animation scales 0.5, default cached-process cap, launcher back to install-time dex.
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
foreach ($k in 'window_animation_scale','transition_animation_scale','animator_duration_scale') { & $adb -s $Tv shell settings put global $k 0.5 }
& $adb -s $Tv shell device_config delete activity_manager max_cached_processes
& $adb -s $Tv shell cmd package compile --reset com.mihir.tvhome
'restored'