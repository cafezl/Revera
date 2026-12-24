package com.music.spotui.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.data.preferences.ReverbPreset
import com.music.spotui.di.PlaybackPitch
import com.music.spotui.di.Reverb
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Classic stereo Reverb section: enable switch, preset chips, and Mix / Room / Damping sliders. */
@Composable
internal fun ClassicReverbSection(ctx: Context) {
    val pref = EqualizerPref
    val selectedPreset = if (!pref.reverbEnabled) ReverbPreset.OFF else pref.reverbPreset
    Column {
        Section(R.string.reverb_title)
        OptionRow(
            label = stringResource(R.string.reverb_enable),
            detail = stringResource(R.string.reverb_detail),
            checked = pref.reverbEnabled,
            onChecked = { pref.setReverbEnabled(ctx, it) },
        )
        Chips(
            items = ReverbPreset.entries,
            selected = { it == selectedPreset },
            label = { stringResource(reverbPresetLabel(it)) },
        ) { pref.setReverbPreset(ctx, it) }
        PercentSlider(
            label = stringResource(R.string.reverb_mix),
            value = pref.reverbMix,
            enabled = pref.reverbEnabled,
            onChange = { pref.setReverbMix(ctx, it, save = false) },
            onDone = { pref.saveReverb(ctx) },
        )
        PercentSlider(
            label = stringResource(R.string.reverb_room_size),
            value = pref.reverbRoomSize,
            enabled = pref.reverbEnabled,
            onChange = { pref.setReverbRoomSize(ctx, it, save = false) },
            onDone = { pref.saveReverb(ctx) },
        )
        PercentSlider(
            label = stringResource(R.string.reverb_damping),
            value = pref.reverbDamping,
            enabled = pref.reverbEnabled,
            onChange = { pref.setReverbDamping(ctx, it, save = false) },
            onDone = { pref.saveReverb(ctx) },
        )
    }
}

/** Classic Pitch section: link-to-speed toggle, pitch slider, and quick reset to 1x. */
@Composable
internal fun ClassicPitchSection(ctx: Context) {
    val pref = EqualizerPref
    val displayedPitch = if (pref.linkPitchToSpeed) pref.speed else pref.pitch
    val sliderEnabled = !pref.linkPitchToSpeed
    val canReset = sliderEnabled && abs(pref.pitch - PlaybackPitch.DEFAULT_PITCH) > 0.001f
    Column {
        Section(R.string.pitch_title)
        OptionRow(
            label = stringResource(R.string.pitch_link_speed),
            detail = stringResource(R.string.pitch_link_speed_detail),
            checked = pref.linkPitchToSpeed,
            onChecked = { pref.setLinkPitchToSpeed(ctx, it) },
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        ) {
            Text(
                stringResource(R.string.pitch_label),
                color = if (sliderEnabled) AppText else AppMuted,
                fontSize = 13.sp,
                modifier = Modifier.width(64.dp),
            )
            Slider(
                value = displayedPitch.coerceIn(PlaybackPitch.MIN_PITCH, PlaybackPitch.MAX_PITCH),
                onValueChange = { pref.setPitch(ctx, pitchStep(it), save = false) },
                onValueChangeFinished = { pref.setPitch(ctx, pref.pitch, save = true) },
                valueRange = PlaybackPitch.MIN_PITCH..PlaybackPitch.MAX_PITCH,
                enabled = sliderEnabled,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = AppAccent,
                    activeTrackColor = AppAccent,
                    inactiveTrackColor = tone(0xFF3A3A3A),
                ),
            )
            Text(
                speedText(displayedPitch),
                color = AppMuted,
                fontSize = 12.sp,
                modifier = Modifier.width(64.dp).padding(start = 8.dp),
            )
        }
        Text(
            stringResource(R.string.pitch_detail),
            color = AppMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Text(
            stringResource(R.string.pitch_reset),
            color = if (canReset) AppAccent else AppMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(50))
                .clickable(enabled = canReset) { pref.setPitch(ctx, PlaybackPitch.DEFAULT_PITCH, save = true) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun PercentSlider(
    label: String,
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    ) {
        Text(label, color = if (enabled) AppText else AppMuted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
        Slider(
            value = value.coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM),
            onValueChange = { onChange(percentStep(it)) },
            onValueChangeFinished = onDone,
            valueRange = Reverb.MIN_PARAM..Reverb.MAX_PARAM,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = AppAccent,
                activeTrackColor = AppAccent,
                inactiveTrackColor = tone(0xFF3A3A3A),
            ),
        )
        Text(
            percentText(value),
            color = AppMuted,
            fontSize = 12.sp,
            modifier = Modifier.width(64.dp).padding(start = 8.dp),
        )
    }
}

/** Pitch quantized in 0.05x steps, snapping cleanly to 1.0x. */
internal fun pitchStep(value: Float): Float {
    val stepped = (value * 20f).roundToInt() / 20f
    return if (abs(stepped - 1f) < 0.001f) 1f else stepped.coerceIn(PlaybackPitch.MIN_PITCH, PlaybackPitch.MAX_PITCH)
}

/** Normalized 0..1 audio effect parameter quantized to whole percent steps. */
internal fun percentStep(value: Float): Float =
    ((value.coerceIn(0f, 1f) * 100f).roundToInt() / 100f).coerceIn(0f, 1f)

/** Locale-formatted percentage string (e.g. "48%"). */
internal fun percentText(value: Float): String =
    NumberFormat.getPercentInstance(Locale.getDefault()).format(percentStep(value).toDouble())

internal fun reverbPresetLabel(preset: ReverbPreset): Int = when (preset) {
    ReverbPreset.OFF -> R.string.reverb_preset_off
    ReverbPreset.ROOM -> R.string.reverb_preset_room
    ReverbPreset.HALL -> R.string.reverb_preset_hall
    ReverbPreset.SLOWED -> R.string.reverb_preset_slowed
    ReverbPreset.CUSTOM -> R.string.reverb_preset_custom
}
