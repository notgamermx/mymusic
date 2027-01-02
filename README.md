<p align="center">
  <img src="assets/branding/mymusic-logo.svg" alt="MyMusic Logo" width="96" height="96">
</p>

<h1 align="center">MyMusic</h1>

<p align="center">
  A free, open-source, ad-free music player for <strong>Android</strong> and <strong>Windows</strong> built with Kotlin Multiplatform &amp; Compose Multiplatform.
</p>


<p align="center">
  <a href="https://github.com/notgamermx/mymusic/releases/latest">
    <img src="https://img.shields.io/github/v/release/notgamermx/mymusic?label=release" alt="Latest release">
  </a>
  <a href="https://github.com/notgamermx/mymusic/releases">
    <img src="https://img.shields.io/github/downloads/notgamermx/mymusic/total" alt="Downloads">
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84" alt="Android 8.0 or later">
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/notgamermx/mymusic" alt="Licence">
  </a>
</p>

<p align="center">
  <a href="https://notgamermx.github.io/mymusic/">Website</a> &bull;
  <a href="https://github.com/notgamermx/mymusic/releases">Releases</a> &bull;
  <a href="https://github.com/notgamermx/mymusic/issues">Report an Issue</a> &bull;
  <a href="LICENSE">GPL-3.0 License</a>
</p>

---

## Features

- **Stream & Discover** — Search and play music from supported public sources (Audius, Piped) with zero ads or forced accounts.
- **Offline Playback** — Download tracks locally so your music keeps playing without an internet connection.
- **Synced Live Lyrics** — Follow along line-by-line with timed lyrics inside the player.
- **Import Liked Songs** — Bring your existing favorites over with the built-in song importer.
- **Customizable Themes** — Choose from multiple surface palettes (Studio Slate, OLED Black, Nordic Carbon, Warm Espresso, Daylight Paper), custom accent colors, and player styles.
- **Cross-Platform** — Shared Kotlin Multiplatform core for Android (`.apk`) and Windows Desktop (`.exe` / `.msi`).
- **Built-in Updater** — Checks GitHub Releases directly from the app and downloads platform-appropriate updates.

## Download

Get the latest release from the [MyMusic Website](https://notgamermx.github.io/mymusic/) or [GitHub Releases](https://github.com/notgamermx/mymusic/releases):

- **Android:** Download `MyMusic-<version>-android.apk` and open it to install (you may need to allow installs from your browser).
- **Windows:** Download the `.exe` or `.msi` installer (Windows 10 / 11, 64-bit).

## Building from Source

### Prerequisites

- **JDK 17**
- **Android SDK** (only required for building `:androidApp`)

### Commands

```bash
# Run shared unit tests
./gradlew :shared:allTests

# Build Android debug APK
./gradlew :androidApp:assembleDebug

# Run Windows / Desktop app
./gradlew :desktopApp:run

# Package Windows EXE & MSI installers
./gradlew :desktopApp:packageReleaseExe :desktopApp:packageReleaseMsi
```

On Windows PowerShell / CMD, use `.\gradlew.bat` instead of `./gradlew`.

## Publishing a Release

The [Publish Version](.github/workflows/publish-version.yml) workflow builds the versioned Android APK and Windows EXE/MSI installers and attaches them to a GitHub Release automatically:

1. **Via Git tag:**
   ```bash
   git tag v1.1.0
   git push origin v1.1.0
   ```
2. **Manually:** Go to **Actions → Publish Version → Run workflow** and enter a version (e.g. `1.1.0` or `v1.1.0`; `1.1` is automatically normalized to `1.1.0`).

## Project Structure

```text
mymusic/
├── shared/        # Kotlin Multiplatform shared UI, player, lyrics, catalog & updater
├── androidApp/    # Android application entry point & resources
├── desktopApp/    # Compose Desktop (Windows) entry point & packaging config
├── website/       # GitHub Pages landing & download site
├── assets/        # Shared branding assets
└── .github/       # CI, website deployment, and release publishing workflows
```

## License

MyMusic is free software licensed under the [GNU General Public License v3.0](LICENSE).
