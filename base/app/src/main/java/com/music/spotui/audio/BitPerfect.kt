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

    fun evaluate(
        userEnabled: Boolean,
        activeDevice: AudioDeviceInfo?,
        equalizerEnabled: Boolean,
        crossfadeActive: Boolean,
        playbackSpeed: Float,
        normalizeVolume: Boolean,
        isLosslessSource: Boolean,
    ): Decision {
        if (!userEnabled) return Decision(false, "disabled", bypassDsp = false)
        if (!isLosslessSource) return Decision(false, "lossy_source", bypassDsp = false)
        if (equalizerEnabled) return Decision(false, "eq_active", bypassDsp = false)
        if (crossfadeActive) return Decision(false, "crossfade_active", bypassDsp = false)
        if (normalizeVolume) return Decision(false, "normalization_active", bypassDsp = false)
        if (playbackSpeed != 1.0f) return Decision(false, "speed_modified", bypassDsp = false)

        val device = activeDevice ?: return Decision(false, "no_device", bypassDsp = false)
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
        if (!supported) return Decision(false, "wireless_or_speaker", bypassDsp = false)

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

    fun mediaAudioAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
}
