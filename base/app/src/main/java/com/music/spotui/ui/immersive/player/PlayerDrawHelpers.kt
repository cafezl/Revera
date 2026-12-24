package com.music.spotui.ui.immersive.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate

/**
 * Paints a horizontal sheen band without rebuilding its brush every frame: [brush] spans
 * `0..bandWidth` and is translated to [startX], while the area outside the band is filled flat
 * with [baseColor].
 */
internal fun DrawScope.drawSweepBand(
    brush: Brush,
    baseColor: Color,
    startX: Float,
    bandWidth: Float,
    blendMode: BlendMode = DrawScope.DefaultBlendMode,
) {
    val width = size.width
    val endX = startX + bandWidth
    if (startX > 0f) {
        drawRect(baseColor, topLeft = Offset.Zero, size = Size(minOf(startX, width), size.height), blendMode = blendMode)
    }
    if (endX > 0f && startX < width) {
        translate(left = startX) {
            drawRect(brush, topLeft = Offset.Zero, size = Size(bandWidth, size.height), blendMode = blendMode)
        }
    }
    if (endX < width) {
        val rightStart = maxOf(endX, 0f)
        drawRect(baseColor, topLeft = Offset(rightStart, 0f), size = Size(width - rightStart, size.height), blendMode = blendMode)
    }
}

/** Reuses the hero cover's bottom fade brush while its geometry and fade share stay the same. */
internal class HeroFadeBrushCache {
    private var lastStartY = Float.NaN
    private var lastEndY = Float.NaN
    private var lastFadeShare = Float.NaN
    private var cached: Brush? = null

    fun get(startY: Float, endY: Float, fadeShare: Float): Brush {
        val current = cached
        if (current != null && lastStartY == startY && lastEndY == endY && lastFadeShare == fadeShare) {
            return current
        }
        return Brush.verticalGradient(
            colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - fadeShare)),
            startY = startY,
            endY = endY,
        ).also {
            lastStartY = startY
            lastEndY = endY
            lastFadeShare = fadeShare
            cached = it
        }
    }
}
