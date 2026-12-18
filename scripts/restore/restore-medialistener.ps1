# Undo the now-playing grant: the notification-listener list goes back to the one stock entry.
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
& $adb -s $Tv shell cmd notification disallow_listener com.mihir.tvhome/com.mihir.tvhome.MediaListener
'done'