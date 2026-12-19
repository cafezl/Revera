package com.music.spotui.vibes

import kotlin.math.pow

/**
 * Clean-room color/accent helper for custom theme presets ("vibes").
 * Computes WCAG relative luminance, contrast ratio, and safe foreground color
 * without pulling in Material color-utilities dependencies.
 */
object VibeAccent {
    data class Preset(
        val id: String,
        val label: String,
        val accentArgb: Long,
        val surfaceTintArgb: Long,
    )

    val presets: List<Preset> = listOf(
        Preset("midnight", "Midnight", 0xFF6EA8FEL, 0xFF0E1420L),
        Preset("emerald", "Emerald", 0xFF3DDC84L, 0xFF0C1A13L),
        Preset("amber", "Amber", 0xFFFFB74DL, 0xFF1D150BL),
        Preset("crimson", "Crimson", 0xFFFF5E6CL, 0xFF1F0D10L),
        Preset("violet", "Violet", 0xFFA78BFAL, 0xFF141022L),
        Preset("mono", "Mono", 0xFFE5E7EBL, 0xFF121316L),
    )

    fun relativeLuminance(argb: Long): Double {
        val r = channelToLinear(((argb shr 16) and 0xFF).toInt())
        val g = channelToLinear(((argb shr 8) and 0xFF).toInt())
        val b = channelToLinear((argb and 0xFF).toInt())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(fgArgb: Long, bgArgb: Long): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    /**
     * Picks black or white text maximizing WCAG contrast against [backgroundArgb].
     */
    fun bestOnColor(backgroundArgb: Long): Long {
        val black = 0xFF000000L
        val white = 0xFFFFFFFFL
        return if (contrastRatio(black, backgroundArgb) >= contrastRatio(white, backgroundArgb)) {
            black
        } else {
            white
        }
    }

    fun meetsAaNormalText(fgArgb: Long, bgArgb: Long): Boolean =
        contrastRatio(fgArgb, bgArgb) >= 4.5

    fun byId(id: String): Preset =
        presets.firstOrNull { it.id == id } ?: presets.first()

    private fun channelToLinear(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
}
