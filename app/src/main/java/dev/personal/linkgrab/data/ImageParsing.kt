package dev.personal.linkgrab.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Text of a JSON field, or null when it is missing, JSON null or blank. Needed because Android's org.json turns a
 * JSON null into the string "null" (yt-dlp emits null fields constantly).
 */
internal fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().ifBlank { null }

/** Turns the output of yt-dlp / gallery-dl into [ImageItem]s. No Android types, so it runs in plain JVM tests. */
object ImageParsing {
    data class Pick(val url: String, val index: Int, val thumbUrl: String)
    data class PickList(val title: String?, val picks: List<Pick>)

    enum class Engine { YT_DLP, GALLERY_DL, PAGE }

    private val VIDEO_EXT = setOf("mp4", "webm", "mov", "m4v", "mkv")
    private const val THUMB_MIN_WIDTH = 320

    private data class Candidate(val url: String, val width: Int, val height: Int) {
        val area: Long get() = width.toLong() * height.toLong()
    }

    /**
     * yt-dlp `--dump-json --ignore-no-formats-error` prints one JSON object per line: one for a single post,
     * one per slide for a carousel. Photos have thumbnails but no formats; video slides have formats.
     */
    fun parseYtDlpOutput(output: String): ImageResolution {
        val lines = output.lineSequence().map { it.trim() }.filter { it.startsWith("{") }
        var title: String? = null
        var uploader: String? = null
        val items = mutableListOf<ImageItem>()
        for (line in lines) {
            val json = runCatching { JSONObject(line) }.getOrNull() ?: continue
            if (title == null) title = json.text("title")
            if (uploader == null) uploader = json.text("uploader") ?: json.text("channel")
            val candidates = readCandidates(json.optJSONArray("thumbnails"))
            if (candidates.isEmpty()) continue
            // yt-dlp sorts thumbnails small to large; on equal (or missing) sizes the later one wins.
            val best = candidates.withIndex().maxWithOrNull(compareBy({ it.value.area }, { it.index }))!!.value
            val thumb = candidates.filter { it.width >= THUMB_MIN_WIDTH }.minByOrNull { it.width } ?: best
            val hasFormats = (json.optJSONArray("formats")?.length() ?: 0) > 0
            items += ImageItem(best.url, thumb.url, best.width, best.height, isVideo = hasFormats, index = items.size)
        }
        return ImageResolution(items, title, uploader, "yt-dlp")
    }

    private fun readCandidates(array: JSONArray?): List<Candidate> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val node = array.optJSONObject(i) ?: return@mapNotNull null
            val url = node.text("url")
            if (url == null || !url.startsWith("https://")) null else Candidate(url, node.optInt("width"), node.optInt("height"))
        }
    }

    /** gallery-dl `-j` prints a JSON array of rows: [2, dirMeta] for directories, [3, url, meta] for files. */
    fun parseGalleryDl(output: String): ImageResolution {
        val rows = runCatching { JSONArray(output.trim()) }.getOrNull() ?: return ImageResolution(emptyList(), null, null, "gallery-dl")
        var title: String? = null
        var uploader: String? = null
        val items = mutableListOf<ImageItem>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONArray(i) ?: continue
            if (row.optInt(0) != 3) continue
            val url = row.optString(1)
            if (!url.startsWith("https://")) continue
            val meta = row.optJSONObject(2) ?: JSONObject()
            val extension = (meta.text("extension") ?: url.substringBefore('?').substringAfterLast('.', "")).lowercase()
            val video = extension in VIDEO_EXT || meta.text("type").equals("video", ignoreCase = true)
            if (title == null) title = listOf("title", "description", "content").firstNotNullOfOrNull { meta.text(it) }?.lineSequence()?.first()?.take(80)
            if (uploader == null) uploader = listOf("username", "uploader", "author").firstNotNullOfOrNull { meta.text(it) }
            items += ImageItem(url, url, meta.optInt("width"), meta.optInt("height"), isVideo = video, index = items.size)
        }
        return ImageResolution(items, title, uploader, "gallery-dl")
    }

    /** Instagram and Pinterest photo links come through yt-dlp; other sites try gallery-dl first. */
    fun engineOrder(url: String): List<Engine> {
        val host = url.substringAfter("://", "").substringBefore('/').lowercase()
        val ytDlpFirst = host.contains("instagram.") || host.contains("pinterest.") || host == "pin.it"
        return if (ytDlpFirst) listOf(Engine.YT_DLP, Engine.GALLERY_DL, Engine.PAGE)
        else listOf(Engine.GALLERY_DL, Engine.YT_DLP, Engine.PAGE)
    }

    /** A normal Instagram `/p/` link may be a photo, a carousel or a video, so photos are checked first. */
    fun preferPhotosFirst(url: String): Boolean = FormatSelector.isInstagramUrl(url) && url.contains("/p/")

    /** True when a failed video lookup probably just means "this link has photos, not a video". */
    fun looksLikePhotoPost(error: Throwable, url: String): Boolean {
        val message = error.message.orEmpty().lowercase()
        return "no video" in message || "unsupported url" in message || url.contains("/photo/")
    }

    fun toPickJson(title: String?, picks: List<ImageItem>): String {
        val array = JSONArray()
        picks.forEach { array.put(JSONObject().put("u", it.url).put("i", it.index).put("t", it.thumbUrl)) }
        return JSONObject().put("title", title ?: "").put("items", array).toString()
    }

    fun parsePickJson(json: String?): PickList? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val array = root.optJSONArray("items") ?: JSONArray()
            val picks = (0 until array.length()).mapNotNull { i ->
                val node = array.optJSONObject(i) ?: return@mapNotNull null
                val url = node.text("u")
                if (url == null) null else Pick(url, node.optInt("i"), node.text("t") ?: url)
            }
            PickList(root.text("title"), picks)
        }.getOrNull()
    }
}
