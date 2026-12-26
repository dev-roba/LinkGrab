package dev.personal.linkgrab.ui.home

import androidx.compose.runtime.collectAsState
import dev.personal.linkgrab.ui.components.UpdateDialog
import dev.personal.linkgrab.data.UpdateState
import dev.personal.linkgrab.data.ReleaseInfo
import androidx.compose.foundation.clickable
import android.content.Intent
import android.net.Uri
import dev.personal.linkgrab.data.InstagramCookieStore
import dev.personal.linkgrab.data.QuickPreview
import dev.personal.linkgrab.data.YtDlpUpdater
import dev.personal.linkgrab.data.ImageItem
import dev.personal.linkgrab.data.ImageParsing
import dev.personal.linkgrab.data.ImageResolver
import dev.personal.linkgrab.ui.components.ErrorActionButton
import dev.personal.linkgrab.ui.components.PhotoPicker
import dev.personal.linkgrab.ui.components.folder
import dev.personal.linkgrab.ui.components.icon
import dev.personal.linkgrab.ui.settings.SettingsFlags
import dev.personal.linkgrab.util.BatteryExemption
import dev.personal.linkgrab.util.ErrorAction
import dev.personal.linkgrab.util.ErrorActions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personal.linkgrab.LinkGrabApp
import dev.personal.linkgrab.data.UrlParser
import dev.personal.linkgrab.data.MediaInfoFetcher
import dev.personal.linkgrab.data.MediaInfoSizer
import dev.personal.linkgrab.model.DownloadStatus
import dev.personal.linkgrab.model.DownloadType
import dev.personal.linkgrab.service.DownloadService
import dev.personal.linkgrab.service.DownloadStore
import dev.personal.linkgrab.service.DownloadLaterScheduler
import dev.personal.linkgrab.ui.components.MetadataCard
import dev.personal.linkgrab.ui.components.UrlInputBar
import dev.personal.linkgrab.ui.components.ClipboardBanner
import dev.personal.linkgrab.ui.components.FetchingArrow
import dev.personal.linkgrab.ui.components.SavedSticker
import dev.personal.linkgrab.ui.components.rememberNotificationPermissionRequester
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import dev.personal.linkgrab.ui.theme.Sticker
import dev.personal.linkgrab.ui.theme.StickerButton
import dev.personal.linkgrab.ui.theme.StickerChip
import dev.personal.linkgrab.ui.theme.StickerPill
import dev.personal.linkgrab.ui.theme.PopPill
import dev.personal.linkgrab.ui.theme.sticker
import dev.personal.linkgrab.util.ErrorMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    else -> "%.0f KB".format(bytes / 1_000.0)
}

private data class Preview(val title: String, val thumbnail: String?, val duration: Int, val uploader: String?, val videoSizeBytes: Long?, val audioSizeBytes: Long?)

