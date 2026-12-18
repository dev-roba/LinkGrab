package dev.personal.linkgrab.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.ui.graphics.vector.ImageVector
import dev.personal.linkgrab.model.DownloadType

fun DownloadType.label(): String = when (this) {
    DownloadType.VIDEO -> "VIDEO"
    DownloadType.AUDIO -> "AUDIO"
    DownloadType.IMAGE -> "PHOTO"
}

/** The MediaStore folder (under /LinkGrab) that holds this kind of download. */
fun DownloadType.folder(): String = when (this) {
    DownloadType.VIDEO -> "Movies"
    DownloadType.AUDIO -> "Music"
    DownloadType.IMAGE -> "Pictures"
}

fun DownloadType.icon(): ImageVector = when (this) {
    DownloadType.VIDEO -> Icons.Default.Videocam
    DownloadType.AUDIO -> Icons.Default.AudioFile
    DownloadType.IMAGE -> Icons.Default.Image
}
