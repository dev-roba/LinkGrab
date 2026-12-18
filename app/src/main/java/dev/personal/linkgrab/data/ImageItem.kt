package dev.personal.linkgrab.data

/** One photo (or video slide) inside a post. [index] is its position in the post, starting at 0. */
data class ImageItem(
    val url: String,
    val thumbUrl: String,
    val width: Int,
    val height: Int,
    val isVideo: Boolean,
    val index: Int
)

data class ImageResolution(
    val items: List<ImageItem>,
    val title: String?,
    val uploader: String?,
    val source: String
) {
    val photos: List<ImageItem> get() = items.filter { !it.isVideo }
}
