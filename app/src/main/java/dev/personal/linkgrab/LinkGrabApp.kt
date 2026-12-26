package dev.personal.linkgrab

import dev.personal.linkgrab.data.AppUpdater
import android.app.Application
import dev.personal.linkgrab.data.history.HistoryRepository
import dev.personal.linkgrab.data.YtDlpUpdater
import dev.personal.linkgrab.data.YtDlpUpdateWorker
import dev.personal.linkgrab.data.settings.SettingsRepository
import dev.personal.linkgrab.service.DownloadService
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
        // Clean dashboard each launch: finished items are dropped, interrupted downloads are kept and resumed.
        DownloadStore.init(this, dropFinished = true)
        DownloadService.resumeQueued(this)
        YtDlpUpdateWorker.schedule(this) // weekly background update; was imported but never scheduled
        CoroutineScope(Dispatchers.IO).launch {
            DownloadStore.cleanOrphanedPartials(this@LinkGrabApp)
            AppUpdater.cleanup(this@LinkGrabApp)
            if (settingsRepository.settings.first().autoUpdateApp) AppUpdater.check(this@LinkGrabApp, 24L * 60 * 60 * 1000L)
            ensureYoutubeDL(this@LinkGrabApp)
            // Only record a successful check; a failed one (offline) retries next launch.
            if (settingsRepository.settings.first().autoUpdateYtDlp) {
                YtDlpUpdater.updateIfStale(this@LinkGrabApp, 24 * 60 * 60 * 1000L)
            }
        }
    }
}
