<#
.SYNOPSIS
  Fails (exit 1) if anything that is about to be committed looks personal: LAN addresses, MACs, e-mails, tokens, home paths,
  or any term from YOUR private deny-list. Run it before every commit; docs/PRIVACY.md shows how to install it as a hook.
.NOTES
  The deny-list is one term per line (PC names, your username, SSID, serials...). It must live OUTSIDE this repo:
  $env:TVHP_DENYLIST, or  %USERPROFILE%\.tv-home-plus-denylist.txt  (default).
#>
param([string]$Root = (Resolve-Path "$PSScriptRoot\..").Path)
$ErrorActionPreference = 'Stop'
Set-Location $Root
$deny = if ($env:TVHP_DENYLIST) { $env:TVHP_DENYLIST } else { Join-Path $env:USERPROFILE '.tv-home-plus-denylist.txt' }
$terms = @(); if (Test-Path $deny) { $terms = @(Get-Content $deny | ForEach-Object { $_.Trim() } | Where-Object { $_.Length -ge 3 }) }
else { Write-Warning "No private deny-list at ${deny}: only the generic patterns run. Create it (one term per line) for real protection." }

# what git would publish: tracked + untracked, minus ignored
$files = @(git ls-files -co --exclude-standard) | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Leaf) }
$okIp  = '^(1\.1\.1\.1|255\.255\.255\.255|0\.0\.0\.0|127\.0\.0\.1|192\.168\.1\.(1|20|50|60|77|90)|192\.168\.x\.x)$'
$okMac = '^(AA:BB:CC:DD:EE:(FF|01|02))$'
$bad = New-Object System.Collections.Generic.List[string]
foreach ($f in $files) {
  $b = [IO.File]::ReadAllBytes((Join-Path $Root $f))
  $l1 = [Text.Encoding]::GetEncoding(28591).GetString($b); $u16 = [Text.Encoding]::Unicode.GetString($b)
  foreach ($t in $terms) {
    if ($f -eq 'LICENSE' -and $t -like ('*so'+'ra-1337*')) { continue }   # the copyright line carries the author's chosen public handle on purpose
    if ($l1.IndexOf($t, [StringComparison]::OrdinalIgnoreCase) -ge 0 -or $u16.IndexOf($t, [StringComparison]::OrdinalIgnoreCase) -ge 0) { $bad.Add("$f : deny-list term '$t'") }
  }
  if ($f -match '(^|/)local\.config\.txt$') { $bad.Add("$f : local settings file must not be committed") }
  if ($f -match '\.(png|jpg|jpeg)$' -and $f -notmatch '^(docs/img/|launcher/res/|launcher/assets/)') { $bad.Add("$f : images belong in docs/img/ (demo-build screenshots only)") }
  if ($f -match '\.(jpg|jpeg|png|apk|zip|keystore|jks)$') { if ($f -match '\.(apk|zip|keystore|jks)$') { $bad.Add("$f : binary/secret file type must not be committed") }; continue }
  if ($f -in 'scripts/check-privacy.ps1','docs/PRIVACY.md') { continue }   # these describe the patterns, so they contain them
  $n = 0
  foreach ($line in ($l1 -split "`n")) {
    $n++
    foreach ($m in [regex]::Matches($line, '\b(?:\d{1,3}\.){3}\d{1,3}\b')) { if ($m.Value -notmatch $okIp) { $bad.Add("${f}:$n : IP address $($m.Value)") } }
    foreach ($m in [regex]::Matches($line, '\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\b')) { if ($m.Value -notmatch $okMac) { $bad.Add("${f}:$n : MAC address $($m.Value)") } }
    if ($line -match '[\w.+\-]+@[\w\-]+\.[A-Za-z]{2,}') { $bad.Add("${f}:$n : looks like an e-mail address") }
    if ($line -match '(?i)[A-Z]:\\Users\\|/Users/[^/\s]+/|/home/[^/\s]+/') { $bad.Add("${f}:$n : home-directory path") }
    if ($line -match '(?i)bearer\s+[A-Za-z0-9\-_\.]{20,}' -or $line -cmatch '\b(?=[A-Za-z0-9]*\d)(?=[A-Za-z0-9]*[A-Za-z])[A-Za-z0-9]{32,}\b') { $bad.Add("${f}:$n : looks like a token") }
  }
}
if ($bad.Count) { "PRIVACY CHECK FAILED ($($bad.Count)):"; $bad | Select-Object -First 40 | ForEach-Object { "  $_" }; exit 1 }
"Privacy check passed: $($files.Count) files, $($terms.Count) deny-list terms."