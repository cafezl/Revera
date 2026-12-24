package com.music.spotui.ui.immersive.pages

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.data.preferences.ReverbPreset
import com.music.spotui.di.PlaybackPitch
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.ThinSlider
import com.music.spotui.ui.screens.percentStep
import com.music.spotui.ui.screens.percentText
import com.music.spotui.ui.screens.pitchStep
import com.music.spotui.ui.screens.reverbPresetLabel
import com.music.spotui.ui.screens.speedText
import kotlin.math.abs

private val PresetChipShape = RoundedCornerShape(10.dp)

/** Immersive grouped card for built-in stereo Reverb: switch, preset chips, and parameter sliders. */
internal fun LazyListScope.immersiveReverbSection(ctx: Context) {
    immersiveGroup("reverb", headerRes = R.string.reverb_title, footerRes = R.string.reverb_detail) {
        val pref = EqualizerPref
        val selectedPreset = if (!pref.reverbEnabled) ReverbPreset.OFF else pref.reverbPreset
        row {
            ImmersiveSwitchRow(
                title = stringResource(R.string.reverb_enable),
                checked = pref.reverbEnabled,
                onChecked = { pref.setReverbEnabled(ctx, it) },
            )
        }
        row {
            ImmersiveReverbPresetRow(
                selected = selectedPreset,
                onSelect = { pref.setReverbPreset(ctx, it) },
            )
        }
        row {
            ImmersivePercentRow(
                label = stringResource(R.string.reverb_mix),
                value = pref.reverbMix,
                enabled = pref.reverbEnabled,
                onChange = { pref.setReverbMix(ctx, it, save = false) },
                onDone = { pref.saveReverb(ctx) },
            )
        }
        row {
            ImmersivePercentRow(
                label = stringResource(R.string.reverb_room_size),
                value = pref.reverbRoomSize,
                enabled = pref.reverbEnabled,
                onChange = { pref.setReverbRoomSize(ctx, it, save = false) },
                onDone = { pref.saveReverb(ctx) },
            )
        }
        row {
            ImmersivePercentRow(
                label = stringResource(R.string.reverb_damping),
                value = pref.reverbDamping,
                enabled = pref.reverbEnabled,
                onChange = { pref.setReverbDamping(ctx, it, save = false) },
                onDone = { pref.saveReverb(ctx) },
            )
        }
    }
}

/** Immersive grouped card for Pitch: link-to-speed switch, pitch slider, and quick reset. */
internal fun LazyListScope.immersivePitchSection(ctx: Context) {
    immersiveGroup("pitch", headerRes = R.string.pitch_title, footerRes = R.string.pitch_detail) {
        val pref = EqualizerPref
        val displayedPitch = if (pref.linkPitchToSpeed) pref.speed else pref.pitch
        val sliderEnabled = !pref.linkPitchToSpeed
        val canReset = sliderEnabled && abs(pref.pitch - PlaybackPitch.DEFAULT_PITCH) > 0.001f
        row {
            ImmersiveSwitchRow(
                title = stringResource(R.string.pitch_link_speed),
                checked = pref.linkPitchToSpeed,
                onChecked = { pref.setLinkPitchToSpeed(ctx, it) },
                detail = stringResource(R.string.pitch_link_speed_detail),
            )
        }
        row {
            val min = PlaybackPitch.MIN_PITCH
            val max = PlaybackPitch.MAX_PITCH
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
            ) {
                Text(
                    stringResource(R.string.pitch_label),
                    style = Immersive.Body.copy(color = if (sliderEnabled) Immersive.Text else Immersive.TextTertiary),
                    modifier = Modifier.width(64.dp),
                )
                ThinSlider(
                    value = ((displayedPitch - min) / (max - min)).coerceIn(0f, 1f),
                    onValueChange = { if (sliderEnabled) pref.setPitch(ctx, pitchStep(min + it * (max - min)), save = false) },
                    onValueChangeFinished = { if (sliderEnabled) pref.setPitch(ctx, pref.pitch, save = true) },
                    modifier = Modifier.weight(1f),
                    activeColor = if (sliderEnabled) Immersive.Accent else Immersive.TextTertiary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    speedText(displayedPitch),
                    style = Immersive.Caption,
                    modifier = Modifier.width(56.dp),
                    textAlign = TextAlign.End,
                )
            }
        }
        row {
            ImmersiveGroupRow(
                title = stringResource(R.string.pitch_reset),
                enabled = canReset,
                onClick = { pref.setPitch(ctx, PlaybackPitch.DEFAULT_PITCH, save = true) },
            )
        }
    }
}

@Composable
private fun ImmersiveReverbPresetRow(
    selected: ReverbPreset,
    onSelect: (ReverbPreset) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        for (preset in ReverbPreset.entries) {
            val chosen = preset == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(PresetChipShape)
                    .background(if (chosen) Immersive.Accent else Immersive.Text.copy(alpha = 0.08f))
                    .clickable(role = Role.Tab) {
                        if (!chosen) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(preset)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = stringResource(reverbPresetLabel(preset)),
                    style = Immersive.Subhead.copy(
                        color = if (chosen) Color.White else Immersive.TextSecondary,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ImmersivePercentRow(
    label: String,
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
    ) {
        Text(
            label,
            style = Immersive.Body.copy(color = if (enabled) Immersive.Text else Immersive.TextTertiary),
            modifier = Modifier.width(64.dp),
        )
        ThinSlider(
            value = value.coerceIn(0f, 1f),
            onValueChange = { if (enabled) onChange(percentStep(it)) },
            onValueChangeFinished = { if (enabled) onDone() },
            modifier = Modifier.weight(1f),
            activeColor = if (enabled) Immersive.Accent else Immersive.TextTertiary,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            percentText(value),
            style = Immersive.Caption,
            modifier = Modifier.width(56.dp),
            textAlign = TextAlign.End,
        )
    }
}
