# Changelog

Each release's notes are taken from the section with its version number (see `tools/release-notes.sh`).

## 0.3.0

### New
- **Photos.** Save the pictures in a post: Instagram posts and carousels, Pinterest pins, direct image links and
  more. Pick PHOTOS on the preview, tick the slides you want, and they land in `Pictures/LinkGrab`.
  X, TikTok photo posts and Reddit galleries are tried through gallery-dl.
- **Instant previews.** The title and thumbnail now appear in about a second for YouTube, TikTok, Vimeo and most
  web pages, while the download engine is still starting.
- **Downloads survive.** Unfinished downloads are kept when the app closes and resume by themselves. Pause and
  Resume now continue the same download instead of creating a copy.
- **Fix buttons on errors.** A failed download now offers the likely fix: fix your Instagram login, update yt-dlp
  and retry, use mobile data once, or download again.
- **Wi-Fi only** setting, and a one-time prompt to let long downloads run in the background.
- **Library:** search, favorites (the star), a confirmation before deleting a file, and a photo filter.
- **Welcome screen** on first launch that explains the two permissions.
- **In-app updates.** Settings → Check for app updates downloads the new version, checks its checksum and opens
  the installer. A banner on Home appears when an update is ready.
- **Smaller downloads.** Releases now include a separate APK per phone type (about half the size of the single
  universal APK); the updater picks the right one automatically.

### Fixed
- "Download again" and "Open existing" in the already-downloaded dialog did nothing useful.
- Retry buttons created duplicate queue entries; pausing marked the download as failed.
- The yt-dlp auto-update switch was ignored, a failed update blocked retries for a day, and the weekly background
  update was never scheduled.
- Metadata was fetched twice for every download.

### Under the hood
- Removed dead code and the unused Room dependency; fixed a stale unit test.
- Photo lookup and update logic are covered by new unit tests.

## 0.2.0

First public release: the Bold Sticker design, video and audio downloads, share-sheet and quick-settings tile.
