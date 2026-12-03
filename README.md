# RAM-Efficient Android TV Launcher (`Home`)

A native, ad-free, RAM-efficient Android TV launcher built in Kotlin + XML (`ViewBinding` and `RecyclerView`) for 1 GB RAM Android TV devices such as the **Xiaomi MiTV-AXSO0** (`dangal`, Android 9 / API 28, 32-bit ARMv7, 720p).

## Key Features

- **Low-Memory Native Architecture**: Bounded `LruCache` artwork decoding, on-demand background `PackageManager` discovery, and `MediaPlayer` lifecycle bound strictly to the foreground resumed state (~22–45 MiB PSS).
- **Verified Live TV & IPTV Library (379 Channels)**:
  - Prioritizes Tamil news, Indian English news, Hindi news, business news, international news, and Tamil channels from `iptv-org` (`languages/tam.m3u`, `countries/in.m3u`, `categories/news.m3u`).
  - Strict validation pipeline (`scripts/validate-channels.py`): HLS manifest verification, master-to-media resolution, live segment downloads, ≥15-second FFmpeg audio/video decoding, non-static video frame verification, live playlist advance verification, channel deduplication, and backup stream tracking.
  - Native **Media3 / ExoPlayer** (`1.5.1`) playback with automatic backup URL fallback, digit channel tuning, D-pad channel switching, XMLTV EPG guide support, language/category/favorites/recents filtering, and **1080p YouTube Live embed** playback (with HLS fallback) in `PlayerActivity`.
  - Full-bleed glass channel poster cards with large logos and compact bottom captions (`channel_banner.xml`).
- **Apps, Inputs & Settings**:
  - Installed Leanback/Launcher app grid with favorites, recents, hide/show, move-to-front ordering, and search.
  - Runtime TV Input Framework (TIF) discovery (`InputSourceManager` + `InputActivity` `TvView`) for HDMI 1–3 (`HW5`–`HW7`), AV (`HW1`), Antenna TV (`HW16`), USB media, and screen mirroring.
  - Dual-pane native Settings & Diagnostics panel (`SettingsPanel`).
- **Live Wallpaper & Custom TV Screensaver (`DreamService`)**:
  - Silent 720p Neon Waves Miami live wallpaper loop with still-frame, gradient, custom photo import, and reduced-motion modes.
  - Built-in 5-minute idle screen + system-wide Android `LauncherDreamService` (`android.service.dreams.DreamService`) with day/night animated screensavers (`idle_day.mp4` / `idle_night.mp4`).
- **Wi-Fi-Gated LAN Phone Remote**:
  - On-demand `NanoHTTPD` local browser remote (`:8765`) with QR code + 6-digit PIN pairing, constant-time token verification, and top-bar Wi-Fi connection status indicator. Phone Remote activates only when Wi-Fi is connected.
- **4× Home Launcher Switch Shortcut**:
  - Pressing Home 4 times continuously within 2 seconds attempts to open Google TV Launcher (`com.google.android.tvlauncher`) when enabled.

## Build & Tools

Build with **JDK 17**, **Gradle 8.9**, and **Android SDK 35** (`minSdk = 28`, `targetSdk = 34`):

```bat
scripts\build-tv.bat
```

Or directly via Gradle:

```bat
gradle -p android-tv assembleDebug assembleRelease lintDebug testDebugUnitTest
```

### Channel Validation

Requires Python 3 and FFmpeg (`.tools/ffmpeg/package/ffmpeg.exe`):

```bat
python scripts/validate-channels.py --sync-assets
```

Use `--daily` to revalidate only when the snapshot is at least 24 hours old, and `--deploy` to push `verified_channels.json` to an ADB-connected debug build.

### ADB Deployment & Recovery

The Windows helper scripts in `scripts\` accept `TV_ADB` and `TV_SERIAL` environment overrides:

- `scripts\connect-tv.bat` / `scripts\update-tv.bat` / `scripts\launch-tv.bat`
- `scripts\set-default-launcher.bat --confirm`
- `scripts\restore-original-launcher.bat --confirm` (restores Google TV Launcher)
- `scripts\restore-flauncher.bat --confirm` (restores FLauncher)

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Channel sources & verification](docs/CHANNEL_SOURCES.md)
- [Device & firmware analysis](docs/DEVICE_ANALYSIS.md)
- [Feature status](docs/FEATURE_STATUS.md)
- [Installation](docs/INSTALLATION.md)
- [Performance measurements](docs/PERFORMANCE.md)
- [Phone remote API](docs/API.md)
- [Database schema](docs/DATABASE.md)
- [Recovery](docs/RECOVERY.md)
- [Testing](docs/TESTING.md)
- [User guide](docs/USER_GUIDE.md)
