package dev.personal.linkgrab.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import dev.personal.linkgrab.model.DownloadType
import java.io.File

object MediaStoreSaver {
    /** [mimeOverride] is for images, whose temp file has no useful extension. */
    fun save(context: Context, source: File, displayName: String, type: DownloadType, mimeOverride: String? = null): Pair<String, String> {
        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val collection: Uri
        val folder: String
        val mime: String
        when (type) {
            DownloadType.VIDEO -> { collection = MediaStore.Video.Media.getContentUri(volume); folder = "Movies/LinkGrab"; mime = "video/mp4" }
            DownloadType.AUDIO -> {
                collection = MediaStore.Audio.Media.getContentUri(volume); folder = "Music/LinkGrab"
                mime = if (source.extension.equals("mp3", true)) "audio/mpeg" else "audio/mp4"
            }
            DownloadType.IMAGE -> { collection = MediaStore.Images.Media.getContentUri(volume); folder = "Pictures/LinkGrab"; mime = mimeOverride ?: "image/jpeg" }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "Could not create media item" }
        try {
            context.contentResolver.openOutputStream(uri)?.use { output -> source.inputStream().use { it.copyTo(output) } }
                ?: error("Could not open media destination")
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            return uri.toString() to mime
        } catch (error: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw error
        }
    }
}
