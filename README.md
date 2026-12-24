<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="SDM Mobile App Icon" width="96" height="96" />
</p>

<h1 align="center">SDM Mobile (Smart Download Manager for Android)</h1>

<p align="center">
  <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest">
    <img src="https://img.shields.io/github/v/release/nischalneupane0/sdm-mobile?label=Latest%20Release&color=3584e4&style=for-the-badge" alt="Latest Release" />
  </a>
  <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest/download/sdm-mobile-v1.2.2-arm64-v8a.apk">
    <img src="https://img.shields.io/badge/Quick%20Download-arm64--v8a%20(21.8%20MB)-22c55e?style=for-the-badge&logo=android&logoColor=white" alt="Quick Download arm64-v8a APK" />
  </a>
  <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest/download/sdm-mobile-v1.2.2-armeabi-v7a.apk">
    <img src="https://img.shields.io/badge/Download-armeabi--v7a%20(19.9%20MB)-64748b?style=for-the-badge&logo=android&logoColor=white" alt="Download armeabi-v7a APK" />
  </a>
</p>

A fast, privacy-first **Kotlin + Jetpack Compose** Android download manager modeled after [SDM Desktop](https://github.com/nischalneupane0/sdm). Download **videos, playlists, music, apps (APKs), archives, PDFs, and embedded webpage videos** at full bandwidth straight from Android's Share Sheet or by pasting any link.

## Quick Download

<table>
  <tr>
    <td align="center" width="84">
      <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest/download/sdm-mobile-v1.2.2-arm64-v8a.apk">
        <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="SDM Mobile" width="64" height="64" />
      </a>
    </td>
    <td>
      <strong>SDM Mobile v1.2.2</strong><br/>
      <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest/download/sdm-mobile-v1.2.2-arm64-v8a.apk"><strong>⬇ Quick Download APK (arm64-v8a, recommended)</strong></a> · ~21.8 MB<br/>
      <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest/download/sdm-mobile-v1.2.2-armeabi-v7a.apk">Download APK (armeabi-v7a, older 32-bit phones)</a> · ~19.9 MB<br/>
      <a href="https://github.com/nischalneupane0/sdm-mobile/releases/latest">All release files &amp; <code>SHA256SUMS</code></a>
    </td>
  </tr>
</table>

## Features

- **Android Share Sheet & Direct Share**: Appears in the top Direct Share row (**Download with SDM**) when tapping **Share** in YouTube, Facebook, Instagram, WhatsApp, TikTok, X, Reddit, or any browser.
- **Full 4K / 2K / 1080p60 / MP3 Extraction**: Powered by `yt-dlp` + bundled upstream **QuickJS** (`libqjs.so`) for YouTube EJS signature solving + **FFmpeg** + **aria2c**, with automatic `yt-dlp` self-updates on startup and exact MB size estimation/probing.
- **Maximum Bandwidth (32x Default)**:
  - Up to **32x parallel connections** (`8x / 16x / 32x` configurable in Settings) via tuned `aria2c` (`--concurrent-fragments`, `--force-ipv4` with VPN/DNS fallback) and a work-stealing multi-connection HTTP range engine for direct files.
  - Holds `PARTIAL_WAKE_LOCK` + `WIFI_MODE_FULL_LOW_LATENCY` inside a `dataSync` Foreground Service (`stopWithTask="false"`) so downloads continue at full speed in the background and with the screen locked.
- **True Byte-Level Pause / Resume / Retry / Redownload**:
  - `aria2c` 1-second resume checkpoints (`--auto-save-interval=1 --always-resume=true`) + cached `info.json` (`--load-info-json`) for near-instant resume without re-scraping.
  - Persistent chunk tracking (`done_chunks.txt`) for resumable multi-connection direct file downloads.
- **Playlist Support**: Automatically detects playlist links (`youtube.com/playlist?list=...`) or lets you switch any `watch?v=...&list=...` video to **Load Full Playlist** with thumbnails, per-video checkboxes, quality presets, and queued concurrency (up to 3 simultaneous downloads).
- **Smooth HW/SW Instant-Seek Video Playback**: Prioritizes hardware-accelerated codecs (`H.264 → H.265 → VP9 → AV1` + `AAC`) and remuxes MP4 with `-fflags +genpts -avoid_negative_ts make_zero -max_interleave_delta 0 -movflags +faststart` for lag-free playback and instant scrubbing on MX Player, MI Video, VLC, and Gallery.
- **Built-in Browser Video Sniffer**: Open any JavaScript-rendered or verification-gated webpage in SDM's built-in browser, tap Play, and SDM intercepts `.m3u8`, `.mpd`, `.mp4`, `.webm`, `.mkv`, and `.mp3` streams for 1-tap downloading.
- **Live File Renaming**: Rename files right inside the Download Options sheet before starting **or** while actively downloading without interrupting progress.
- **Configurable Storage & Default Video Opener**:
  - Save to `Downloads/SDM` or pick **any folder** via Android's Storage Access Framework.
  - Choose a **Default Video Opener** (with real app icons for every installed video player) or use per-video **Open with…** from any completed card's `⋮` menu.
- **Live Lock-Screen Notifications**: Immediate foreground notifications showing percentage, `MB/s` / `KB/s` speed, ETA, progress bar, and a **Pause** button.
- **Privacy & Zero-Leak Security**:
  - Strict **per-site isolated cookies** (`filesDir/cookies/<site>.txt`) — Instagram cookies are only ever sent to `instagram.com`, YouTube cookies only to `youtube.com`, etc.
  - `android:allowBackup="false"`, WebView `allowFileAccess = false` / `allowContentAccess = false`, zero telemetry, zero third-party servers, and 1-tap **Clear Saved Logins** in Settings.

## Tech Stack

- **Language**: Kotlin 2.1.0 (JVM 17)
- **UI**: Jetpack Compose + Material 3 (Dark SDM theme + live Canvas speed sparkline)
- **Media Engine**: [`io.github.junkfood02.youtubedl-android:0.18.1`](https://github.com/JunkFood02/youtubedl-android) (`yt-dlp`, upstream `QuickJS`, `FFmpeg`, `aria2c`)
- **Min SDK**: Android 8.0 (API 26) · **Target / Compile SDK**: Android 15 (API 35)

## Project Structure

```text
sdm-mobile/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/
        │   ├── mipmap-xxxhdpi/ic_launcher.png
        │   ├── values/{strings.xml, themes.xml}
        │   └── xml/shortcuts.xml
        └── java/com/sdm/mobile/
            ├── SdmApp.kt                       # Engine init, QuickJS path, yt-dlp auto-update, Direct Share
            ├── model/Models.kt                 # VideoInfo, PlaylistEntry, VideoQuality, DownloadTask
            ├── extract/VideoExtractor.kt       # Direct probe, yt-dlp + QuickJS, playlist & HTML sniffer
            ├── storage/
            │   ├── StoragePreferences.kt       # SAF folder picker, 32x connections, default video opener
            │   └── CookieStore.kt              # Per-site isolated Netscape cookie store
            ├── download/
            │   ├── DownloadRepository.kt       # Non-blocking JSON history + live speed samples
            │   └── DownloadService.kt          # Foreground service, aria2c/HTTP engine, notifications
            └── ui/
                ├── MainActivity.kt             # Dashboard, sparkline, tabs, cards, settings & player picker
                ├── ShareActivity.kt            # Floating Share Sheet popup
                ├── QualityPickerSheet.kt       # Single video, direct file & playlist options sheet
                ├── CookieLoginActivity.kt      # Sandboxed in-app WebView login with Android Autofill
                ├── WebSnifferActivity.kt       # Built-in browser media sniffer
                └── theme/Theme.kt              # SDM dark Material 3 theme
```

## Build from Source

1. Clone this repository and open it in **Android Studio** (JDK 17+ and Android SDK 35), or build via Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
2. Install on a connected Android device:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

## License

GPL-3.0-only
