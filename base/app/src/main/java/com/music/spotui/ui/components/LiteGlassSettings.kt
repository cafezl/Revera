package com.music.spotui.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R
import com.music.spotui.data.preferences.LiquidGlassPref
import com.music.spotui.data.preferences.LiteGlassPref
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.shell.LiquidGlassAvailability
import com.music.spotui.ui.immersive.shell.backdrop.BackdropSafeMode
import com.music.spotui.ui.immersive.shell.backdrop.LiteGlassMode
import com.music.spotui.ui.immersive.shell.backdrop.LiteGlassReason
import com.music.spotui.ui.immersive.shell.liquidGlassAvailability
import com.music.spotui.ui.immersive.shell.rememberLiteGlassStatus
import com.music.spotui.ui.screens.OptionRow

@Composable
private fun liteGlassDetail(reason: LiteGlassReason): String = stringResource(
    when (reason) {
        LiteGlassReason.LOW_RAM -> R.string.settings_lite_glass_low_ram
        LiteGlassReason.RENDER_FAILURE -> R.string.settings_lite_glass_render_fallback
        LiteGlassReason.MANUAL, LiteGlassReason.NONE -> R.string.settings_lite_glass_detail
    },
)

private fun toggleLiteGlass(ctx: android.content.Context, enable: Boolean) {
    if (enable) {
        LiteGlassPref.set(ctx, LiteGlassMode.ON)
    } else {
        BackdropSafeMode.resetFailures()
        LiteGlassPref.set(ctx, LiteGlassMode.OFF)
    }
}

/** Liquid Glass switch row for Immersive Settings > Display, aware of Lite Glass overrides. */
@Composable
internal fun ImmersiveLiquidGlassRow() {
    val ctx = LocalContext.current
    val glass = liquidGlassAvailability()
    val lite = rememberLiteGlassStatus()
    val unsupported = glass == LiquidGlassAvailability.UNSUPPORTED
    val blockedByLite = lite.active
    ImmersiveSwitchRow(
        stringResource(R.string.settings_liquid_glass_title),
        checked = LiquidGlassPref.on && !unsupported && !blockedByLite,
        enabled = !unsupported && !blockedByLite,
        onChecked = { LiquidGlassPref.set(ctx, it) },
        detail = stringResource(
            when {
                unsupported -> R.string.settings_liquid_glass_unsupported
                blockedByLite -> R.string.settings_liquid_glass_lite
                glass == LiquidGlassAvailability.REDUCED -> R.string.settings_liquid_glass_reduced
                else -> R.string.settings_liquid_glass_detail
            },
        ),
    )
}

/** Lite Glass (reduced GPU effects) toggle row for Immersive Settings > Display. */
@Composable
internal fun ImmersiveLiteGlassRow() {
    val ctx = LocalContext.current
    val status = rememberLiteGlassStatus()
    ImmersiveSwitchRow(
        stringResource(R.string.settings_lite_glass_title),
        checked = status.active,
        onChecked = { toggleLiteGlass(ctx, it) },
        detail = liteGlassDetail(status.reason),
    )
}

/** Lite Glass (reduced GPU effects) toggle row for Classic Settings > Appearance. */
@Composable
internal fun ClassicLiteGlassSetting() {
    val ctx = LocalContext.current
    val status = rememberLiteGlassStatus()
    OptionRow(
        label = stringResource(R.string.settings_lite_glass_title),
        detail = liteGlassDetail(status.reason),
        checked = status.active,
        onChecked = { toggleLiteGlass(ctx, it) },
    )
}
