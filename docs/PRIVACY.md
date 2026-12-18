# Keeping personal data out of the repo

What the project already does: PC chips ship empty, the TV address comes from `$env:TV_ADDR`, signing keys, screenshots, device dumps, APKs
and tokens are git-ignored, and nothing is ever sent anywhere except Real-Debrid (with your own token) and the public Torrentio manifest.

## Before every commit
1. Create your private deny-list **outside the repo** (default `%USERPROFILE%\.tv-home-plus-denylist.txt`, or point `$env:TVHP_DENYLIST` at it). One term per line:
   your Windows user name, PC names, TV/router addresses and MACs, Wi-Fi name, device serial, any name or handle you don't want public.
2. Run `scripts\check-privacy.ps1`. It looks at exactly what git would publish (tracked + untracked, minus ignored) and fails on deny-list
   terms (text and raw bytes), unexpected IPs, MACs, e-mails, tokens, home-directory paths, and `.apk/.zip/.keystore` files.
3. Install it as a local hook so a leak blocks the commit (hooks are not part of the repo):
   ```powershell
   Set-Content .git\hooks\pre-commit -Encoding ascii "#!/bin/sh`npowershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-privacy.ps1 || exit 1"
   ```

## Things the scripts cannot know
- **Commit identity.** Git stamps every commit with `user.name` / `user.email`. Use a GitHub noreply address (Settings > Emails, "Keep my email private") and check `git config user.email`.
- **LICENSE name.** Whatever you put there is public.
- **Screenshots** of a real home screen show clock, track names, PC names, Wi-Fi state. Keep them out (they are ignored) or blur them.
- **Package lists** show which firmware region the TV has (the UK Freeview list). Delete that file if you don't want to say.
- **History is forever.** If something personal ever gets committed, deleting it later does not remove it from history; rewrite history before pushing, or start the repo fresh.

## Where your own settings live

- `launcher/local.config.txt` (PC names, IPs, MACs, Real-Debrid chip on/off): git-ignored, created by `scripts\install.ps1`, and refused by `check-privacy.ps1` if it ever gets staged. `TVHP_LOCAL_CONFIG` can point to a file outside the repo.
- The Real-Debrid token: only on the TV (`/sdcard/Android/data/com.mihir.tvhome/files/rd_token.txt`).
- `launcher/debug.keystore`: generated locally, git-ignored.

## Screenshots

Only screenshots made with `launcher\build.ps1 -Demo` belong in `docs/img/`. A screenshot of a real home screen shows PC names, the Wi-Fi name, IPs and your downloads. `check-privacy.ps1` refuses images anywhere else; look at each image yourself before committing.
