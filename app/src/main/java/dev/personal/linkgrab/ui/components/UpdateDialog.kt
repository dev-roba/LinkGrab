package dev.personal.linkgrab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personal.linkgrab.data.AppUpdater
import dev.personal.linkgrab.data.ReleaseInfo
import dev.personal.linkgrab.ui.theme.Sticker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private sealed interface UpdatePhase {
    data object Ready : UpdatePhase
    data class Downloading(val done: Long, val total: Long) : UpdatePhase
    data class Failed(val message: String) : UpdatePhase
}

/** Release notes, then download + install in one tap. Closing the dialog pauses; tapping UPDATE again resumes. */
@Composable
fun UpdateDialog(release: ReleaseInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<UpdatePhase>(UpdatePhase.Ready) }
    var job by remember { mutableStateOf<Job?>(null) }
    val close = { job?.cancel(); onDismiss() }
    val busy = phase is UpdatePhase.Downloading

    AlertDialog(
        onDismissRequest = close,
        containerColor = Sticker.White,
        shape = RoundedCornerShape(16.dp),
        title = { Text("LinkGrab ${release.version} is out", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${megabytes(release.assetSize)} · ${release.assetName}", fontSize = 12.sp)
                Text(
                    release.notes.trim().take(1_200).ifBlank { "No release notes." },
                    fontSize = 14.sp,
                    modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())
                )
                when (val current = phase) {
                    is UpdatePhase.Downloading -> {
                        val fraction = if (current.total > 0) (current.done.toFloat() / current.total).coerceIn(0f, 1f) else 0f
                        val shape = RoundedCornerShape(8.dp)
                        Box(Modifier.fillMaxWidth().height(16.dp).clip(shape).background(Sticker.Track).border(Sticker.Border, Sticker.Ink, shape)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceAtLeast(0.02f)).background(Sticker.Pink))
                        }
                        Text("Downloading ${(fraction * 100).toInt()}% · ${megabytes(current.done)} of ${megabytes(current.total)}", fontSize = 12.sp)
                    }
                    is UpdatePhase.Failed -> Text(current.message, fontWeight = FontWeight.Bold, color = Sticker.Black)
                    UpdatePhase.Ready -> if (release.sha256 == null) Text("This release has no checksum. Android still checks the signature before installing.", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    job = scope.launch {
                        phase = UpdatePhase.Downloading(0, release.assetSize)
                        try {
                            val file = AppUpdater.download(context, release) { done, total -> phase = UpdatePhase.Downloading(done, total) }
                            when (AppUpdater.install(context, file)) {
                                AppUpdater.InstallResult.STARTED -> onDismiss()
                                AppUpdater.InstallResult.NEEDS_PERMISSION ->
                                    phase = UpdatePhase.Failed("Allow \"Install unknown apps\" for LinkGrab, come back, and tap UPDATE again. The download is kept.")
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Throwable) {
                            phase = UpdatePhase.Failed(failure.message ?: "The update failed.")
                        }
                    }
                }
            ) { Text(if (phase is UpdatePhase.Failed) "RETRY" else "UPDATE") }
        },
        dismissButton = { TextButton(onClick = close) { Text("LATER") } }
    )
}

private fun megabytes(bytes: Long): String = if (bytes <= 0) "?" else "%.1f MB".format(bytes / 1_000_000.0)
