# GIF Fixer

An Android app (Android 11+) that fixes two kinds of broken saves:

- **GIFs saved as `.jpg`/`.jpeg`**, such as from the Reddit app: renamed to `.gif`.
- **Videos that won't play**, such as GIFs saved by the Twitter app. They are MP4s whose frames
  have uneven lengths (Twitter's muxer counts time in 1/100 s, so 30 fps frames last 3 or 4 ticks).
  Some galleries show them as a gray square at 0:00 and the player says "unsupported file type",
  though VLC plays them. The fix first rewrites the file's timing (every frame the same length,
  a finer clock); the video data is copied byte for byte. Then, per the setting:
  - **GIF** (default): a looping GIF is saved next to it and the MP4 goes to the trash.
    Every frame is stored whole with its own 256 colors; GIFs are much larger than the MP4.
  - **MP4**: the repaired video replaces the original. Small, but it plays as a video.
  - **WebP**: a looping animated WebP is saved next to it and the MP4 goes to the trash. Each
    frame is a still WebP at quality 90 (Android can't make animated WebPs itself, so the app puts
    the stills together). On the test files it matched the GIF's quality at 1/3 to 1/9 the size.
  - **Choose each time**: tapping Fix shows "Save as: GIF / MP4 / WebP". Fix all saves as GIFs.

  Either way the fixed file gets the original's dates back, so it keeps its gallery spot.

Each file shows where it came from: Reddit (an `RDT_` file name or a Reddit folder), Twitter
(a Twitter or X folder), or Other. The file's contents aren't used, since Twitter's video tag
also shows up on Twitter videos saved through other apps.

- **Uneven** means frame lengths more than 10% apart. Phone recordings with no sound vary by
  about 1%, so they aren't flagged for it. **Ignore** (under Fix) takes a video found by mistake
  off the list; **Settings > Ignored files** lists those and can unignore them.
- **Thumbnails** of broken videos come from a repaired copy, deleted right after. A video that
  still can't be read shows a broken-video icon.
- **Video scanning stays fast.** Only videos Android couldn't read (no length on record), plus any
  in a Twitter folder, are opened, and only their index (a few KB) is read.

- **Detection** reads the first 6 bytes of each JPG. Every GIF starts with `GIF87a`/`GIF89a`,
  so file size doesn't matter and real photos are never flagged.
- **Renaming** goes through Android's media database (MediaStore), not the raw file system.
  The existing gallery entry is updated in place, so each GIF keeps its date and position
  in the gallery. Android asks once per batch: "Allow GIF Fixer to modify N photos?"
- **Fixed tab** lists every fixed file, its old name, its folder, and whether the dates were kept.
  Tap any entry to open it.
- **Settings** (gear icon) holds save alerts, the Undo button for the Fixed tab (off by
  default; it puts a fixed file back as it was), the save format, and Ignored files.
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
    .\release.ps1 -NoBump -Notes "..."                # version.properties already set

The script bumps `version.properties`, builds a signed APK, commits, tags, pushes, and creates
the GitHub release. Needs `gh` signed in, JDK 17+, and the Android SDK at `%USERPROFILE%\Android\Sdk`.

## Signing key — back it up
Releases are signed with the key in `%USERPROFILE%\Android\keystores\giffixer\`, which is not in git.
Android only accepts an update signed with the same key. If the key is lost, the app has to be
uninstalled and installed again, and its Fixed list is lost with it. Keep a copy of that folder
somewhere safe.
