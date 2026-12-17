package dev.personal.linkgrab.data

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

/**
 * Title and thumbnail in well under a second, so the preview card appears before yt-dlp
 * (which needs several seconds just to start) has finished. Best effort: null means "wait for yt-dlp".
 * Instagram is skipped on purpose; its public pages do not reliably return previews.
 */
object QuickPreview {
    data class Result(val title: String, val thumbnail: String?)

    private const val UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private const val TIMEOUT_MS = 4_000
    private val TITLE = listOf(
        Regex("""<meta[^>]+(?:property|name)=["']og:title["'][^>]+content=(["'])((?:(?!\1)[^>])*)\1""", RegexOption.IGNORE_CASE),
        Regex("""<meta[^>]+content=(["'])((?:(?!\1)[^>])*)\1[^>]+(?:property|name)=["']og:title["']""", RegexOption.IGNORE_CASE)
    )
    private val IMAGE = listOf(
        Regex("""<meta[^>]+(?:property|name)=["'](?:og:image(?::secure_url)?|twitter:image)["'][^>]+content=(["'])((?:(?!\1)[^>])*)\1""", RegexOption.IGNORE_CASE),
        Regex("""<meta[^>]+content=(["'])((?:(?!\1)[^>])*)\1[^>]+(?:property|name)=["'](?:og:image(?::secure_url)?|twitter:image)["']""", RegexOption.IGNORE_CASE)
    )

    fun fetch(url: String): Result? {
        if (FormatSelector.isInstagramUrl(url)) return null
        val viaOembed = oembedUrl(url)?.let { endpoint -> runCatching { parseOembed(get(endpoint)) }.getOrNull() }
        return viaOembed ?: runCatching { parseOpenGraph(get(url), url) }.getOrNull()
    }

    /** oEmbed endpoints answer fast and reliably for these sites. */
    internal fun oembedUrl(url: String): String? {
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return null
        val encoded = URLEncoder.encode(url, "UTF-8")
        return when {
            host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com") ->
                "https://www.youtube.com/oembed?format=json&url=$encoded"
            host == "tiktok.com" || host.endsWith(".tiktok.com") -> "https://www.tiktok.com/oembed?url=$encoded"
            host == "vimeo.com" || host.endsWith(".vimeo.com") -> "https://vimeo.com/api/oembed.json?url=$encoded"
            else -> null
        }
    }

    private fun parseOembed(body: String): Result? {
        val json = JSONObject(body)
        val title = json.optString("title").trim()
        if (title.isEmpty()) return null
        return Result(title, json.optString("thumbnail_url").ifBlank { null })
    }

    internal fun parseOpenGraph(html: String, baseUrl: String): Result? {
        val title = TITLE.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(2) }?.let(::unescape)?.trim()
        if (title.isNullOrEmpty()) return null
        val image = IMAGE.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(2) }
            ?.let(::unescape)
            ?.let { runCatching { URL(URL(baseUrl), it).toString() }.getOrNull() }
            ?.takeIf { it.startsWith("https://") }
        return Result(title, image)
    }

    private fun unescape(value: String): String = value
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">")

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", UA)
        connection.setRequestProperty("Accept-Language", "en")
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }.take(600_000)
        } finally {
            connection.disconnect()
        }
    }
}
