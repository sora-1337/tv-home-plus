<#
.SYNOPSIS
  One-screen review of what would be committed: sizes per folder, binaries, the privacy check, and open decisions.
  Shows no code. Run it before the first commit and before every push.
#>
param([switch]$Build)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot\..").Path
Set-Location $root
$files = @(git ls-files -co --exclude-standard) | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Leaf) }
$bin = '\.(jpg|jpeg|png)$'
$rows = $files | ForEach-Object {
  $f = Get-Item -LiteralPath $_
  $top = if ($_ -match '[\\/]') { ($_ -split '[\\/]')[0] } else { '(root)' }
  $lines = if ($_ -match $bin) { 0 } else { @(Get-Content -LiteralPath $_).Count }
  [pscustomobject]@{ Top = $top; Kind = $(if ($_ -match $bin) { 'image' } else { 'text' }); KB = $f.Length / 1KB; Lines = $lines }
}
Write-Host ("tv-home-plus: {0} files would be committed ({1:N1} MB), {2} commits so far" -f $files.Count, (($rows | Measure-Object KB -Sum).Sum / 1024), ((git rev-list --all --count 2>$null) -join ''))
Write-Host ''
$rows | Group-Object Top | Sort-Object Name | ForEach-Object {
  "{0,-16} {1,3} files {2,7:N0} lines {3,8:N0} KB" -f $_.Name, $_.Count, ($_.Group | Measure-Object Lines -Sum).Sum, ($_.Group | Measure-Object KB -Sum).Sum
}
Write-Host ''
$img = @($rows | Where-Object Kind -eq 'image')
Write-Host ("binaries: {0} images ({1:N1} MB, wallpapers, credited in launcher/WALLPAPER-CREDITS.md); no apk/zip/keystore: {2}" -f $img.Count, (($img | Measure-Object KB -Sum).Sum / 1024), (-not ($files -match '\.(apk|zip|keystore|jks)$')))
Write-Host ''
Write-Host 'privacy check:'; & powershell -NoProfile -File "$PSScriptRoot\check-privacy.ps1" | ForEach-Object { "  $_" }
$priv = $LASTEXITCODE
if ($Build) {
  Write-Host ''; Write-Host 'compile check:'
  $sdk = if ($env:ANDROID_SDK_DIR) { $env:ANDROID_SDK_DIR } else { Join-Path $root 'sdk' }
  if (-not (Test-Path "$sdk\build-tools\34.0.0")) { Write-Host '  skipped: Android SDK not found (set $env:ANDROID_SDK_DIR)' }
  else {
    $o = & powershell -NoProfile -File "$root\launcher\build.ps1" 2>&1 | Select-Object -Last 1; "  $o"
  }
  Remove-Item "$root\launcher\build", "$root\launcher\debug.keystore" -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host ''
Write-Host 'still your call:'
$lic = Get-Content LICENSE -Raw
$todo = 0
if ($lic -match '\[YOUR NAME HERE\]') { Write-Host '  [ ] LICENSE still says [YOUR NAME HERE]'; $todo++ } else { Write-Host '  [x] LICENSE has a name (it becomes public)' }
$em = (git config user.email); $nm = (git config user.name)
Write-Host ("  [?] commits will be signed as: {0} <{1}>  (public once pushed; use a noreply address)" -f $nm, $em)
if ($files -match 'disabled-freeview-uk') { Write-Host '  [?] device-notes/.../disabled-freeview-uk.txt tells people the TV is a UK model' }
if (Select-String -Path 'launcher/src/com/mihir/tvhome/MainActivity.java' -Pattern 'torrentio' -Quiet) { Write-Host '  [?] code mentions Real-Debrid + Torrentio (ties your handle to those services)' }
if (git remote) { Write-Host ("  [?] remote(s): {0}" -f ((git remote) -join ', ')) } else { Write-Host '  [x] no remote yet: nothing can be pushed by accident' }
Write-Host ''
if ($priv -ne 0) { Write-Host 'VERDICT: do NOT commit yet (privacy check failed).' -ForegroundColor Red; exit 1 }
elseif ($todo) { Write-Host "VERDICT: safe content-wise; $todo item(s) to fill in before committing." -ForegroundColor Yellow }
else { Write-Host 'VERDICT: ready to commit.' -ForegroundColor Green }