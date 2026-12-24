package com.music.spotui.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** The Canvas layout's slot above the title: the video pill fades and scales in inside it. */
@Composable
internal fun VideoSwitchPillSlot(
    show: Boolean,
    pillAboveTitle: Boolean,
    videoOn: Boolean,
    shortWindow: Boolean,
) {
    val pillIn by animateFloatAsState(
        if (show) 1f else 0f, tween(250), label = "pillIn",
    )
    // A short window keeps the pill (32 dp) but not the gap under it.
    Box(modifier = Modifier.fillMaxWidth().height(if (shortWindow) 36.dp else 52.dp), contentAlignment = Alignment.TopCenter) {
        if (pillAboveTitle && pillIn > 0f) com.music.spotui.ui.components.VideoSwitchPill(
            on = videoOn,
            modifier = Modifier
                .padding(bottom = if (shortWindow) 4.dp else 20.dp)
                .graphicsLayer { alpha = pillIn; val k = 0.85f + 0.15f * pillIn; scaleX = k; scaleY = k },
        )
    }
}
