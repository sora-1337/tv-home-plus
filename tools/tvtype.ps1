<#
.SYNOPSIS
  Type text into whatever field is focused on the TV, from this PC. No overlay on the TV, so nothing there can break.

.EXAMPLES
  .\tvtype.ps1 "hello world"          type the text
  .\tvtype.ps1 "search term" -Enter   type, then press Enter
  .\tvtype.ps1 -Secure                prompt for hidden text (passwords; stays out of shell history)
  .\tvtype.ps1 -Clipboard             type whatever is on the PC clipboard
  .\tvtype.ps1 "a b" -DryRun          show what would be sent, send nothing

  Open the on-screen keyboard / focus the text box on the TV first.
  Limits: ASCII only (Android 'input text' can't send ä/ö/emoji), and a literal "%s" can't be typed.
#>
param(
  [Parameter(Position = 0)][string]$Text,
  [switch]$Enter,
  [switch]$Secure,
  [switch]$Clipboard,
  [switch]$DryRun,
  [string]$Tv = $env:TV_ADDR
)
$ErrorActionPreference = 'Stop'

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) {
  $adb = (Get-ChildItem "$env:LOCALAPPDATA\Microsoft\WinGet\Packages" -Recurse -Filter adb.exe -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
}
if (-not $adb) { throw 'adb not found. Install Google.PlatformTools with winget.' }

if ($Secure) {
  $sec = Read-Host 'Text to type on the TV (hidden)' -AsSecureString
  $Text = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
} elseif ($Clipboard) {
  $Text = Get-Clipboard -Raw
  if ($Text) { $Text = $Text.TrimEnd("`r", "`n") }
}
if ([string]::IsNullOrEmpty($Text)) { throw 'Nothing to type.' }
if ($Text -match '[^\x20-\x7E]') { throw "Text has non-ASCII characters; 'input text' can't send those. Remove them or type them with the remote." }
if ($Text -match '%s') { Write-Warning "A literal '%s' will be typed as a space." }

# `input text` treats %s as a space and splits on real spaces, so spaces become %s.
# Wrap in single quotes for the TV's shell and escape any single quote inside.
$cmds = New-Object System.Collections.Generic.List[string]
$chunk = 40
for ($i = 0; $i -lt $Text.Length; $i += $chunk) {
  $part = $Text.Substring($i, [Math]::Min($chunk, $Text.Length - $i))
  $esc = $part.Replace("'", "'\''").Replace(' ', '%s')
  $cmds.Add("input text '$esc'")
}
if ($Enter) { $cmds.Add('input keyevent KEYCODE_ENTER') }

if ($DryRun) { "Would send $($Text.Length) characters in $($cmds.Count) command(s):"; $cmds | % { "  $_" }; return }

& $adb connect $Tv | Out-Null
($cmds -join "`n") | & $adb -s $Tv shell | Out-Null
"typed $($Text.Length) characters" + $(if ($Enter) { ' + Enter' } else { '' })
