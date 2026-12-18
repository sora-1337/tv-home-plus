# Real-Debrid chip: put your API token on the TV, where only the launcher reads it.
# Run it in YOUR terminal and type the token yourself (hidden prompt). Never paste a token into a chat, an issue or a commit.
#   powershell -File tools\set-rd-token.ps1            (set $env:TV_ADDR first, or pass -Tv 192.168.x.x:5555)
# Get the token at https://real-debrid.com/apitoken
param([string]$Tv = $env:TV_ADDR)
. "$PSScriptRoot\..\scripts\lib.ps1"
$adb = Get-Adb
Connect-Tv $adb $Tv
$sec = Read-Host 'Real-Debrid API token (hidden)' -AsSecureString
$tok = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
$tmp = Join-Path $env:TEMP 'rd_token.txt'
[IO.File]::WriteAllText($tmp, $tok.Trim())
& $adb -s $Tv shell mkdir -p /sdcard/Android/data/com.mihir.tvhome/files
& $adb -s $Tv push $tmp /sdcard/Android/data/com.mihir.tvhome/files/rd_token.txt
Remove-Item $tmp -Force
'Token stored on the TV. The chip updates within a few minutes (or after the launcher restarts).'
