package com.music.spotui.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The audio offload only when nothing of ours touches the samples: AutoMix, EQ, spatial, reverb, speed, pitch, and crossfade keep their sound. */
class LocalOffloadTest {
    private fun allowed(
        eqFlat: Boolean = true,
        spatial: Float? = null,
        autoMix: Boolean = false,
        crossfade: Int = 0,
        speed: Float = 1f,
        skip: Boolean = false,
        pitch: Float = 1f,
        reverbEnabled: Boolean = false,
    ) = LocalOffload.allowed(eqFlat, spatial, autoMix, crossfade, speed, skip, pitch, reverbEnabled)

    @Test fun plainPlaybackIsOffloaded() = assertTrue(allowed())

    @Test fun disablingDspKeepsTheCurrentTrackInPcmUntilPauseOrTrackChange() {
        assertFalse(LocalOffload.enabledForTrack(true, false, true, false))
        assertTrue(LocalOffload.enabledForTrack(true, false, false, false))
        assertTrue(LocalOffload.enabledForTrack(true, false, true, true))
        assertTrue(LocalOffload.enabledForTrack(true, true, true, false))
        assertFalse(LocalOffload.enabledForTrack(false, true, true, false))
    }

    @Test fun anyStageOfOursKeepsTheAudioHere() {
        assertFalse(allowed(eqFlat = false))
        assertFalse(allowed(spatial = 1.6f))
        assertFalse(allowed(autoMix = true))
        assertFalse(allowed(crossfade = 6))
        assertFalse(allowed(speed = 1.25f))
        assertFalse(allowed(skip = true))
        assertFalse(allowed(pitch = 0.85f))
        assertFalse(allowed(pitch = 1.2f))
        assertFalse(allowed(reverbEnabled = true))
        assertTrue(allowed(spatial = 1f, pitch = 1f, reverbEnabled = false))
    }

    @Test fun flatEffectsIncludesReverbState() {
        assertTrue(LocalOffload.flatEffects(null, null, null))
        assertTrue(LocalOffload.flatEffects(null, null, ReverbTuning(0f, 0.7f, 0.5f)))
        assertFalse(LocalOffload.flatEffects(null, null, ReverbTuning(0.35f, 0.7f, 0.5f)))
    }

    @Test fun effectivePitchHandlesLinkedUnlinkedAndPodcastTracks() {
        // Unlinked music uses configured pitch and clamps to supported bounds.
        assertEquals(
            0.85f,
            PlaybackPitch.effective(speed = 0.75f, pitch = 0.85f, linkPitchToSpeed = false, isSpeech = false, episodeSpeed = null),
            0.0001f,
        )
        assertEquals(
            PlaybackPitch.MIN_PITCH,
            PlaybackPitch.effective(speed = 1f, pitch = 0.2f, linkPitchToSpeed = false, isSpeech = false, episodeSpeed = null),
            0.0001f,
        )
        assertEquals(
            PlaybackPitch.MAX_PITCH,
            PlaybackPitch.effective(speed = 1f, pitch = 3.0f, linkPitchToSpeed = false, isSpeech = false, episodeSpeed = null),
            0.0001f,
        )

        // Linked tape/vinyl mode tracks speed directly (0.75x speed -> 0.75x pitch).
        assertEquals(
            0.75f,
            PlaybackPitch.effective(speed = 0.75f, pitch = 1.25f, linkPitchToSpeed = true, isSpeech = false, episodeSpeed = null),
            0.0001f,
        )

        // Podcast/speech tracks driven by episodeSpeed keep natural 1.0x pitch even when linked or pitch-shifted.
        assertEquals(
            1.0f,
            PlaybackPitch.effective(speed = 1.5f, pitch = 0.8f, linkPitchToSpeed = true, isSpeech = true, episodeSpeed = 1.5f),
            0.0001f,
        )
        assertEquals(
            1.0f,
            PlaybackPitch.effective(speed = 1.2f, pitch = 0.75f, linkPitchToSpeed = false, isSpeech = true, episodeSpeed = 1.2f),
            0.0001f,
        )

        // Local speech files without an episodeSpeed override still follow standard local settings.
        assertEquals(
            0.75f,
            PlaybackPitch.effective(speed = 0.75f, pitch = 1.0f, linkPitchToSpeed = true, isSpeech = true, episodeSpeed = null),
            0.0001f,
        )
    }
}
