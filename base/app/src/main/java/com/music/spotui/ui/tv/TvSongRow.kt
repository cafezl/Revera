package com.music.spotui.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.spotui.data.entity.SongsModel

private val TvSongRowShape = RoundedCornerShape(8.dp)

/**
 * One song as tv-material's ListItem: its number (or cover), title and artist, and its length;
 * focused, the row turns light with dark words and the number becomes a play sign.
 */
@Composable
internal fun TvSongRow(s: SongsModel, number: Int?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fState = animateFloatAsState(if (focused) 1f else 0f, TvRowFocusSpec, label = "rowFocus")
    val fg = if (focused) TvInverseOnSurface else Color.White
    val sub = if (focused) TvInverseOnSurface.copy(alpha = 0.7f) else TvSubtle
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                val sc = 1f + 0.02f * fState.value
                scaleX = sc
                scaleY = sc
            }
            .clip(TvSongRowShape)
            .drawBehind {
                val a = fState.value
                if (a > 0f) drawRect(TvOnSurface.copy(alpha = a))
            }
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) Box(Modifier.width(36.dp)) {
            if (focused) Icon(Icons.Default.PlayArrow, null, tint = fg, modifier = Modifier.size(20.dp))
            else Text("$number", style = TvType.bodyMedium, color = TvSubtle)
        }
        else TvCover(s.coverUri, Modifier.size(44.dp), RoundedCornerShape(6.dp), seed = s.title)
        Column(Modifier.weight(1f).padding(start = if (number == null) 14.dp else 0.dp)) {
            Text(s.title, style = TvType.bodyLarge, fontWeight = FontWeight.Medium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.singer, style = TvType.bodySmall, color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (s.durationMs > 0) Text(formatMs(s.durationMs.toLong()), style = TvType.bodySmall, color = sub, modifier = Modifier.padding(start = 16.dp))
    }
}
