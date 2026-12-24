package com.music.spotui.di

/**
 * Pure playback pitch calculation for the local player:
 * - Speech/podcast tracks driven by [episodeSpeed] preserve natural 1.0x pitch.
 * - When [linkPitchToSpeed] is enabled, pitch matches [speed] (tape/vinyl slowdown with pure
 *   resampling and zero WSOLA time-stretch artifacts).
 * - Otherwise uses [pitch] clamped to [MIN_PITCH]..[MAX_PITCH].
 */
internal object PlaybackPitch {
    const val MIN_PITCH = 0.5f
    const val MAX_PITCH = 2.0f
    const val DEFAULT_PITCH = 1.0f

    fun effective(
        speed: Float,
        pitch: Float,
        linkPitchToSpeed: Boolean,
        isSpeech: Boolean,
        episodeSpeed: Float?,
    ): Float = when {
        isSpeech && episodeSpeed != null -> DEFAULT_PITCH
        linkPitchToSpeed -> speed.coerceIn(MIN_PITCH, MAX_PITCH)
        else -> pitch.coerceIn(MIN_PITCH, MAX_PITCH)
    }
}

/** When the local player may hand its audio to the phone's DSP (see LocalPlayer.offload); pure, unit-tested. */
internal object LocalOffload {
    fun flatEffects(eq: EqTuning?, spatialWidth: Float?, reverb: ReverbTuning? = null): Boolean =
        (eq?.flat ?: true) && spatialFlat(spatialWidth) && reverbFlat(reverb)

    private fun spatialFlat(spatialWidth: Float?): Boolean = spatialWidth == null || spatialWidth <= 1f

    private fun reverbFlat(reverb: ReverbTuning?): Boolean = reverb == null || !reverb.active

    /**
     * Only when no stage of ours changes the samples, as Media3 leaves them out in offload:
     * the equalizer off or flat, no spatial width (null or 1), reverb off, AutoMix and the
     * crossfade off, speed and pitch at 1, no silence skipping.
     */
    fun allowed(
        eqFlat: Boolean,
        spatialWidth: Float?,
        autoMix: Boolean,
        crossfadeSeconds: Int,
        speed: Float,
        skipSilence: Boolean,
        pitch: Float = 1f,
        reverbEnabled: Boolean = false,
    ): Boolean = eqFlat &&
        spatialFlat(spatialWidth) &&
        !reverbEnabled &&
        !autoMix &&
        crossfadeSeconds <= 0 &&
        speed == 1f &&
        pitch == 1f &&
        !skipSilence

    /** Adding DSP requires PCM immediately. Returning to offload can wait for a pause or new track. */
    fun enabledForTrack(allowed: Boolean, alreadyEnabled: Boolean, playWhenReady: Boolean, trackBoundary: Boolean): Boolean =
        allowed && (alreadyEnabled || !playWhenReady || trackBoundary)
}
