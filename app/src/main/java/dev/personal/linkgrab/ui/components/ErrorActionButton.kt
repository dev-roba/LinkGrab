package dev.personal.linkgrab.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personal.linkgrab.ui.theme.Sticker
import dev.personal.linkgrab.ui.theme.StickerButton
import dev.personal.linkgrab.util.ErrorAction

/** The one-tap fix shown under an error message. */
@Composable
fun ErrorActionButton(action: ErrorAction, onClick: () -> Unit, modifier: Modifier = Modifier) {
    StickerButton(
        text = action.label,
        onClick = onClick,
        modifier = modifier,
        container = Sticker.Ink,
        content = Sticker.Yellow,
        height = 44.dp,
        radius = 12.dp,
        shadowOffset = 3.dp,
        fontSize = 14.sp
    )
}
