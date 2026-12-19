package com.music.spotui.cache

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persisted settings for Smart Cache, unified size cap, and intro prefetch.
 */
class CacheSettings(context: Context) {
    data class Snapshot(
        val enabled: Boolean = true,
        val maxSizeMb: Long = DEFAULT_MAX_SIZE_MB,
        val prefetchOnWifi: Boolean = true,
        val prefetchOnMetered: Boolean = false,
        val introBytes: Long = PredictiveCache.DEFAULT_INTRO_BYTES,
    ) {
        val maxBytes: Long get() = maxSizeMb.coerceIn(MIN_MAX_SIZE_MB, HARD_MAX_SIZE_MB) * MB
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(read())
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    val current: Snapshot get() = _state.value

    fun update(transform: (Snapshot) -> Snapshot): Snapshot {
        val next = transform(_state.value).let {
            it.copy(maxSizeMb = it.maxSizeMb.coerceIn(MIN_MAX_SIZE_MB, HARD_MAX_SIZE_MB))
        }
        prefs.edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putLong(KEY_MAX_SIZE_MB, next.maxSizeMb)
            .putBoolean(KEY_PREFETCH_WIFI, next.prefetchOnWifi)
            .putBoolean(KEY_PREFETCH_METERED, next.prefetchOnMetered)
            .putLong(KEY_INTRO_BYTES, next.introBytes)
            .apply()
        _state.value = next
        return next
    }

    private fun read(): Snapshot = Snapshot(
        enabled = prefs.getBoolean(KEY_ENABLED, true),
        maxSizeMb = prefs.getLong(KEY_MAX_SIZE_MB, DEFAULT_MAX_SIZE_MB)
            .coerceIn(MIN_MAX_SIZE_MB, HARD_MAX_SIZE_MB),
        prefetchOnWifi = prefs.getBoolean(KEY_PREFETCH_WIFI, true),
        prefetchOnMetered = prefs.getBoolean(KEY_PREFETCH_METERED, false),
        introBytes = prefs.getLong(KEY_INTRO_BYTES, PredictiveCache.DEFAULT_INTRO_BYTES)
            .coerceAtLeast(64L * 1024L),
    )

    companion object {
        private const val PREFS_NAME = "revera_smart_cache"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MAX_SIZE_MB = "max_size_mb"
        private const val KEY_PREFETCH_WIFI = "prefetch_wifi"
        private const val KEY_PREFETCH_METERED = "prefetch_metered"
        private const val KEY_INTRO_BYTES = "intro_bytes"
        private const val MB = 1024L * 1024L
        const val MIN_MAX_SIZE_MB = 128L
        const val DEFAULT_MAX_SIZE_MB = 1024L
        const val HARD_MAX_SIZE_MB = 8192L
    }
}
