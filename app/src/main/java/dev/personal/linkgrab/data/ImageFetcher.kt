package dev.personal.linkgrab.data

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Plain HTTPS download of a single image. Pure Java, so it is unit-testable off-device. */
object ImageFetcher {
    class HttpStatusException(val code: Int) : IOException("HTTP $code")

    private const val UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "avif")

    fun looksLikeImageUrl(url: String): Boolean {
        val path = url.substringBefore('#').substringBefore('?')
        return path.substringAfterLast('/').substringAfterLast('.', "").lowercase() in IMAGE_EXT
    }

    fun extFor(mime: String): String = when (mime) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/avif" -> "avif"
        "image/heic" -> "heic"
        else -> "jpg"
    }

    /** Identifies the real image type from the first bytes, because CDNs often mislabel Content-Type. */
    internal fun sniffMime(head: ByteArray): String? {
        fun b(i: Int) = if (i < head.size) head[i].toInt() and 0xFF else -1
        return when {
            b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF -> "image/jpeg"
            b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47 -> "image/png"
            b(0) == 0x47 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x38 -> "image/gif"
            b(0) == 0x52 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x46 &&
                b(8) == 0x57 && b(9) == 0x45 && b(10) == 0x42 && b(11) == 0x50 -> "image/webp"
            b(4) == 0x66 && b(5) == 0x74 && b(6) == 0x79 && b(7) == 0x70 -> {
                val brand = String(head.copyOfRange(8, minOf(12, head.size)), Charsets.ISO_8859_1)
                if (brand.startsWith("avif") || brand.startsWith("avis")) "image/avif" else "image/heic"
            }
            else -> null
        }
    }

    /** Downloads [url] into [dest] and returns the detected mime type. Throws [HttpStatusException] on non-2xx. */
    fun download(url: String, dest: File, referer: String? = null, onProgress: (done: Long, total: Long?) -> Unit = { _, _ -> }): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", UA)
        connection.setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
        if (referer != null) connection.setRequestProperty("Referer", referer)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            val declared = connection.contentType?.substringBefore(';')?.trim()?.lowercase()
            val total = connection.contentLengthLong.takeIf { it > 0 }
            connection.inputStream.use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress(done, total)
                    }
                }
            }
            val head = ByteArray(16)
            val got = dest.inputStream().use { it.read(head) }
            val sniffed = sniffMime(if (got in 1..15) head.copyOf(got) else head)
            return sniffed ?: declared?.takeIf { it.startsWith("image/") } ?: throw IOException("That link is not an image.")
        } finally {
            connection.disconnect()
        }
    }
}
