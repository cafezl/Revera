package com.music.spotui.audio

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * Clean-room bit-perfect output policy.
 *
 * Determines whether the current output device and DSP flags allow bypassing
 * Android's software mixer/EQ path for lossless PCM playback.
 */
object BitPerfect {
    data class Decision(
        val eligible: Boolean,
        val reason: String,
        val bypassDsp: Boolean,
        val preferredOutputDeviceId: Int? = null,
    )

    private val DECISION_DISABLED = Decision(false, "disabled", bypassDsp = false)
    private val DECISION_LOSSY = Decision(false, "lossy_source", bypassDsp = false)
    private val DECISION_EQ = Decision(false, "eq_active", bypassDsp = false)
    private val DECISION_CROSSFADE = Decision(false, "crossfade_active", bypassDsp = false)
    private val DECISION_NORMALIZATION = Decision(false, "normalization_active", bypassDsp = false)
    private val DECISION_SPEED = Decision(false, "speed_modified", bypassDsp = false)
    private val DECISION_NO_DEVICE = Decision(false, "no_device", bypassDsp = false)
    private val DECISION_WIRELESS = Decision(false, "wireless_or_speaker", bypassDsp = false)

    private val cachedMediaAudioAttributes: AudioAttributes by lazy(LazyThreadSafetyMode.PUBLICATION) {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    fun evaluate(
        userEnabled: Boolean,
        activeDevice: AudioDeviceInfo?,
        equalizerEnabled: Boolean,
        crossfadeActive: Boolean,
        playbackSpeed: Float,
        normalizeVolume: Boolean,
        isLosslessSource: Boolean,
    ): Decision {
        if (!userEnabled) return DECISION_DISABLED
        if (!isLosslessSource) return DECISION_LOSSY
        if (equalizerEnabled) return DECISION_EQ
        if (crossfadeActive) return DECISION_CROSSFADE
        if (normalizeVolume) return DECISION_NORMALIZATION
        if (playbackSpeed != 1.0f) return DECISION_SPEED

        val device = activeDevice ?: return DECISION_NO_DEVICE
        val supported = when (device.type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC -> true
            else -> false
        }
        if (!supported) return DECISION_WIRELESS

        return Decision(
            eligible = true,
            reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                "usb_or_wired_direct"
            } else {
                "bypass_dsp_only"
            },
            bypassDsp = true,
            preferredOutputDeviceId = device.id,
        )
    }

    fun pickPreferredUsbDac(audioManager: AudioManager): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

    fun mediaAudioAttributes(): AudioAttributes = cachedMediaAudioAttributes
}
