# GIF Fixer

Android app (Kotlin, Jetpack Compose, minSdk 30) that fixes broken saves on the phone:
GIFs saved as `.jpg` (renamed through MediaStore) and MP4s with uneven frame timing, such as
Twitter GIFs (index rewritten by `Mp4Fix.kt`). See README.md for how it works.

## Working rules

- **Releases:** for changes that can only be tested on the phone, publish the release without
  asking first. Run `.\release.ps1` (it builds, commits, tags, pushes and creates the GitHub
  release). Use `-NoBump` when `version.properties` is already set to the new version.
- **Stay in this folder:** don't run checks on or read files outside the project folder without
  asking first. (The Gradle build itself using the Android SDK and signing key is fine.)

## Notes

- `example/` holds test media from the phone. It is git-ignored and must never be committed
  or published. `Mp4FixTest` uses it and is skipped when it is missing.
- Unit tests: `.\gradlew.bat testDebugUnitTest`.
- The release key lives in `%USERPROFILE%\Android\keystores\giffixer\`, outside the repo.
