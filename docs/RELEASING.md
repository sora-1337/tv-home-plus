# Releasing

A checklist for cutting a release. The point is that nothing personal leaves this machine.

## Before the first public commit

1. `LICENSE`: replace `[YOUR NAME HERE]` in the modifications line. It is your decision how you are credited.
2. Git identity for this repo: `git config user.name` / `user.email` decide what every commit shows. A GitHub noreply address keeps your real e-mail private.
3. `device-notes/philips-tpm191e/disabled-freeview-uk.txt` reveals that the TV was sold in the UK. Keep it or drop it.
4. Mentioning Real-Debrid and Torrentio ties the project to those services. That is fine, but it is a choice.

## Every release

```powershell
.\scripts\review.ps1 -Build          # file counts, privacy check, compile check, open decisions, one VERDICT line
.\scripts\check-privacy.ps1          # also runs from the pre-commit hook
.\scripts\install.ps1 -DryRun -Demo  # walk through the installer without touching anything
```

Then look at every image in `docs/img/` yourself. They come from `launcher\build.ps1 -Demo` and must show only invented names and addresses.

```powershell
git add -A
git commit -m "Release vX.Y.Z"
git tag vX.Y.Z
git push origin main --tags     # only when you are ready to publish
```

Update `docs/CHANGELOG.md` and `versionName` / `versionCode` in `launcher/AndroidManifest.xml` first.

## Attaching an APK: probably not

An APK is signed with a locally generated, git-ignored `debug.keystore`. Someone who installs your APK and later builds their own cannot update over it (different key), and a demo build looks like a real one from the outside. Releasing the source plus `build.ps1` is cleaner: everyone builds with their own key and their own `local.config.txt`.

## Retaking the screenshots

1. `.\launcher\build.ps1 -Demo -Install` (copy your existing `debug.keystore` into `launcher/` first, or the TV refuses the update).
2. Capture with `adb shell screencap -p`, keep raw files outside the repo.
3. Rebuild the real version straight away: `.\launcher\build.ps1 -Install`.