package dev.personal.linkgrab.data

import org.json.JSONArray
import org.json.JSONObject

/** What the app needs to know about a published release to offer it as an update. */
data class ReleaseInfo(
    val tag: String,
    val version: String,
    val notes: String,
    val pageUrl: String,
    val assetName: String,
    val assetUrl: String,
    val assetSize: Long,
    val sha256: String?
)

/** Release parsing and version rules. No Android types, so it runs in plain JVM tests. */
object UpdateLogic {
    internal data class Asset(val name: String, val url: String, val size: Long, val digest: String?)

    private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    private val HEX64 = Regex("(?<![0-9a-fA-F])[0-9a-fA-F]{64}(?![0-9a-fA-F])")

    internal fun parseVersion(raw: String): Pair<List<Int>, String?>? {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        if (clean.isEmpty()) return null
        val numbers = clean.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
        val pre = clean.substringAfter('-', "").ifEmpty { null }
        return numbers to pre
    }

    /** True when [latest] is a newer release than [current]. Unreadable versions are never "newer". */
    fun isNewer(current: String, latest: String): Boolean {
        val (have, havePre) = parseVersion(current) ?: return false
        val (want, wantPre) = parseVersion(latest) ?: return false
        for (i in 0 until maxOf(have.size, want.size)) {
            val a = have.getOrElse(i) { 0 }
            val b = want.getOrElse(i) { 0 }
            if (a != b) return b > a
        }
        // Same numbers: a final release beats its own pre-release, nothing else is newer.
        return havePre != null && wantPre == null
    }

    /** The APK built for the phone's best-matching ABI, else a universal one, else null. */
    internal fun pickAsset(assets: List<Asset>, abis: List<String>): Asset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        for (abi in abis) apks.firstOrNull { it.name.endsWith("-$abi.apk", ignoreCase = true) }?.let { return it }
        return apks.firstOrNull { apk -> KNOWN_ABIS.none { apk.name.endsWith("-$it.apk", ignoreCase = true) } }
    }

    /** SHA-256 from GitHub's asset digest, else from the release notes ("name: hash"), else the one hash of a legacy note. */
    internal fun checksumFor(asset: Asset, notes: String): String? {
        asset.digest?.substringAfter("sha256:", "")?.lowercase()?.takeIf { HEX64.matches(it) }?.let { return it }
        Regex(Regex.escape(asset.name) + """\W+([0-9a-fA-F]{64})(?![0-9a-fA-F])""").find(notes)?.let { return it.groupValues[1].lowercase() }
        val universal = KNOWN_ABIS.none { asset.name.endsWith("-$it.apk", ignoreCase = true) }
        val all = HEX64.findAll(notes).map { it.value.lowercase() }.distinct().toList()
        return if (universal && all.size == 1) all[0] else null
    }

    /** Parses GitHub's "latest release" JSON. Null when it has no APK this phone can install. */
    fun parseRelease(json: String, abis: List<String>): ReleaseInfo? = runCatching {
        val root = JSONObject(json)
        val tag = root.text("tag_name") ?: return null
        val notes = root.text("body").orEmpty()
        val array = root.optJSONArray("assets") ?: JSONArray()
        val assets = (0 until array.length()).mapNotNull { i ->
            val node = array.optJSONObject(i) ?: return@mapNotNull null
            val name = node.text("name") ?: return@mapNotNull null
            val url = node.text("browser_download_url") ?: return@mapNotNull null
            Asset(name, url, node.optLong("size"), node.text("digest"))
        }
        val asset = pickAsset(assets, abis) ?: return null
        ReleaseInfo(
            tag = tag,
            version = tag.trim().removePrefix("v").removePrefix("V"),
            notes = notes,
            pageUrl = root.text("html_url") ?: "",
            assetName = asset.name,
            assetUrl = asset.url,
            assetSize = asset.size,
            sha256 = checksumFor(asset, notes)
        )
    }.getOrNull()
}
