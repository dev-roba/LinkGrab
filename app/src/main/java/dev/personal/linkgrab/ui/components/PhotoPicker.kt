package dev.personal.linkgrab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personal.linkgrab.data.ImageItem
import dev.personal.linkgrab.ui.theme.Sticker
import dev.personal.linkgrab.ui.theme.StickerChip
import dev.personal.linkgrab.ui.theme.StickerPill
import dev.personal.linkgrab.ui.theme.sticker

/** Grid of the photos found in a post. Tap to include or skip one; video slides are shown but not selectable. */
@Composable
fun PhotoPicker(
    slides: List<ImageItem>,
    picked: Set<Int>,
    loading: Boolean,
    note: String?,
    onToggle: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            loading -> Text("LOOKING FOR PHOTOS…", style = MaterialTheme.typography.labelLarge)
            slides.isEmpty() -> Text(
                note ?: "No photos found in this link.",
                Modifier.fillMaxWidth().sticker(Sticker.Pink, 16.dp, 4.dp).padding(16.dp),
                color = Sticker.Black,
                fontWeight = FontWeight.Bold
            )
            else -> {
                val photoCount = slides.count { !it.isVideo }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${picked.size} OF $photoCount SELECTED", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StickerChip(label = "ALL", selected = picked.size == photoCount, onClick = onSelectAll, height = 36.dp, fontSize = 12.sp)
                        StickerChip(label = "NONE", selected = picked.isEmpty(), onClick = onSelectNone, height = 36.dp, fontSize = 12.sp)
                    }
                }
                slides.withIndex().chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (position, item) ->
                            PhotoCell(item, position in picked, { onToggle(position) }, Modifier.weight(1f))
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoCell(item: ImageItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .border(if (selected) 4.dp else 2.dp, Sticker.Ink, shape)
            .then(if (item.isVideo) Modifier else Modifier.clickable(onClick = onClick)),
        contentAlignment = Alignment.Center
    ) {
        RemoteImage(item.thumbUrl, Modifier.fillMaxSize().alpha(if (item.isVideo) 0.35f else if (selected) 1f else 0.6f))
        if (item.isVideo) {
            StickerPill("VIDEO")
        } else if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Sticker.Yellow)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("✓", color = Sticker.Black, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}
