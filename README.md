# LinkGrab

Paste a link, grab the video, audio or photos, keep them. LinkGrab is an Android app with a loud, sticker-style
design that downloads from Instagram, YouTube, TikTok and many other sites, straight from the share sheet.

<!-- Add screenshots with tools/capture-screenshot.sh, then uncomment:
![Home](docs/screenshots/home.png) ![Photos](docs/screenshots/photos.png) ![Library](docs/screenshots/library.png)
-->

## What it does

- **Video and audio** from the links you share to it (MP4, and MP3 or M4A), at the quality ceiling you choose.
- **Photos.** Instagram posts and carousels, Pinterest pins and direct image links, with a slide picker. X, TikTok
  photo posts and Reddit galleries are tried through gallery-dl. Saved to `Pictures/LinkGrab`.
- **Fast.** The title and thumbnail show up almost immediately; downloads resume after the app is closed.
- **Library** with search, favorites, a built-in player, and delete with confirmation.
- **Careful with your data:** a Wi-Fi-only switch and a size limit per download.
- **Updates itself:** yt-dlp updates weekly in the background, and the app can update itself from GitHub releases.

## Install

1. Open the [latest release](https://github.com/dev-roba/LinkGrab/releases/latest).
2. Download the APK for your phone:
   - `…-arm64-v8a.apk`: most phones made since about 2017. Smallest, recommended.
   - `…-armeabi-v7a.apk`: older 32-bit phones.
   - `LinkGrab-vX.Y.Z.apk`: works on both, roughly twice the size.
3. Open it and allow "Install unknown apps" for your browser when Android asks.

Checksums are listed in each release's notes. After the first install the app updates itself:
Settings → Check for app updates.

LinkGrab needs Android 8.0 or newer. It is not on the Play Store, because Google does not allow downloaders there.

## Build from source

```bash
git clone https://github.com/dev-roba/LinkGrab.git && cd LinkGrab
echo "sdk.dir=$HOME/Android/Sdk" > local.properties     # JDK 17 and Android SDK 36 required
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Releases are built and published by `tools/publish-release.sh` (or by tagging `vX.Y.Z` on GitHub); see
[docs/RELEASING.md](docs/RELEASING.md).

## How it works

| Piece | What it does |
|-------|--------------|
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) via [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) | Finds and downloads video and audio. Also exposes the photos of Instagram and Pinterest posts. |
| [gallery-dl](https://github.com/mikf/gallery-dl) | Fallback photo engine for sites yt-dlp cannot read. Runs inside the same embedded Python. |
| FFmpeg | Merges streams and converts audio. |
| `MediaStore` | Saves to `Movies`, `Music` and `Pictures` under `LinkGrab` without storage permissions. |

More detail: [docs/PHOTOS.md](docs/PHOTOS.md), [AGENTS.md](AGENTS.md).

## Credits and licenses

LinkGrab stands on yt-dlp (Unlicense), youtubedl-android (GPL-3.0), gallery-dl (GPL-2.0, run as a separate
process), FFmpeg and the libraries listed in `gradle/libs.versions.toml`. gallery-dl's license text, and those of
the Python packages it needs, ship inside the app bundle (`app/src/main/assets/gallery-dl-bundle.zip`, `licenses/`).
This repository does not yet declare its own license; add a `LICENSE` file before accepting contributions.

Please only download content you have the right to save.
