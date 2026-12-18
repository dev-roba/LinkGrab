# Photos (and how gallery-dl fits in)

LinkGrab can save the photos in a post, not just videos. Pick **PHOTOS** on the preview card, tick the slides you
want (all are ticked by default) and tap **SAVE n PHOTOS**. They land in `Pictures/LinkGrab`.

## How a link is resolved

`ImageResolver.resolve()` tries these in order and stops at the first that finds something:

| Link | Order |
|------|-------|
| Direct image URL (`.jpg`, `.png`, `.webp`, ...) | used as is |
| Instagram, Pinterest | yt-dlp, then gallery-dl, then the page's `og:image` |
| Everything else (X, TikTok photo posts, Reddit, ...) | gallery-dl, then yt-dlp, then the page's `og:image` |

* **yt-dlp** is run with `--dump-json --ignore-no-formats-error --ignore-errors`. Without that flag yt-dlp refuses any
  post that contains a photo ("There is no video in this post" / "No video formats found"). With it, every slide comes
  back with its photo candidates in `thumbnails`; the largest is used. Login and API changes are handled by yt-dlp,
  and the app's weekly yt-dlp update keeps that current.
* **gallery-dl** runs inside the Python 3.8 that youtubedl-android already ships (`libpython.so -m gallery_dl -j`),
  from a zip in `app/src/main/assets/`. It only prints the file URLs (`-j`); the app downloads them itself.
* Downloads are plain HTTPS GETs with a `Referer`. If a signed CDN link has expired (HTTP 403/404/410) the post is
  looked up once more and the fresh link is used.

An Instagram `/p/` link is checked for photos *first*, because it can be a photo, a carousel or a video. Any other
link that fails as a video with "no video" / "unsupported URL" is retried as a photo post automatically.

Instagram needs the login cookies from Settings for most posts. When it fails the error shows a
**FIX INSTAGRAM LOGIN** button.

## Updating gallery-dl

The bundle is built, not hand-edited:

```bash
tools/build-gallery-dl-bundle.sh            # newest gallery-dl
tools/build-gallery-dl-bundle.sh 1.32.22    # a specific version
```

It downloads gallery-dl plus the pure-Python wheels it needs (resolved for Python 3.8), replaces `certifi` with a
stub that uses the CA file the host app already provides, keeps every license text under `licenses/`, and writes
`gallery-dl-bundle.zip` and `gallery-dl-bundle.version`. Commit both. The app copies the zip to app storage the first
time it sees a new version.

## Licensing

gallery-dl is GPL-2.0, `requests` is Apache-2.0, `urllib3`, `charset-normalizer` are MIT and `idna` is BSD. Their
license texts ship inside the bundle (`licenses/`). gallery-dl runs as a separate process and is not linked into the
app. youtubedl-android is itself GPL-3.0, so keep this repository public and keep the notices if you distribute APKs.

## Troubleshooting

* `adb logcat -s LinkGrab` shows "photo lookup via GALLERY_DL failed ..." lines with the reason.
* gallery-dl's own error output is kept in `cacheDir/gallery-dl-stderr.txt` after each run.
* Nothing found on X/TikTok: update the bundle (sites change often) and update yt-dlp from Settings.

## Known limits

* Video slides in a carousel are shown dimmed; save them with the VIDEO tab.
* Photos are saved one by one. If the app is killed mid-way, already-saved photos are saved again on resume.
* Instagram photos are the best-tested path (verified against yt-dlp's real extractor code). X and TikTok depend on
  gallery-dl and on those sites not changing.
