# Turn the HomeGuard accessibility service off (it is off on a fresh TV).
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
& $adb -s $Tv shell settings delete secure enabled_accessibility_services
& $adb -s $Tv shell settings put secure accessibility_enabled 0
'done (note: the launcher re-enables HomeGuard itself when it starts; uninstall it or revoke WRITE_SECURE_SETTINGS to keep it off)'