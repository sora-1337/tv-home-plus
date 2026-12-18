# Shared helpers for the scripts in this repo. Dot-source it:  . "$PSScriptRoot\..\lib.ps1"

function Get-Adb {
  $a = (Get-Command adb -ErrorAction SilentlyContinue).Source
  if (-not $a) {
    $a = (Get-ChildItem "$env:LOCALAPPDATA\Microsoft\WinGet\Packages" -Recurse -Filter adb.exe -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
  }
  if (-not $a) { throw 'adb not found. Install it:  winget install Google.PlatformTools' }
  $a
}

function Connect-Tv([string]$adb, [string]$tv) {
  if ([string]::IsNullOrWhiteSpace($tv)) { throw 'Set the TV address: $env:TV_ADDR = "192.168.x.x:5555" (or pass -Tv).' }
  & $adb connect $tv | Out-Null
  $state = "$(& $adb -s $tv get-state 2>&1)"
  if ($state -notmatch 'device') { throw "TV not reachable over adb ($state). Check network debugging is on and the address is right." }
}

# Disable (or re-enable) every package named in a text file, one per line. '#' starts a comment.
function Set-PackagesEnabled([string]$adb, [string]$tv, [string]$listFile, [bool]$enable) {
  foreach ($line in Get-Content $listFile) {
    $pkg = ($line -replace '#.*', '').Trim()
    if (-not $pkg) { continue }
    if ($enable) { & $adb -s $tv shell pm enable $pkg }
    else         { & $adb -s $tv shell pm disable-user --user 0 $pkg }
  }
}
