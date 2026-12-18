# Back to stock animation scale 1.0.
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
foreach ($k in 'window_animation_scale','transition_animation_scale','animator_duration_scale') { & $adb -s $Tv shell settings put global $k 1.0 }
'done'