@Composable
fun HomeScreen(initialUrl: String? = null, onOpenSettings: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as LinkGrabApp
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val settings by app.settingsRepository.settings.collectAsState(initial = dev.personal.linkgrab.model.AppSettings())
    val jobs by DownloadStore.items.collectAsState()
    var input by remember(initialUrl) { mutableStateOf(initialUrl.orEmpty()) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var type by remember { mutableStateOf(DownloadType.VIDEO) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var sizeLimitMb by remember { mutableStateOf<Int?>(null) }
    var duplicate by remember { mutableStateOf(false) }
    var showBatteryPrompt by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
    val availableUpdate by UpdateState.available.collectAsState()
    var errorAction by remember { mutableStateOf<ErrorAction?>(null) }
    var slides by remember { mutableStateOf<List<ImageItem>>(emptyList()) }
    var slidesFor by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var photosLoading by remember { mutableStateOf(false) }
    var photosNote by remember { mutableStateOf<String?>(null) }
    var photoTitle by remember { mutableStateOf<String?>(null) }
    var showWelcome by remember { mutableStateOf(!context.getSharedPreferences("onboarding", 0).getBoolean("seen", false)) }
    val scheduled by produceState(initialValue = 0) {
        value = withContext(Dispatchers.IO) { androidx.work.WorkManager.getInstance(context).getWorkInfosByTag("linkgrab-scheduled").get().filter { !it.state.isFinished }.size }
    }
    val activeCount = jobs.count { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }
    var pillFlash by remember { mutableStateOf<String?>(null) }
    var grabbing by remember { mutableStateOf(false) }
    var clipLink by remember { mutableStateOf<String?>(null) }
    var lastClip by remember { mutableStateOf<String?>(null) }
    var clipTick by remember { mutableStateOf(0) }
    val requestNotifications = rememberNotificationPermissionRequester()
    val hostActivity = context as? androidx.activity.ComponentActivity
    DisposableEffect(hostActivity) {
        val observer = object : androidx.lifecycle.LifecycleEventObserver {
            override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: androidx.lifecycle.Lifecycle.Event) {
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) clipTick++
            }
        }
        hostActivity?.lifecycle?.addObserver(observer)
        onDispose { hostActivity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(clipTick) {
        delay(350)
        val link = clipboard.getText()?.text?.let { UrlParser.extractUrls(it).firstOrNull() }
        if (link != null && link != lastClip && input.isBlank()) clipLink = link
    }
    val completedCount = jobs.count { it.status == DownloadStatus.COMPLETED }
    var lastCompleted by remember { mutableStateOf(completedCount) }
    LaunchedEffect(completedCount) {
        if (completedCount > lastCompleted) pillFlash = "SAVED!"
        lastCompleted = completedCount
    }
    LaunchedEffect(pillFlash) { if (pillFlash != null) { delay(1800); pillFlash = null } }
    // Clipboard links are offered by the "Link found. GRAB?" banner instead of being pasted automatically.
    // Title + thumbnail from a fast web call, shown while yt-dlp (slow to start) is still working.
    val showQuickPreview: (String) -> Unit = { url ->
        scope.launch(Dispatchers.IO) {
            val quick = QuickPreview.fetch(url)
            withContext(Dispatchers.Main) {
                val current = UrlParser.extractUrls(input).firstOrNull() ?: UrlParser.normalizeUrl(input)
                if (quick != null && preview == null && loading && current == url) {
                    input = url
                    preview = Preview(quick.title, quick.thumbnail, 0, null, null, null)
                }
            }
        }
    }
    fun photoJson(): String = ImageParsing.toPickJson(photoTitle, picked.sorted().mapNotNull { slides.getOrNull(it) })
    // Looks up the photos in a link. true = photos are showing, false = the link has none, null = the lookup failed (error is set).
    suspend fun resolvePhotos(url: String): Boolean? {
        val result = withContext(Dispatchers.IO) { runCatching { ImageResolver.resolve(context, url) } }
        val resolution = result.getOrElse { failure ->
            android.util.Log.w("LinkGrab", "photo lookup failed for $url", failure)
            error = ErrorMapper.map(failure, context).message
            errorAction = ErrorActions.forThrowable(failure, url, InstagramCookieStore.load(context).isNotBlank())
            return null
        }
        val firstPhoto = resolution.photos.firstOrNull()
        if (firstPhoto == null) { photosNote = "No photos found in this link. Try the VIDEO tab."; return false }
        input = url
        slides = resolution.items
        slidesFor = url
        picked = resolution.items.indices.filter { !resolution.items[it].isVideo }.toSet()
        photoTitle = resolution.uploader ?: resolution.title
        photosNote = null
        if (preview == null) preview = Preview(photoTitle ?: "Photos", firstPhoto.thumbUrl, 0, resolution.uploader, null, null)
        type = DownloadType.IMAGE
        return true
    }
    // One place for "look up this link": Instagram posts check for photos first; any other link that turns out
    // to have no video is retried as a photo post.
    val fetchPreview: (String) -> Unit = { url ->
        loading = true
        error = null
        showQuickPreview(url)
        scope.launch {
            if (ImageParsing.preferPhotosFirst(url) && resolvePhotos(url) != false) {
                loading = false
                return@launch
            }
            try {
                val info = withContext(Dispatchers.IO) { MediaInfoFetcher.fetch(context, url) }
                input = url
                preview = Preview(info.title ?: "Untitled", info.thumbnail, info.duration, info.uploader, MediaInfoSizer.estimate(info, false), MediaInfoSizer.estimate(info, true))
            } catch (failure: Throwable) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                android.util.Log.w("LinkGrab", "getInfo failed for $url", failure)
                val photos = if (ImageParsing.looksLikePhotoPost(failure, url)) resolvePhotos(url) else false
                if (photos == false) {
                    error = ErrorMapper.map(failure, context).message
                    errorAction = ErrorActions.forThrowable(failure, url, InstagramCookieStore.load(context).isNotBlank())
                }
            }
            loading = false
        }
    }
    LaunchedEffect(input) {
        val url = UrlParser.extractUrls(input).firstOrNull() ?: UrlParser.normalizeUrl(input)
        if (url != null && preview == null && !loading) {
            delay(300)
            if (type == DownloadType.IMAGE) type = DownloadType.VIDEO
            fetchPreview(url)
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header: wordmark + status pill
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("LINKGRAB", fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                PopPill(pillFlash ?: if (activeCount > 0) "$activeCount downloading" else "Ready", highlight = pillFlash != null)
            }
        }
        availableUpdate?.let { release ->
            item {
                Row(
                    Modifier.fillMaxWidth().sticker(Sticker.Blue, 16.dp, 4.dp).clickable { showUpdate = release }.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("UPDATE AVAILABLE · ${release.version}", color = Sticker.OnBlue, fontWeight = FontWeight.Bold)
                    Text("TAP", color = Sticker.OnBlue, fontWeight = FontWeight.Bold)
                }
            }
        }
        // Headline
        item {
            Column {
                Text("GRAB\nANY\nTHING.", fontSize = 56.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)
                Text("Share a link here, or paste one below.", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                if (scheduled > 0) Text("$scheduled scheduled download${if (scheduled == 1) "" else "s"} waiting for Wi‑Fi and charging", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            }
        }
        clipLink?.let { link ->
            if (input.isBlank()) item {
                ClipboardBanner(
                    link = link,
                    onGrab = { input = link; lastClip = link; clipLink = null },
                    onDismiss = { lastClip = link; clipLink = null }
                )
            }
        }
        // Input + multi-link actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                UrlInputBar(value = input, onValueChange = { input = it; preview = null }, onPasteFromClipboard = { clipboard.getText()?.text?.let { input = it } }, onSubmit = {
                    val url = UrlParser.extractUrls(input).firstOrNull() ?: UrlParser.normalizeUrl(input)
                    if (url == null) { error = "Paste a public web link. Links must start with http:// or https://."; return@UrlInputBar }
                    input = url
                    if (type == DownloadType.IMAGE) type = DownloadType.VIDEO
                    fetchPreview(url)
                })
                val allUrls = UrlParser.extractUrls(input)
                if (allUrls.size > 1) {
                    Text("${allUrls.size} links detected", style = MaterialTheme.typography.titleMedium)
                    StickerButton(
                        text = "QUEUE ALL NOW",
                        onClick = { allUrls.forEach { DownloadService.enqueue(context, it, DownloadType.VIDEO, settings.audioFormat, settings.qualityCeiling) }; input = "" },
                        modifier = Modifier.fillMaxWidth()
                    )
                    StickerButton(
                        text = "DOWNLOAD LATER · WI‑FI + CHARGING",
                        onClick = { allUrls.forEach { DownloadLaterScheduler.schedule(context, it, DownloadType.VIDEO, settings.audioFormat, settings.qualityCeiling) }; input = "" },
                        modifier = Modifier.fillMaxWidth(),
                        container = Sticker.White,
                        content = Sticker.Ink,
                        fontSize = 14.sp,
                        maxLines = 2
                    )
                }
            }
        }
        if (loading && preview == null) item {
            Column(Modifier.fillMaxWidth().sticker(Sticker.White, 16.dp, 4.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FetchingArrow()
                Text("Checking the link. One moment.", fontSize = 13.sp)
            }
        }
        error?.let { message -> item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message, Modifier.fillMaxWidth().sticker(Sticker.Pink, 16.dp, 4.dp).padding(16.dp), color = Sticker.Black, fontWeight = FontWeight.Bold)
                errorAction?.let { action ->
                    ErrorActionButton(action, modifier = Modifier.fillMaxWidth(), onClick = {
                        when (action) {
                            ErrorAction.INSTAGRAM_LOGIN -> { SettingsFlags.openInstagram = true; onOpenSettings() }
                            ErrorAction.UPDATE_ENGINE -> scope.launch {
                                YtDlpUpdater.update(context)
                                val again = input
                                input = ""; delay(60); input = again
                            }
                            else -> Unit
                        }
                    })
                }
            }
        } }
        preview?.let { data -> item {
            val grabProgress by animateFloatAsState(if (grabbing) 1f else 0f, tween(320), label = "grab")
            Column(
                modifier = Modifier.graphicsLayer {
                    translationY = grabProgress * 260.dp.toPx()
                    alpha = 1f - grabProgress
                    scaleX = 1f - 0.08f * grabProgress
                    scaleY = 1f - 0.08f * grabProgress
                },
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetadataCard(
                    title = data.title,
                    thumbnailUrl = data.thumbnail,
                    duration = if (data.duration > 0) "%d:%02d".format(data.duration / 60, data.duration % 60) else null,
                    uploader = data.uploader,
                    estimatedSizeBytes = when (type) { DownloadType.VIDEO -> data.videoSizeBytes; DownloadType.AUDIO -> data.audioSizeBytes; DownloadType.IMAGE -> null },
                    downloadType = type
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StickerChip(label = "VIDEO · ${settings.qualityCeiling}p", selected = type == DownloadType.VIDEO, onClick = { type = DownloadType.VIDEO }, modifier = Modifier.weight(1f), height = 60.dp, fontSize = 13.sp)
                    StickerChip(label = "AUDIO · ${settings.audioFormat.name}", selected = type == DownloadType.AUDIO, onClick = { type = DownloadType.AUDIO }, modifier = Modifier.weight(1f), height = 60.dp, fontSize = 13.sp)
                    StickerChip(label = "PHOTOS", selected = type == DownloadType.IMAGE, onClick = { type = DownloadType.IMAGE; if (slidesFor != input && !photosLoading) { photosLoading = true; scope.launch { resolvePhotos(input); photosLoading = false } } }, modifier = Modifier.weight(1f), height = 60.dp, fontSize = 13.sp)
                }
                if (type == DownloadType.IMAGE) {
                    PhotoPicker(
                        slides = if (slidesFor == input) slides else emptyList(),
                        picked = picked,
                        loading = photosLoading,
                        note = photosNote,
                        onToggle = { position -> picked = if (position in picked) picked - position else picked + position },
                        onSelectAll = { picked = slides.indices.filter { !slides[it].isVideo }.toSet() },
                        onSelectNone = { picked = emptySet() }
                    )
                } else {
                Text("SIZE LIMIT (OPTIONAL)", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(end = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf<Int?>(null, 30, 50, 100).forEach { limit ->
                        StickerChip(label = limit?.let { "$it MB" } ?: "No limit", selected = sizeLimitMb == limit, onClick = { sizeLimitMb = limit }, selectedColor = Sticker.Pink, selectedContent = Sticker.Black, height = 44.dp, fontSize = 14.sp)
                    }
                }
                }
                StickerButton(
                    text = if (type == DownloadType.IMAGE) "SAVE ${picked.size} PHOTO${if (picked.size == 1) "" else "S"}" else "DOWNLOAD NOW",
                    onClick = { if (app.historyRepository.hasDownloaded(input, type.name)) duplicate = true else { DownloadService.enqueue(context, input, type, settings.audioFormat, settings.qualityCeiling, sizeLimitMb?.times(1_000_000L), imageJson = if (type == DownloadType.IMAGE) photoJson() else null); pillFlash = "GRABBED!"; requestNotifications(); if (BatteryExemption.shouldPrompt(context)) showBatteryPrompt = true; grabbing = true; scope.launch { delay(340); preview = null; input = ""; grabbing = false } } },
                    modifier = Modifier.fillMaxWidth(),
                    container = Sticker.Ink,
                    content = Sticker.Yellow,
                    height = 72.dp,
                    radius = 18.dp,
                    shadowOffset = 6.dp,
                    shadowColor = Sticker.Pink,
                    haptic = true,
                    fontSize = 22.sp,
                    enabled = !grabbing && (type != DownloadType.IMAGE || picked.isNotEmpty())
                )
                if (type != DownloadType.IMAGE) StickerButton(
                    text = "DOWNLOAD LATER · WI‑FI + CHARGING",
                    onClick = { DownloadLaterScheduler.schedule(context, input, type, settings.audioFormat, qualityForLimit(settings.qualityCeiling, sizeLimitMb, data.videoSizeBytes)); preview = null; input = "" },
                    modifier = Modifier.fillMaxWidth(),
                    container = Sticker.White,
                    content = Sticker.Ink,
                    fontSize = 14.sp,
                    maxLines = 2
                )
                Text(
                    "Saves to ${type.folder()}/LinkGrab",
                    Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } }
        if (jobs.isNotEmpty()) {
            item { Text("DOWNLOAD QUEUE", style = MaterialTheme.typography.titleLarge) }
            items(jobs, key = { it.id }) { job ->
                Column(Modifier.fillMaxWidth().sticker(Sticker.White, 16.dp, 4.dp)) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(job.type.icon(), contentDescription = job.type.name) },
                        headlineContent = { Text(job.title ?: "Preparing…", maxLines = 2) },
                        supportingContent = { Text(queueDetail(job)) },
                        trailingContent = { when (job.status) { DownloadStatus.RUNNING, DownloadStatus.QUEUED -> TextButton(onClick = { DownloadStore.cancel(context, job.id) }) { Text("Pause") }; DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED -> TextButton(onClick = { DownloadService.resume(context, job.id) }) { Text("Resume") }; else -> Text("Saved") } }
                    )
                    if (job.status == DownloadStatus.RUNNING) {
                        LinearProgressIndicator(
                            progress = { job.progress.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            color = Sticker.Ink,
                            trackColor = Sticker.Track
                        )
                    }
                }
            }
        }
    }
    SavedSticker(visible = pillFlash == "SAVED!")
    showUpdate?.let { UpdateDialog(it) { showUpdate = null } }
    if (showBatteryPrompt) AlertDialog(
        onDismissRequest = { showBatteryPrompt = false; BatteryExemption.markPrompted(context) },
        title = { Text("Keep downloads alive") },
        text = { Text("Some phones stop background downloads to save battery. Allow LinkGrab to run unrestricted so big downloads finish with the screen off.") },
        confirmButton = { TextButton({ BatteryExemption.markPrompted(context); showBatteryPrompt = false; runCatching { context.startActivity(BatteryExemption.requestIntent(context)) }.onFailure { runCatching { context.startActivity(BatteryExemption.fallbackIntent()) } } }) { Text("Allow") } },
        dismissButton = { TextButton({ BatteryExemption.markPrompted(context); showBatteryPrompt = false }) { Text("Not now") } }
    )
    if (duplicate) AlertDialog(onDismissRequest = { duplicate = false }, title = { Text("Already downloaded") }, text = { Text("You already downloaded this item. Open the existing copy or download it again?") }, confirmButton = { TextButton({ app.historyRepository.find(input, type.name)?.let { existing -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(existing.mediaUri), existing.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }; duplicate = false }) { Text("Open existing") } }, dismissButton = { TextButton({ DownloadService.enqueue(context, input, type, settings.audioFormat, settings.qualityCeiling, sizeLimitMb?.times(1_000_000L), force = true, imageJson = if (type == DownloadType.IMAGE) photoJson() else null); duplicate = false; preview = null; input = "" }) { Text("Download again") } })
    if (showWelcome) AlertDialog(onDismissRequest = { showWelcome = false; context.getSharedPreferences("onboarding", 0).edit().putBoolean("seen", true).apply() }, title = { Text("Welcome to LinkGrab") }, text = { Text("Share links from your apps, paste a link, or use the clipboard tile. Downloads are saved in Movies/LinkGrab or Music/LinkGrab. Scheduled downloads wait for Wi‑Fi and charging.") }, confirmButton = { Button({ showWelcome = false; context.getSharedPreferences("onboarding", 0).edit().putBoolean("seen", true).apply() }) { Text("Got it") } })
}

