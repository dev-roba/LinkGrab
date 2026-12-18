package dev.personal.linkgrab.data

import android.content.Context
import dev.personal.linkgrab.ensureYoutubeDL
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * gallery-dl (github.com/mikf/gallery-dl) run inside the Python that youtubedl-android already ships.
 * It finds photos on sites yt-dlp cannot (X, TikTok photo posts, Reddit galleries and many more).
 * The bundle lives in assets (tools/build-gallery-dl-bundle.sh builds it) and every failure here is soft:
 * the resolver simply moves on to the next engine.
 */
object GalleryDl {
    private const val ASSET_ZIP = "gallery-dl-bundle.zip"
    private const val ASSET_VERSION = "gallery-dl-bundle.version"
    private const val TIMEOUT_SECONDS = 90L

    fun isAvailable(context: Context): Boolean = runCatching {
        File(context.applicationInfo.nativeLibraryDir, "libpython.so").exists() && installedBundle(context) != null
    }.getOrDefault(false)

    fun resolve(context: Context, url: String): ImageResolution {
        ensureYoutubeDL(context) // unpacks the embedded Python on first run
        val bundle = installedBundle(context) ?: error("The gallery-dl bundle is missing from this build.")
        val python = File(context.applicationInfo.nativeLibraryDir, "libpython.so")
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val pythonHome = File(packages, "python/usr")
        // Memory-only cache: sqlite may not exist in the embedded Python.
        val config = File(bundle.parentFile, "gallery-dl.conf").also { if (!it.exists()) it.writeText("{\"cache\": {\"file\": null}}") }

        val command = mutableListOf(python.absolutePath, "-m", "gallery_dl", "--config-ignore", "-c", config.absolutePath, "-j")
        if (FormatSelector.isInstagramUrl(url)) {
            InstagramCookies.cookiesFile(context, InstagramCookieStore.load(context))?.let { command += listOf("--cookies", it.absolutePath) }
        }
        command += url

        val builder = ProcessBuilder(command)
        builder.environment().apply {
            put("LD_LIBRARY_PATH", listOf("python", "ffmpeg", "aria2c").joinToString(":") { File(packages, "$it/usr/lib").absolutePath })
            put("SSL_CERT_FILE", File(pythonHome, "etc/tls/cert.pem").absolutePath)
            put("PYTHONHOME", pythonHome.absolutePath)
            put("HOME", pythonHome.absolutePath)
            put("PYTHONPATH", bundle.absolutePath)
            put("PYTHONDONTWRITEBYTECODE", "1")
            put("PYTHONIOENCODING", "utf-8")
            put("TMPDIR", context.cacheDir.absolutePath)
            put("PATH", (System.getenv("PATH") ?: "") + ":" + python.parentFile!!.absolutePath)
        }
        val errors = File(context.cacheDir, "gallery-dl-stderr.txt")
        builder.redirectError(errors)
        val process = builder.start()
        Thread { if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly() }.apply { isDaemon = true }.start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()

        val resolution = ImageParsing.parseGalleryDl(output)
        if (resolution.items.isEmpty()) {
            val reason = runCatching { errors.readLines().filter { it.contains("error", ignoreCase = true) }.lastOrNull()?.trim()?.take(300) }.getOrNull()
            throw IllegalStateException(reason ?: "gallery-dl found nothing at that link.")
        }
        return resolution
    }

    /** Copies the bundled zip to app storage once per bundle version and returns it. */
    @Synchronized
    private fun installedBundle(context: Context): File? {
        val version = runCatching { context.assets.open(ASSET_VERSION).bufferedReader().use { it.readText().trim() } }.getOrNull() ?: return null
        val dir = File(context.noBackupFilesDir, "gallery-dl").apply { mkdirs() }
        val target = File(dir, "gallery-dl-$version.zip")
        if (!target.exists()) {
            dir.listFiles { file -> file.name.startsWith("gallery-dl-") && file.name.endsWith(".zip") }?.forEach { it.delete() }
            val temp = File(dir, "bundle.tmp")
            context.assets.open(ASSET_ZIP).use { input -> temp.outputStream().use { input.copyTo(it) } }
            if (!temp.renameTo(target)) return null
        }
        return target
    }
}
