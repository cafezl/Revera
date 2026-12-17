package com.music.spotui.data.preferences

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.myspoti.extensions.SafeNet
import app.myspoti.extensions.SafeNet.LocalAccessMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Device-wide network permission; extensions cannot change it through their settings API. */
object ExtensionNetworkPref {
    private const val KEY = "extension_local_access"
    private val current = MutableStateFlow(LocalAccessMode.BLOCK)
    val mode = current.asStateFlow()
    private var initialized = false
    @Volatile private var lastAllowed = false

    fun init(context: Context) {
        if (initialized) return
        val cm = context.getSystemService(ConnectivityManager::class.java)
        current.value = runCatching {
            LocalAccessMode.valueOf(context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
                .getString(KEY, null).orEmpty())
        }.getOrDefault(LocalAccessMode.BLOCK)
        SafeNet.localAccessAllowed = {
            val mode = current.value
            mode.allows(mode == LocalAccessMode.VPN_ONLY && runCatching {
                cm?.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }.getOrDefault(false))
        }
        lastAllowed = SafeNet.localAccessAllowed()
        cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) = invalidateConnections()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = invalidateConnections()
        })
        initialized = true
    }

    fun set(context: Context, mode: LocalAccessMode) {
        context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
        current.value = mode
        invalidateConnections()
        com.music.spotui.extensions.Extensions.streamingPolicyChanged()
        com.music.spotui.extensions.ExtensionAudio.forgetAll()
    }

    @Synchronized private fun invalidateConnections() {
        val allowed = SafeNet.localAccessAllowed()
        if (allowed == lastAllowed) return
        lastAllowed = allowed
        // Do not keep calls or pooled local connections when the permission is withdrawn.
        SafeNet.client.dispatcher.cancelAll()
        SafeNet.client.connectionPool.evictAll()
    }
}
