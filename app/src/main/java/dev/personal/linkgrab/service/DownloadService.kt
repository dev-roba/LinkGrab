package dev.personal.linkgrab.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.ffmpeg.FFmpeg
import dev.personal.linkgrab.LinkGrabApp
import dev.personal.linkgrab.MainActivity
import dev.personal.linkgrab.R
import dev.personal.linkgrab.data.FormatSelector
import dev.personal.linkgrab.data.MediaStoreSaver
import dev.personal.linkgrab.data.MediaInfoCache
import dev.personal.linkgrab.data.MediaInfoFetcher
import dev.personal.linkgrab.data.InstagramCookies
import dev.personal.linkgrab.data.history.HistoryEntity
import dev.personal.linkgrab.model.AudioFormat
import dev.personal.linkgrab.model.DownloadItem
import dev.personal.linkgrab.model.DownloadStatus
import dev.personal.linkgrab.model.DownloadType
import dev.personal.linkgrab.util.ErrorMapper
import dev.personal.linkgrab.util.ErrorAction
import dev.personal.linkgrab.util.ErrorActions
import dev.personal.linkgrab.util.NetworkState
import dev.personal.linkgrab.data.InstagramCookieStore
import dev.personal.linkgrab.data.ImageFetcher
import dev.personal.linkgrab.data.ImageItem
import dev.personal.linkgrab.data.ImageParsing
import dev.personal.linkgrab.data.ImageResolver
import dev.personal.linkgrab.util.PerfTrace
import dev.personal.linkgrab.BuildConfig
import java.io.File
import android.os.StatFs
import android.net.Uri
import dev.personal.linkgrab.data.YtDlpUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeDownloads = AtomicInteger(0)
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            DownloadStore.cancel(this, intent.getLongExtra(EXTRA_ID, -1L)); return START_NOT_STICKY
        } else if (intent?.action == ACTION_RESUME) {
            startForeground(NOTIFICATION_ID, notification("Resuming download…", true))
            val resumeId = intent.getLongExtra(EXTRA_ID, -1L)
            val existing = DownloadStore.items.value.firstOrNull { it.id == resumeId }
            if (existing == null || existing.status == DownloadStatus.RUNNING) {
                if (activeDownloads.get() == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                return START_NOT_STICKY
            }
            if (intent.getBooleanExtra(EXTRA_FORCE, false)) DownloadStore.allowDuplicate(resumeId)
            if (intent.getBooleanExtra(EXTRA_MOBILE_OK, false)) DownloadStore.allowMobile(resumeId)
            activeDownloads.incrementAndGet(); scope.launch { download(existing, existing.audioFormat, existing.quality) }
        } else if (intent?.action == ACTION_ENQUEUE) {
            val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
            val type = DownloadType.valueOf(intent.getStringExtra(EXTRA_TYPE) ?: DownloadType.VIDEO.name)
            val audio = AudioFormat.valueOf(intent.getStringExtra(EXTRA_AUDIO) ?: AudioFormat.MP3.name)
            val quality = intent.getIntExtra(EXTRA_QUALITY, 1080)
            val maxSize = intent.getLongExtra(EXTRA_MAX_SIZE, 0L).takeIf { it > 0 }
            val force = intent.getBooleanExtra(EXTRA_FORCE, false)
            val mobileOk = intent.getBooleanExtra(EXTRA_MOBILE_OK, false)
            val imageJson = intent.getStringExtra(EXTRA_IMAGE_JSON)
            startForeground(NOTIFICATION_ID, notification("Preparing download…", true))
            val item = DownloadStore.enqueue(url, type, audio, quality, maxSize, imageJson)
            if (force) DownloadStore.allowDuplicate(item.id)
            if (mobileOk) DownloadStore.allowMobile(item.id)
            if (activeDownloads.compareAndSet(0, 1)) scope.launch { download(item, audio, quality) }
        }
        return START_STICKY
    }
    /** Saves the chosen photos straight over HTTPS (no yt-dlp): resolve is only repeated if the selection is missing or a link expired. */
    private suspend fun downloadImages(item: DownloadItem) {
        val saved = ImageParsing.parsePickJson(item.imageJson)
        val picks = saved?.picks?.takeIf { it.isNotEmpty() } ?: run {
            // "Download again" from the library has no saved selection: look the post up and take every photo.
            ImageResolver.resolve(this, item.url).photos
                .map { ImageParsing.Pick(it.url, it.index, it.thumbUrl) }
                .also { if (it.isEmpty()) error("No photos found at that link.") }
        }
        val host = runCatching { Uri.parse(item.url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
        val label = saved?.title?.takeIf { it.isNotBlank() } ?: host.ifBlank { "photo" }
        val base = label.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(60).ifBlank { "photo" }
        val tag = Integer.toString(kotlin.math.abs(item.url.hashCode()), 36).take(5)
        DownloadStore.title(item.id, if (picks.size > 1) "$base (${picks.size} photos)" else base)
        val dir = File(noBackupFilesDir, "downloads/${DownloadStore.partialDirName(item)}").apply { mkdirs() }
        val referer = if (host.isNotBlank()) "https://$host/" else null
        var refreshed: List<ImageItem>? = null
        var total = 0L
        var first: Pair<String, String>? = null
        picks.forEachIndexed { position, pick ->
            val part = File(dir, "photo-${pick.index + 1}.part")
            val estimator = dev.personal.linkgrab.util.EtaEstimator()
            fun fetch(source: String): String = ImageFetcher.download(source, part, referer) { done, size ->
                val snapshot = estimator.update(done, size, System.currentTimeMillis())
                val fraction = if (size != null && size > 0) done.toFloat() / size else 0f
                val overall = (position + fraction) / picks.size
                DownloadStore.progress(item.id, overall, snapshot, snapshot.speedBytesPerSecond)
                notifyProgress(item.id, snapshot, overall)
            }
            val mime = try {
                fetch(pick.url)
            } catch (expired: ImageFetcher.HttpStatusException) {
                if (expired.code != 403 && expired.code != 404 && expired.code != 410) throw expired
                // Signed CDN links expire: look the post up once more and use the fresh link for this photo.
                val fresh = (refreshed ?: ImageResolver.resolve(this, item.url).items.also { refreshed = it })
                    .firstOrNull { it.index == pick.index && !it.isVideo } ?: throw expired
                fetch(fresh.url)
            }
            val size = part.length()
            val stored = MediaStoreSaver.save(this, part, "$base-$tag-${pick.index + 1}.${ImageFetcher.extFor(mime)}", DownloadType.IMAGE, mime)
            part.delete()
            total += size
            if (first == null) first = stored
        }
        dir.deleteRecursively()
        val stored = first ?: error("Download file was not created")
        (application as LinkGrabApp).historyRepository.add(HistoryEntity(url = item.url, title = base, mimeType = stored.second, mediaUri = stored.first, downloadType = DownloadType.IMAGE.name, sizeBytes = total, thumbnailUrl = picks.first().thumbUrl))
        DownloadStore.update(item.id, DownloadStatus.COMPLETED, outputPath = stored.first, sizeBytes = total)
        notify("Saved ${picks.size} photo${if (picks.size == 1) "" else "s"} (${formatBytes(total)})", false)
    }

    private suspend fun download(item: DownloadItem, audio: AudioFormat, quality: Int) {
        DownloadStore.update(item.id, DownloadStatus.RUNNING)
        val claimed = DownloadStore.claim(item.id)
        try {
            if (!claimed) return
            if (!DownloadStore.isDuplicateAllowed(item.id) && (application as LinkGrabApp).historyRepository.hasDownloaded(item.url, item.type.name)) {
                DownloadStore.update(item.id, DownloadStatus.FAILED, errorMessage = "You already downloaded this ${item.type.name.lowercase()}.", errorAction = ErrorAction.DOWNLOAD_AGAIN.name)
                return
            }
            if (!DownloadStore.isMobileAllowed(item.id) && (application as LinkGrabApp).settingsRepository.settings.first().wifiOnly && NetworkState.isMetered(this)) {
                DownloadStore.update(item.id, DownloadStatus.FAILED, errorMessage = ErrorActions.WIFI_ONLY_MESSAGE, errorAction = ErrorAction.USE_MOBILE_DATA.name)
                notify(ErrorActions.WIFI_ONLY_MESSAGE, false)
                return
            }
            if (item.type == DownloadType.IMAGE) { downloadImages(item); return }
            PerfTrace.mark("download_request", "id=${item.id}")
            ensureYoutubeDL(applicationContext)
            ensureMediaTools(applicationContext)
            val freeBytes = StatFs(cacheDir.absolutePath).availableBytes
            if (freeBytes < 100L * 1024 * 1024) error("Not enough storage space. Free at least 100 MB and retry.")
            val ytdlp = YoutubeDL.getInstance()
            val info = MediaInfoFetcher.fetch(this, item.url)
            val title = info.title ?: "LinkGrab download"
            DownloadStore.title(item.id, title)
            // Partial files live in app storage (not the cache, which Android may purge) so an interrupted download can resume.
            val cache = File(noBackupFilesDir, "downloads/${DownloadStore.partialDirName(item)}").apply { mkdirs() }
            DownloadStore.tempPath(item.id, File(cache, "${item.id}.part").absolutePath)
            val instagram = FormatSelector.isInstagramUrl(item.url)
            val defaultFormat = if (item.type == DownloadType.VIDEO) {
                if (instagram) FormatSelector.instagramVideoFormat() else FormatSelector.videoFormat(quality)
            } else {
                FormatSelector.audioFormat(audio)
            }
            val request = YoutubeDLRequest(item.url)
                .addOption("--socket-timeout", "15")
                .addOption("--retries", "3")
                .addOption("--fragment-retries", "3")
                .addOption("--throttled-rate", "100K")
                .addOption("-N", "4")
                .addOption("--continue")
                .addOption("-f", item.maxSizeBytes?.let { dev.personal.linkgrab.data.MediaInfoSizer.formatUnder(info, item.type == DownloadType.AUDIO, it) } ?: defaultFormat)
                .addOption("--merge-output-format", "mp4")
                .addOption("-o", File(cache, "%(title)s.%(ext)s").absolutePath)
                .also { InstagramCookies.applyIfInstagram(item.url, this, it) }
            android.util.Log.i("LinkGrab", "download url=${item.url} type=${item.type} instagram=$instagram format=$defaultFormat")
            if (BuildConfig.DEBUG) request.addOption("--verbose")
            if (item.type == DownloadType.AUDIO) {
                request.addOption("--embed-metadata")
                request.addOption("--embed-thumbnail")
                FormatSelector.audioPostProcessorArgs(audio).forEachIndexed { index, option ->
                    if (option.startsWith("--") && index + 1 < FormatSelector.audioPostProcessorArgs(audio).size) request.addOption(option, FormatSelector.audioPostProcessorArgs(audio)[index + 1])
                    else if (option == "-x") request.addOption(option)
                }
            }
            PerfTrace.mark("download_start", "id=${item.id}")
            var firstProgress = true
            val estimator = dev.personal.linkgrab.util.EtaEstimator()
            ytdlp.execute(request, item.id.toString()) { progress, eta, output ->
                if (firstProgress) { firstProgress = false; PerfTrace.mark("first_progress", "id=${item.id}") }
                PerfTrace.ytdlp(output ?: "")
                val parsed = ProgressLine.parse(output.orEmpty(), progress, eta)
                val snapshot = estimator.update(parsed.downloadedBytes, parsed.totalBytes, System.currentTimeMillis())
                DownloadStore.progress(item.id, parsed.progress, snapshot, parsed.speedBytesPerSecond)
                notifyProgress(item.id, snapshot, parsed.progress)
            }
            PerfTrace.mark("download_done", "id=${item.id}")
            val output = cache.listFiles()?.filterNot { it.name.endsWith(".part") }?.maxByOrNull { it.lastModified() } ?: error("Download file was not created")
            val extension = output.extension.ifBlank { if (item.type == DownloadType.VIDEO) "mp4" else audio.name.lowercase() }
            val sizeBytes = output.length()
            val saved = MediaStoreSaver.save(this, output, "$title.$extension", item.type)
            output.delete()
            cache.deleteRecursively()
            (application as LinkGrabApp).historyRepository.add(HistoryEntity(url = item.url, title = title, mimeType = saved.second, mediaUri = saved.first, downloadType = item.type.name, sizeBytes = sizeBytes, thumbnailUrl = info.thumbnail))
            DownloadStore.update(item.id, DownloadStatus.COMPLETED, outputPath = saved.first, sizeBytes = sizeBytes)
            notify("Saved $title (${formatBytes(sizeBytes)})", false)
        } catch (error: Throwable) {
            if (DownloadStore.items.value.firstOrNull { it.id == item.id }?.status == DownloadStatus.PAUSED) { notify("Download paused", false); return }
            android.util.Log.e("LinkGrab", "download error for url=${item.url}", error)
            PerfTrace.ytdlp("download_error type=${error.javaClass.name} message=${error.message.orEmpty()}")
            val host = runCatching { Uri.parse(item.url).host.orEmpty() }.getOrDefault("")
            if (listOf("instagram", "tiktok", "youtube", "youtu.be").any { host.contains(it) }) scope.launch {
                if ((application as LinkGrabApp).settingsRepository.settings.first().autoUpdateYtDlp) YtDlpUpdater.updateIfStale(applicationContext, 60 * 60 * 1000L)
            }
            val friendly = ErrorMapper.map(error, this)
            DownloadStore.update(item.id, DownloadStatus.FAILED, errorMessage = friendly.message, errorAction = ErrorActions.forThrowable(error, item.url, InstagramCookieStore.load(this).isNotBlank())?.name)
            notify(friendly.message, false)
        } finally {
            if (claimed) DownloadStore.release(item.id)
            if (activeDownloads.decrementAndGet() == 0) {
                val next = DownloadStore.items.value.firstOrNull { it.status == DownloadStatus.QUEUED }
                if (next != null && activeDownloads.compareAndSet(0, 1)) scope.launch { download(next, next.audioFormat, next.quality) }
                else { stopForeground(STOP_FOREGROUND_DETACH); stopSelf() }
            }
        }
    }
    private fun notify(text: String, ongoing: Boolean) = (getSystemService(NotificationManager::class.java)).notify(NOTIFICATION_ID, notification(text, ongoing))
    private var lastNotificationMillis = 0L
    private fun notifyRich(title: String, text: String, percent: Int, indeterminate: Boolean) =
        (getSystemService(NotificationManager::class.java)).notify(NOTIFICATION_ID, notification(text, true, title, percent, indeterminate))
    private fun rate(id: Long): String {
        val job = DownloadStore.items.value.firstOrNull { it.id == id } ?: return ""
        return "${dev.personal.linkgrab.util.EtaFormatter.speed(job.speedBytesPerSecond)} · ${dev.personal.linkgrab.util.EtaFormatter.duration(job.etaSeconds)} left"
    }
    private fun notifyProgress(id: Long, snapshot: dev.personal.linkgrab.util.EtaSnapshot, progress: Float) {
        val now = System.currentTimeMillis()
        if (now - lastNotificationMillis < 1_000) return
        lastNotificationMillis = now
        val percent = (progress * 100).toInt()
        val detail = when (snapshot.state) {
            dev.personal.linkgrab.util.EtaState.CALCULATING -> "Preparing…"
            dev.personal.linkgrab.util.EtaState.STALLED -> "Stalled — retry"
            dev.personal.linkgrab.util.EtaState.DONE -> "Complete"
            dev.personal.linkgrab.util.EtaState.ESTIMATING -> "${percent}% · ${rate(id)}"
        }
        notifyRich(DownloadStore.items.value.firstOrNull { it.id == id }?.title ?: "Downloading", detail, percent, snapshot.state == dev.personal.linkgrab.util.EtaState.CALCULATING)
    }
    private fun notification(text: String, ongoing: Boolean, title: String = "LinkGrab", progress: Int? = null, indeterminate: Boolean = false): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "LinkGrab downloads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(this, 91, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, DownloadStore.items.value.firstOrNull { it.status == DownloadStatus.RUNNING }?.id ?: -1L), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_linkgrab).setContentTitle(title).setContentText(text).setContentIntent(open).setOngoing(ongoing).setOnlyAlertOnce(true).setColor(0xFFFFD93B.toInt()).apply { if (progress != null) setProgress(100, progress, indeterminate) }.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancel).build()
    }
    companion object {
        private const val CHANNEL = "downloads"; private const val NOTIFICATION_ID = 7
        const val ACTION_ENQUEUE = "dev.personal.linkgrab.ENQUEUE"; const val ACTION_RESUME = "dev.personal.linkgrab.RESUME"; const val ACTION_CANCEL = "dev.personal.linkgrab.CANCEL"; const val EXTRA_URL = "url"; const val EXTRA_TYPE = "type"; const val EXTRA_AUDIO = "audio"; const val EXTRA_QUALITY = "quality"; const val EXTRA_MAX_SIZE = "max_size"; const val EXTRA_FORCE = "force"; const val EXTRA_MOBILE_OK = "mobile_ok"; const val EXTRA_IMAGE_JSON = "image_json"; const val EXTRA_ID = "id"
        @Volatile private var initialized = false
        @Synchronized private fun ensureYoutubeDL(context: Context) { if (!initialized) { YoutubeDL.getInstance().init(context); initialized = true } }
        private fun ensureMediaTools(context: Context) {
            FFmpeg.getInstance().init(context)
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val ffmpegLibDir = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
            val pythonLibDir = File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib")
            val toolsDir = File(context.filesDir, "media-tools").apply { mkdirs() }
            val ffmpeg = File(toolsDir, "ffmpeg")
            val ffprobe = File(toolsDir, "ffprobe")
            val nativePath = nativeDir.absolutePath
            val libraryPath = "$nativePath:${ffmpegLibDir.absolutePath}:${pythonLibDir.absolutePath}"
            ffmpeg.writeText("#!/system/bin/sh\nexport LD_LIBRARY_PATH='$libraryPath':\$LD_LIBRARY_PATH\nexec '$nativePath/libffmpeg.so' \"\$@\"\n")
            ffprobe.writeText("#!/system/bin/sh\nexport LD_LIBRARY_PATH='$libraryPath':\$LD_LIBRARY_PATH\nexec '$nativePath/libffprobe.so' \"\$@\"\n")
            ffmpeg.setExecutable(true, false)
            ffprobe.setExecutable(true, false)
            runCatching {
                val field = YoutubeDL::class.java.getDeclaredField("ffmpegPath")
                field.isAccessible = true
                field.set(null, File(nativeDir, "libffmpeg.so"))
            }
        }
        private fun formatBytes(bytes: Long): String = when {
            bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1_000_000_000.0)
            bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
            else -> "%.0f KB".format(bytes / 1_000.0)
        }
        fun enqueue(context: Context, url: String, type: DownloadType, audio: AudioFormat, quality: Int, maxSizeBytes: Long? = null, force: Boolean = false, allowMobile: Boolean = false, imageJson: String? = null) {
            context.startForegroundService(Intent(context, DownloadService::class.java).setAction(ACTION_ENQUEUE).putExtra(EXTRA_URL, url).putExtra(EXTRA_TYPE, type.name).putExtra(EXTRA_AUDIO, audio.name).putExtra(EXTRA_QUALITY, quality).putExtra(EXTRA_MAX_SIZE, maxSizeBytes ?: 0L).putExtra(EXTRA_FORCE, force).putExtra(EXTRA_MOBILE_OK, allowMobile).putExtra(EXTRA_IMAGE_JSON, imageJson))
        }
        /** Restarts downloads that were interrupted (app killed, reboot). Safe to call often: does nothing while one is running. */
        fun resumeQueued(context: Context) {
            val items = DownloadStore.items.value
            if (items.any { it.status == DownloadStatus.RUNNING }) return
            val next = items.firstOrNull { it.status == DownloadStatus.QUEUED } ?: return
            runCatching { context.startForegroundService(Intent(context, DownloadService::class.java).setAction(ACTION_RESUME).putExtra(EXTRA_ID, next.id)) }
        }
        /** Continues an existing queue item (keeps its partial file) instead of creating a duplicate. */
        fun resume(context: Context, id: Long, force: Boolean = false, allowMobile: Boolean = false) {
            context.startForegroundService(Intent(context, DownloadService::class.java).setAction(ACTION_RESUME).putExtra(EXTRA_ID, id).putExtra(EXTRA_FORCE, force).putExtra(EXTRA_MOBILE_OK, allowMobile))
        }
    }
}

