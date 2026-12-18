# Put the stock launcher back as Home (the custom launcher stays installed).
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
& $adb -s $Tv shell pm enable com.google.android.tvlauncher
& $adb -s $Tv shell cmd package set-home-activity --user 0 com.google.android.tvlauncher/.MainActivity
& $adb -s $Tv shell input keyevent KEYCODE_HOME
Start-Sleep 3
"Home is now: " + (& $adb -s $Tv shell "dumpsys activity activities | grep -m1 mResumedActivity")