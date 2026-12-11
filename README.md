# GIF Fixer

An Android app (Android 11+) that finds GIFs saved with a `.jpg`/`.jpeg` name, such as from the
Reddit app, and renames them to `.gif`.

- **Detection** reads the first 6 bytes of each JPG. Every GIF starts with `GIF87a`/`GIF89a`,
  so file size doesn't matter and real photos are never flagged.
- **Renaming** goes through Android's media database (MediaStore), not the raw file system.
  The existing gallery entry is updated in place, so each GIF keeps its date and position
  in the gallery. Android asks once per batch: "Allow GIF Fixer to modify N photos?"
- **Fixed tab** lists every fixed file, its old name, its folder, and whether the dates were kept.
  Tap any entry to open it.
- **Alerts (optional)** show a notification a few seconds after a GIF is saved as a JPG.
  Tapping it opens the app straight to the Allow prompt. This uses WorkManager content
  triggers, so nothing runs in the background between saves.

- **Updates itself.** When a newer GitHub release is out, an "Update available" card shows up.
  Tap Update to download and install it. Android asks once to allow installs from GIF Fixer.

## Install on your phone
Open this link on the phone (it always gets the newest version):

https://github.com/tranquilbubbles7-ux/giffixer/releases/latest/download/GifFixer.apk

If Android blocks it, allow "Install unknown apps" for your browser. Then open GIF Fixer,
tap **Allow access**, and choose **Allow all**.

## Release an update (on the PC)
    .\release.ps1 -Notes "What changed"              # 1.0.0 -> 1.0.1
    .\release.ps1 -Bump minor -Notes "New feature"    # 1.0.1 -> 1.1.0

The script bumps `version.properties`, builds a signed APK, commits, tags, pushes, and creates
the GitHub release. Needs `gh` signed in, JDK 17+, and the Android SDK at `%USERPROFILE%\Android\Sdk`.

## Signing key — back it up
Releases are signed with the key in `%USERPROFILE%\Android\keystores\giffixer\`, which is not in git.
Android only accepts an update signed with the same key. If the key is lost, the app has to be
uninstalled and installed again, and its Fixed list is lost with it. Keep a copy of that folder
somewhere safe.