private data class ParsedProgress(val progress: Float, val downloadedBytes: Long, val totalBytes: Long?, val speedBytesPerSecond: Double)

private object ProgressLine {
    private val totalPattern = Regex("of\\s+([0-9.]+)([KMG]?i?B)")
    private val speedPattern = Regex("at\\s+([0-9.]+)([KMG]?i?B)/s")
    fun parse(line: String, rawProgress: Float, eta: Long): ParsedProgress {
        val progress = (rawProgress / 100f).coerceIn(0f, 1f)
        val totalMatch = totalPattern.find(line)
        val total = totalMatch?.let { bytes(it.groupValues[1].toDouble(), it.groupValues[2]) }
        val downloaded = total?.let { (it * progress).toLong() } ?: 0L
        val speed = speedPattern.find(line)?.let { bytes(it.groupValues[1].toDouble(), it.groupValues[2]) / 1.0 } ?: 0.0
        return ParsedProgress(progress, downloaded, total, speed)
    }
    private fun bytes(value: Double, unit: String): Long {
        val multiplier = when (unit.lowercase()) { "kb", "kib" -> 1_024.0; "mb", "mib" -> 1_048_576.0; "gb", "gib" -> 1_073_741_824.0; else -> 1.0 }
        return (value * multiplier).toLong()
    }
}

