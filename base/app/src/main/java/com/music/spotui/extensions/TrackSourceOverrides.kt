package com.music.spotui.extensions

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.Graph
import org.json.JSONObject

data class TrackSourceOverride(
    val audioSourceId: String? = null,
    val downloadSourceId: String? = null,
    val title: String = "",
    val artist: String = "",
) {
    val isEmpty: Boolean get() = audioSourceId.isNullOrBlank() && downloadSourceId.isNullOrBlank()
}

/**
 * Pure resolution helpers for per-track audio and download source overrides (unit-tested).
 */
object TrackSourceOrder {
    fun normalizeKey(trackKey: String): String = trackKey.trim()

    /**
     * Effective audio source order for a track:
     * 1. Valid per-track override is strictly isolated (never falls back to another extension
     *    that might serve the wrong recording; falls back only to [ACCOUNT_SOURCE] if enabled).
     * 2. Otherwise the session lead ([SessionSource.effective]) over the user's [saved] order.
     */
    fun effectiveAudioOrder(
        saved: List<String>,
        sessionLead: String?,
        trackOverride: String?,
        enabled: (String) -> Boolean,
    ): List<String> {
        val base = SessionSource.effective(saved, SessionSource.valid(sessionLead, saved, enabled))
        val pin = trackOverride?.trim()?.takeIf { it.isNotEmpty() && it in saved && (it == ACCOUNT_SOURCE || enabled(it)) }
            ?: return base
        return if (pin == ACCOUNT_SOURCE) {
            listOf(ACCOUNT_SOURCE) + base.filter { it != ACCOUNT_SOURCE }
        } else if (ACCOUNT_SOURCE in saved) {
            listOf(pin, ACCOUNT_SOURCE)
        } else {
            listOf(pin)
        }
    }

    /**
     * Effective download source order for a track: valid per-track override is strictly isolated
     * to that single source so a wrong-recording source is never used as a silent fallback.
     */
    fun effectiveDownloadOrder(
        saved: List<String>,
        trackOverride: String?,
        enabled: (String) -> Boolean,
    ): List<String> {
        val pin = trackOverride?.trim()?.takeIf { it.isNotEmpty() && it in saved && enabled(it) }
            ?: return saved
        return listOf(pin)
    }
}

/**
 * Persistent per-track streaming and download source overrides stored in SharedPreferences.
 * Observable from Compose via [entries].
 */
object TrackSourceOverrides {
    private const val PREF = "TrackSourceOverrides"
    private const val KEY = "overrides"

    var entries by mutableStateOf(load(Graph.app))
        private set

    fun of(trackKey: String?): TrackSourceOverride? {
        val key = trackKey?.let(TrackSourceOrder::normalizeKey)?.takeIf { it.isNotEmpty() } ?: return null
        return entries[key]
    }

    fun audioSourceOf(trackKey: String?): String? = of(trackKey)?.audioSourceId?.takeIf { it.isNotBlank() }

    fun downloadSourceOf(trackKey: String?): String? = of(trackKey)?.downloadSourceId?.takeIf { it.isNotBlank() }

    fun hasAnyAudioOverride(): Boolean = entries.values.any { !it.audioSourceId.isNullOrBlank() }

    fun hasOverride(trackKey: String?): Boolean = of(trackKey)?.isEmpty == false

    fun setAudioSource(context: Context, trackKey: String, sourceId: String?, title: String = "", artist: String = "") {
        val key = TrackSourceOrder.normalizeKey(trackKey)
        if (key.isEmpty()) return
        val normalized = sourceId?.trim()?.takeIf { it.isNotEmpty() }
        val prev = entries[key]
        val next = TrackSourceOverride(
            audioSourceId = normalized,
            downloadSourceId = prev?.downloadSourceId,
            title = title.ifBlank { prev?.title.orEmpty() },
            artist = artist.ifBlank { prev?.artist.orEmpty() },
        )
        save(context, if (next.isEmpty) entries - key else entries + (key to next))
        ExtensionAudio.forgetTrack(key)
        Extensions.forgetAudioMiss(key)
    }

    fun setDownloadSource(context: Context, trackKey: String, sourceId: String?, title: String = "", artist: String = "") {
        val key = TrackSourceOrder.normalizeKey(trackKey)
        if (key.isEmpty()) return
        val normalized = sourceId?.trim()?.takeIf { it.isNotEmpty() }
        val prev = entries[key]
        val next = TrackSourceOverride(
            audioSourceId = prev?.audioSourceId,
            downloadSourceId = normalized,
            title = title.ifBlank { prev?.title.orEmpty() },
            artist = artist.ifBlank { prev?.artist.orEmpty() },
        )
        save(context, if (next.isEmpty) entries - key else entries + (key to next))
    }

    fun clearTrack(context: Context, trackKey: String) {
        val key = TrackSourceOrder.normalizeKey(trackKey)
        if (key.isEmpty() || key !in entries) return
        save(context, entries - key)
        ExtensionAudio.forgetTrack(key)
        Extensions.forgetAudioMiss(key)
    }

    fun clearAll(context: Context) {
        if (entries.isEmpty()) return
        val oldKeys = entries.keys.toList()
        save(context, emptyMap())
        oldKeys.forEach { key ->
            ExtensionAudio.forgetTrack(key)
            Extensions.forgetAudioMiss(key)
        }
    }

    private fun save(context: Context, map: Map<String, TrackSourceOverride>) {
        entries = map
        val obj = JSONObject()
        map.forEach { (key, value) ->
            val o = JSONObject()
            value.audioSourceId?.takeIf { it.isNotBlank() }?.let { o.put("audio", it) }
            value.downloadSourceId?.takeIf { it.isNotBlank() }?.let { o.put("download", it) }
            if (value.title.isNotBlank()) o.put("title", value.title)
            if (value.artist.isNotBlank()) o.put("artist", value.artist)
            if (o.has("audio") || o.has("download")) obj.put(key, o)
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, obj.toString()).apply()
    }

    private fun load(context: Context): Map<String, TrackSourceOverride> {
        val raw = runCatching {
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, TrackSourceOverride>()
            val iter = obj.keys()
            while (iter.hasNext()) {
                val key = iter.next()
                val o = obj.optJSONObject(key) ?: continue
                val entry = TrackSourceOverride(
                    audioSourceId = o.optString("audio").takeIf { it.isNotBlank() },
                    downloadSourceId = o.optString("download").takeIf { it.isNotBlank() },
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                )
                if (!entry.isEmpty) result[key] = entry
            }
            result
        }.getOrDefault(emptyMap())
    }
}
