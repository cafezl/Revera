package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.api.account.AccountProviders

/** Playback permission is independent of the account used for the library and listen sync. */
object SpotifyAudioSourcePref {
    private const val KEY = "spotify_audio_source"
    private val prefs get() = com.music.spotui.di.Graph.app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(prefs.let {
        // Persist the legacy role once, so changing the music account cannot change this switch.
        if (!it.contains(KEY)) it.edit().putBoolean(KEY, AccountProviderPref.id == AccountProviders.SPOTIFY).apply()
        it.getBoolean(KEY, false)
    })
        private set

    fun set(context: Context, enabled: Boolean) {
        if (on == enabled) return
        on = enabled
        context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
        if (enabled && app.myspoti.host.android.MyspotiRuntime.isStarted)
            app.myspoti.host.android.MyspotiRuntime.loadOnDemand()
        com.music.spotui.extensions.Extensions.setSessionSource(null)
        com.music.spotui.extensions.Extensions.streamingPolicyChanged()
        com.music.spotui.extensions.ExtensionAudio.forgetAllBut(
            com.music.spotui.di.LocalPlayer.current()?.uri?.takeIf { it.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME }?.lastPathSegment)
    }
}