object DownloadStore {
    private var nextId = 0L
    private val mutableItems = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = mutableItems
    private val duplicateAllowed = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    fun allowDuplicate(id: Long) { duplicateAllowed.add(id) }
    fun isDuplicateAllowed(id: Long): Boolean = id in duplicateAllowed
    private val mobileAllowed = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    fun allowMobile(id: Long) { mobileAllowed.add(id) }
    fun isMobileAllowed(id: Long): Boolean = id in mobileAllowed
    private val activeIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    /** True for the first caller per download, so two start paths can never run the same item twice. */
    fun claim(id: Long): Boolean = activeIds.add(id)
    fun release(id: Long) { activeIds.remove(id) }
    fun partialDirName(item: DownloadItem): String = "${item.id}-${item.url.hashCode().toUInt()}"
    fun cleanOrphanedPartials(context: Context) {
        val keep = mutableItems.value.map { partialDirName(it) }.toSet()
        File(context.noBackupFilesDir, "downloads").listFiles()?.forEach { if (it.name !in keep) it.deleteRecursively() }
    }
    @Synchronized fun enqueue(url: String, type: DownloadType, audio: AudioFormat = AudioFormat.MP3, quality: Int = 720, maxSizeBytes: Long? = null, imageJson: String? = null): DownloadItem {
        val item = DownloadItem(id = ++nextId, url = url, title = null, type = type, status = DownloadStatus.QUEUED, progress = 0f, errorMessage = null, outputPath = null, createdAt = System.currentTimeMillis(), audioFormat = audio, quality = quality, maxSizeBytes = maxSizeBytes, imageJson = imageJson); mutableItems.value += item; persist(); return item
    }
    fun update(id: Long, status: DownloadStatus, errorMessage: String? = null, outputPath: String? = null, sizeBytes: Long = 0, errorAction: String? = null) { mutableItems.value = mutableItems.value.map { if (it.id == id) it.copy(status = status, errorAction = errorAction, progress = if (status == DownloadStatus.COMPLETED) 1f else it.progress, errorMessage = errorMessage, outputPath = outputPath ?: it.outputPath, sizeBytes = if (sizeBytes > 0) sizeBytes else it.sizeBytes, etaState = if (status == DownloadStatus.COMPLETED) "DONE" else it.etaState) else it }; persist() }
    fun progress(id: Long, value: Float, snapshot: dev.personal.linkgrab.util.EtaSnapshot, speedBytesPerSecond: Double) { mutableItems.value = mutableItems.value.map { if (it.id == id) it.copy(progress = value.coerceIn(0f, 1f), downloadedBytes = snapshot.downloadedBytes, totalBytes = snapshot.totalBytes, speedBytesPerSecond = speedBytesPerSecond, etaSeconds = snapshot.etaSeconds, etaState = snapshot.state.name) else it }; persist() }
    fun cancel(context: Context, id: Long) {
        YoutubeDL.getInstance().destroyProcessById(id.toString())
        update(id, DownloadStatus.PAUSED)
    }
    fun title(id: Long, value: String) { mutableItems.value = mutableItems.value.map { if (it.id == id) it.copy(title = value) else it }; persist() }
    fun tempPath(id: Long, value: String) { mutableItems.value = mutableItems.value.map { if (it.id == id) it.copy(tempPath = value) else it }; persist() }
    /** [dropFinished]: forget completed/failed items for a clean dashboard, but keep unfinished ones so they can resume. */
    fun init(context: Context, dropFinished: Boolean = false) {
        prefs = context.getSharedPreferences("download_queue", Context.MODE_PRIVATE)
        val json = org.json.JSONArray(prefs?.getString("items", "[]") ?: "[]")
        val restored = (0 until json.length()).mapNotNull {
            runCatching {
                val o = json.getJSONObject(it)
                DownloadItem(
                    o.getLong("id"), o.getString("url"), o.optString("title").ifBlank { null },
                    DownloadType.valueOf(o.getString("type")), DownloadStatus.valueOf(o.getString("status")),
                    o.optDouble("progress", 0.0).toFloat(), o.optString("error").ifBlank { null },
                    o.optString("output").ifBlank { null }, o.optLong("size"), o.optLong("downloaded"),
                    if (o.has("total")) o.optLong("total") else null, o.optDouble("speed"),
                    if (o.has("eta")) o.optLong("eta") else null, o.optString("etaState", "CALCULATING"),
                    o.optLong("created"), AudioFormat.valueOf(o.optString("audio", "MP3")),
                    o.optInt("quality", 720), if (o.has("maxSize")) o.optLong("maxSize") else null,
                    o.optString("tempPath").ifBlank { null },
                    if (o.has("retryAt")) o.optLong("retryAt") else null, o.optInt("retryAttempt", 0),
                    errorAction = o.optString("errAction").ifBlank { null },
                    imageJson = o.optString("imageJson").ifBlank { null }
                )
            }.getOrNull()
        }
        val kept = if (dropFinished) {
            restored
                .filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.PAUSED }
                .map { if (it.status == DownloadStatus.RUNNING) it.copy(status = DownloadStatus.QUEUED, etaState = "CALCULATING", speedBytesPerSecond = 0.0) else it }
        } else restored
        mutableItems.value = kept
        nextId = kept.maxOfOrNull { it.id } ?: 0L
        if (dropFinished) persist()
    }
    private var prefs: android.content.SharedPreferences? = null
    private fun persist() { val json = org.json.JSONArray(); mutableItems.value.forEach { o -> json.put(org.json.JSONObject().apply { put("id",o.id);put("url",o.url);put("title",o.title);put("type",o.type.name);put("status",o.status.name);put("progress",o.progress);put("error",o.errorMessage);put("output",o.outputPath);put("size",o.sizeBytes);put("downloaded",o.downloadedBytes);put("total",o.totalBytes);put("speed",o.speedBytesPerSecond);put("eta",o.etaSeconds);put("etaState",o.etaState);put("created",o.createdAt);put("audio",o.audioFormat.name);put("quality",o.quality);put("maxSize",o.maxSizeBytes);put("tempPath",o.tempPath);put("retryAt",o.retryAt);put("retryAttempt",o.retryAttempt);put("errAction",o.errorAction);put("imageJson",o.imageJson) }) }; prefs?.edit()?.putString("items", json.toString())?.apply() }
}