private fun qualityForLimit(default: Int, limitMb: Int?, estimatedVideoBytes: Long?): Int {
    if (limitMb == null || estimatedVideoBytes == null || estimatedVideoBytes <= limitMb * 1_000_000L) return default
    return when {
        estimatedVideoBytes <= limitMb * 2_000_000L -> 480
        else -> 360
    }
}

private fun queueDetail(job: dev.personal.linkgrab.model.DownloadItem): String = when (job.status) {
    DownloadStatus.RUNNING -> when (job.etaState) {
        "STALLED" -> "Stalled — retry"
        "ESTIMATING" -> "${formatBytes(job.downloadedBytes)} of ${job.totalBytes?.let(::formatBytes) ?: "unknown size"} · ${dev.personal.linkgrab.util.EtaFormatter.speed(job.speedBytesPerSecond)} · ${dev.personal.linkgrab.util.EtaFormatter.duration(job.etaSeconds)} left"
        else -> "Preparing… ${(job.progress * 100).toInt()}%"
    }
    DownloadStatus.FAILED -> job.errorMessage ?: "Failed"
    DownloadStatus.PAUSED -> "Paused — resume when ready"
    DownloadStatus.COMPLETED -> "Saved to ${job.type.folder()}/LinkGrab · ${formatBytes(job.sizeBytes)}"
    else -> job.status.name.lowercase().replaceFirstChar { it.titlecase() }
}
