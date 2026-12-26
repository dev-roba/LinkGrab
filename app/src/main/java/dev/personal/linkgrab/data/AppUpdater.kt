package dev.personal.linkgrab.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.personal.linkgrab.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** The newest release found for this phone, shown as a banner on Home. Null means "nothing to install". */
object UpdateState {
    private val mutableAvailable = MutableStateFlow<ReleaseInfo?>(null)
    val available: StateFlow<ReleaseInfo?> = mutableAvailable
    fun set(release: ReleaseInfo?) { mutableAvailable.value = release }
}

/**
 * In-app updates from GitHub Releases: check, download (resumable, SHA-256 verified) and hand the APK to the
 * system installer. Android itself refuses an APK that is not signed with the installed app's key.
 */
object AppUpdater {
    sealed interface CheckResult {
        data class Available(val release: ReleaseInfo) : CheckResult
        data object UpToDate : CheckResult
        data class Failed(val message: String) : CheckResult
    }

    enum class InstallResult { STARTED, NEEDS_PERMISSION }

    private const val PREFS = "linkgrab_updates"
    private const val KEY_JSON = "app_release_json"
    private const val KEY_TIME = "app_release_time"
    private val UA = "LinkGrab/${BuildConfig.VERSION_NAME}"

    /** Uses the saved answer from GitHub when it is newer than [maxAgeMillis]; 0 forces a fresh request. */
    suspend fun check(context: Context, maxAgeMillis: Long): CheckResult = withContext(Dispatchers.IO) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedAt = preferences.getLong(KEY_TIME, 0L)
        var json = preferences.getString(KEY_JSON, null)
        if (json == null || maxAgeMillis <= 0 || System.currentTimeMillis() - savedAt > maxAgeMillis) {
            try {
                json = fetchLatest()
                preferences.edit().putString(KEY_JSON, json).putLong(KEY_TIME, System.currentTimeMillis()).apply()
            } catch (failure: Throwable) {
                if (json == null) return@withContext CheckResult.Failed(failure.message ?: "Could not reach GitHub.")
                // keep using the saved answer
            }
        }
        val release = UpdateLogic.parseRelease(json!!, Build.SUPPORTED_ABIS.toList())
            ?: return@withContext CheckResult.Failed("The latest release has no APK for this phone.")
        if (UpdateLogic.isNewer(BuildConfig.VERSION_NAME, release.version)) {
            UpdateState.set(release)
            CheckResult.Available(release)
        } else {
            UpdateState.set(null)
            CheckResult.UpToDate
        }
    }

    private fun fetchLatest(): String {
        val connection = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest").openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        connection.setRequestProperty("User-Agent", UA)
        try {
            return when (val code = connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> throw IOException("No release has been published yet.")
                403, 429 -> throw IOException("GitHub is limiting requests right now. Try again in a while.")
                else -> throw IOException("GitHub answered HTTP $code.")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Downloads the APK (resuming a partial file) and checks size and SHA-256. Returns the verified file. */
    suspend fun download(context: Context, release: ReleaseInfo, onProgress: (done: Long, total: Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, release.assetName)
            if (target.exists() && matches(target, release)) {
                onProgress(target.length(), target.length())
                return@withContext target
            }
            target.delete()
            val part = File(dir, release.assetName + ".part")
            if (release.assetSize > 0 && part.length() > release.assetSize) part.delete()
            val have = if (part.exists()) part.length() else 0L

            if (release.assetSize <= 0 || have < release.assetSize) {
                val connection = URL(release.assetUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", UA)
                if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
                try {
                    val code = connection.responseCode
                    if (code != 200 && code != 206) {
                        if (code == 416) part.delete()
                        throw IOException("Download failed (HTTP $code).")
                    }
                    val append = code == 206
                    val start = if (append) have else 0L
                    val total = if (release.assetSize > 0) release.assetSize else start + connection.contentLengthLong.coerceAtLeast(0)
                    var done = start
                    connection.inputStream.use { input ->
                        FileOutputStream(part, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                done += read
                                onProgress(done, total)
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            }
            if (!matches(part, release)) {
                part.delete()
                throw IOException("The downloaded file did not match its checksum. Please try again.")
            }
            if (!part.renameTo(target)) throw IOException("Could not save the update.")
            target
        }

    private fun matches(file: File, release: ReleaseInfo): Boolean {
        if (release.assetSize > 0 && file.length() != release.assetSize) return false
        val expected = release.sha256 ?: return true
        return sha256(file) == expected
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Opens the system installer. The first time, Android asks the user to allow installs from LinkGrab. */
    fun install(context: Context, apk: File): InstallResult {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return InstallResult.NEEDS_PERMISSION
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return InstallResult.STARTED
    }

    /** Removes the APK of the version we are already running and anything stale. */
    fun cleanup(context: Context) {
        val dir = File(context.cacheDir, "updates")
        val stale = System.currentTimeMillis() - 14L * 24 * 60 * 60 * 1000
        dir.listFiles()?.forEach { file ->
            if (file.name.contains("v${BuildConfig.VERSION_NAME}") || file.lastModified() < stale) file.delete()
        }
    }
}
