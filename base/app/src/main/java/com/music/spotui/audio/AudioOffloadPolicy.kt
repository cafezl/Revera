package com.music.spotui.audio

import androidx.annotation.OptIn
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi

/**
 * Decides when Media3 hardware audio offload is safe to enable.
 *
 * Offload saves battery on long playback sessions, but bypasses [AudioProcessor]s
 * (EQ, crossfade/segue DSP, beat visualizer, silence skipping, speed changes).
 */
@OptIn(UnstableApi::class)
object AudioOffloadPolicy {
    data class State(
        val userAllowsOffload: Boolean,
        val equalizerEnabled: Boolean = false,
        val visualizerEnabled: Boolean = false,
        val crossfadeOrAutomixActive: Boolean = false,
        val skipSilenceEnabled: Boolean = false,
        val bitPerfectActive: Boolean = false,
        val playbackSpeed: Float = 1.0f,
        val pitch: Float = 1.0f,
    )

    fun canOffload(state: State): Boolean =
        state.userAllowsOffload &&
            !state.equalizerEnabled &&
            !state.visualizerEnabled &&
            !state.crossfadeOrAutomixActive &&
            !state.skipSilenceEnabled &&
            !state.bitPerfectActive &&
            state.playbackSpeed == 1.0f &&
            state.pitch == 1.0f

    private val enabledPreferences: AudioOffloadPreferences by lazy(LazyThreadSafetyMode.PUBLICATION) {
        AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
            .setIsGaplessSupportRequired(true)
            .setIsSpeedChangeSupportRequired(false)
            .build()
    }

    private val disabledPreferences: AudioOffloadPreferences by lazy(LazyThreadSafetyMode.PUBLICATION) {
        AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
            .build()
    }

    fun toPreferences(state: State): AudioOffloadPreferences =
        if (canOffload(state)) enabledPreferences else disabledPreferences
}
