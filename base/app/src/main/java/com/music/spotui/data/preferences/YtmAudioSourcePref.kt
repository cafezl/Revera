package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Independent of the library/listen-sync account. Enabling this never changes that account. */
object YtmAudioSourcePref {
    private const val KEY = "ytm_audio_source"
    var on by mutableStateOf(com.music.spotui.di.Graph.app
        .getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).let {
            if (!it.getBoolean("builtin_audio_roles_migrated", false)) {
                // Previously the main YTM account could play even with this source switch off.
                val enabled = it.getBoolean(KEY, false) ||
                    AccountProviderPref.id == app.myspoti.api.account.AccountProviders.YTMUSIC
                it.edit().putBoolean(KEY, enabled).putBoolean("builtin_audio_roles_migrated", true).apply()
            }
            it.getBoolean(KEY, false)
        })
        private set

    fun set(context: Context, enabled: Boolean) {
        if (on == enabled) return
        on = enabled
        context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
        com.music.spotui.di.YtmRuntime.startIfChosen()
        com.music.spotui.extensions.Extensions.setSessionSource(null)
        com.music.spotui.extensions.Extensions.streamingPolicyChanged()
        com.music.spotui.extensions.ExtensionAudio.forgetAllBut(
            com.music.spotui.di.LocalPlayer.current()?.uri?.takeIf { it.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME }?.lastPathSegment)
    }
}
