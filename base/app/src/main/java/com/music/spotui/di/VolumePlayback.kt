package com.music.spotui.di

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Local media volume only. A route change or another playback command cancels auto-resume. */
object VolumePlayback {
    private val prefs get() = Graph.app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
    var pauseAtZero by mutableStateOf(prefs.getBoolean("volume_pause_zero", false))
        private set
    var resumeAboveZero by mutableStateOf(prefs.getBoolean("volume_resume_positive", false))
        private set
    private var pausedUri: String? = null
    private var previousVolume = -1

    fun cancelResume() { pausedUri = null }

    fun setPause(enabled: Boolean) {
        pauseAtZero = enabled
        prefs.edit().putBoolean("volume_pause_zero", enabled).apply()
        cancelResume()
    }

    fun setResume(enabled: Boolean) {
        resumeAboveZero = enabled
        prefs.edit().putBoolean("volume_resume_positive", enabled).apply()
        if (!enabled) cancelResume()
    }

    fun register(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        previousVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != "android.media.VOLUME_CHANGED_ACTION" ||
                    intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_MUSIC) return
                val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val previous = previousVolume
                previousVolume = volume
                if (SongPlayer.activeDevice.value != null) { cancelResume(); return }
                if (volume == 0 && previous > 0 && pauseAtZero && SongPlayer.isPlaying()) {
                    val uri = SongPlayer.nowPlaying.value.uri
                    SongPlayer.pause(by = "zero volume")
                    pausedUri = uri.takeIf { it.isNotEmpty() }
                } else if (volume > 0 && previous == 0) {
                    val uri = pausedUri
                    cancelResume()
                    if (resumeAboveZero && uri != null && uri == SongPlayer.nowPlaying.value.uri && !SongPlayer.isPlaying()) {
                        SongPlayer.play(by = "volume raised")
                    }
                }
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(context, receiver,
            IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { cancelResume() }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { cancelResume() }
        }, Handler(Looper.getMainLooper()))
    }
}
