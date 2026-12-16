package dev.personal.linkgrab.data

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object YtDlpUpdater {
    sealed interface Result { data object Updated : Result; data object Current : Result; data class Failed(val message: String) : Result }
    /**
     * Updates only if the last successful check is older than [minIntervalMillis].
     * A failed attempt (offline, server error) is NOT recorded, so it is retried next time.
     * Returns null when the check was skipped.
     */
    suspend fun updateIfStale(context: Context, minIntervalMillis: Long): Result? {
        val preferences = context.getSharedPreferences("linkgrab_updates", Context.MODE_PRIVATE)
        val last = preferences.getLong("yt_dlp_last_update", 0L)
        if (System.currentTimeMillis() - last < minIntervalMillis) return null
        val result = update(context)
        if (result !is Result.Failed) preferences.edit().putLong("yt_dlp_last_update", System.currentTimeMillis()).apply()
        return result
    }

    suspend fun update(context: Context): Result = withContext(Dispatchers.IO) {
        runCatching {
            YoutubeDL.getInstance().init(context.applicationContext)
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel._STABLE)
            if (status == YoutubeDL.UpdateStatus.DONE) Result.Updated else Result.Current
        }.getOrElse { Result.Failed(it.message ?: "Could not update yt-dlp") }
    }
}
