# Remove the custom launcher completely: the stock launcher becomes Home again.
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
& $adb -s $Tv shell pm enable com.google.android.tvlauncher
& $adb -s $Tv shell cmd package set-home-activity --user 0 com.google.android.tvlauncher/.MainActivity
& $adb -s $Tv shell input keyevent KEYCODE_HOME
& $adb -s $Tv uninstall com.mihir.tvhome
'Stock launcher restored.'