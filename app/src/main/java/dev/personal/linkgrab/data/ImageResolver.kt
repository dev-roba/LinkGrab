package dev.personal.linkgrab.data

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dev.personal.linkgrab.ensureYoutubeDL

/**
 * "What photos are in this link?" Tries, in order of fit for the site:
 *  - yt-dlp with --ignore-no-formats-error (Instagram posts and carousels, Pinterest pins): photos come back as
 *    thumbnail candidates, so yt-dlp's own login/API handling and weekly updates do the hard work;
 *  - gallery-dl (X, TikTok photo posts, Reddit galleries, ...), when its bundle is present;
 *  - the page's own social-preview image as a last resort.
 * Blocking: call from a background thread.
 */
object ImageResolver {
    fun resolve(context: Context, url: String): ImageResolution {
        if (ImageFetcher.looksLikeImageUrl(url)) {
            return ImageResolution(listOf(ImageItem(url, url, 0, 0, false, 0)), null, null, "direct")
        }
        var firstFailure: Throwable? = null
        for (engine in ImageParsing.engineOrder(url)) {
            try {
                val result = when (engine) {
                    ImageParsing.Engine.YT_DLP -> viaYtDlp(context, url)
                    ImageParsing.Engine.GALLERY_DL -> if (GalleryDl.isAvailable(context)) GalleryDl.resolve(context, url) else continue
                    ImageParsing.Engine.PAGE -> viaPage(url)
                }
                if (result.items.isNotEmpty()) return result
            } catch (interrupted: InterruptedException) {
                throw interrupted
            } catch (failure: Throwable) {
                android.util.Log.w("LinkGrab", "photo lookup via $engine failed for $url", failure)
                if (firstFailure == null) firstFailure = failure
            }
        }
        throw firstFailure ?: IllegalStateException("No photos found at that link.")
    }

    private fun viaYtDlp(context: Context, url: String): ImageResolution {
        ensureYoutubeDL(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--dump-json")
            addOption("--ignore-no-formats-error")
            addOption("--ignore-errors")
            addOption("--no-warnings")
        }
        InstagramCookies.applyIfInstagram(url, context, request)
        return ImageParsing.parseYtDlpOutput(YoutubeDL.getInstance().execute(request).out)
    }

    private fun viaPage(url: String): ImageResolution {
        val preview = QuickPreview.parseOpenGraph(QuickPreview.get(url), url)
        val image = preview?.thumbnail ?: return ImageResolution(emptyList(), null, null, "page")
        return ImageResolution(listOf(ImageItem(image, image, 0, 0, false, 0)), preview.title, null, "page")
    }
}
