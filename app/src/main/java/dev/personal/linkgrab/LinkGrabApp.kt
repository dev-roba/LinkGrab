package dev.personal.linkgrab

import android.app.Application
import dev.personal.linkgrab.data.history.HistoryRepository
import dev.personal.linkgrab.data.YtDlpUpdater
import dev.personal.linkgrab.data.YtDlpUpdateWorker
import dev.personal.linkgrab.data.settings.SettingsRepository
import dev.personal.linkgrab.service.DownloadStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LinkGrabApp : Application() {
    lateinit var historyRepository: HistoryRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    override fun onCreate() {
        super.onCreate()
        historyRepository = HistoryRepository(this)
        settingsRepository = SettingsRepository(this)
        // Fresh dashboard every launch: empty queue, no auto-resume of old jobs
        DownloadStore.init(this, clearPersisted = true)
        YtDlpUpdateWorker.schedule(this) // weekly background update; was imported but never scheduled
        CoroutineScope(Dispatchers.IO).launch {
            ensureYoutubeDL(this@LinkGrabApp)
            // Only record a successful check; a failed one (offline) retries next launch.
            if (settingsRepository.settings.first().autoUpdateYtDlp) {
                YtDlpUpdater.updateIfStale(this@LinkGrabApp, 24 * 60 * 60 * 1000L)
            }
        }
    }
}
