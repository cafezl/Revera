package com.music.spotui.cache

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Clean-room track affinity scorer for Smart Cache eviction and prefetch ranking.
 * Scores combine completed plays, partial plays, skip penalties, and exponential time decay.
 */
class ListeningSignals(
    private val storeFile: File? = null,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val halfLifeDays: Double = 14.0,
    private val maxEntries: Int = 4096,
) {
    @Serializable
    data class Record(
        val trackId: String,
        val plays: Int = 0,
        val completions: Int = 0,
        val skips: Int = 0,
        val lastPlayedMs: Long = 0L,
        val pinned: Boolean = false,
        val lastContextKey: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val records = ConcurrentHashMap<String, Record>()
    private val dirty = AtomicBoolean(false)

    init {
        load()
    }

    fun recordPlay(trackId: String, contextKey: String? = null) {
        if (trackId.isBlank()) return
        val now = clockMs()
        records.compute(trackId) { _, prev ->
            (prev ?: Record(trackId)).copy(
                plays = (prev?.plays ?: 0) + 1,
                lastPlayedMs = now,
                lastContextKey = contextKey ?: prev?.lastContextKey,
            )
        }
        dirty.set(true)
        trimIfNeeded()
    }

    fun recordCompletion(trackId: String) {
        if (trackId.isBlank()) return
        val now = clockMs()
        records.compute(trackId) { _, prev ->
            (prev ?: Record(trackId)).copy(
                completions = (prev?.completions ?: 0) + 1,
                lastPlayedMs = now,
            )
        }
        dirty.set(true)
    }

    fun recordSkip(trackId: String) {
        if (trackId.isBlank()) return
        val now = clockMs()
        records.compute(trackId) { _, prev ->
            (prev ?: Record(trackId)).copy(
                skips = (prev?.skips ?: 0) + 1,
                lastPlayedMs = now,
            )
        }
        dirty.set(true)
    }

    fun setPinned(trackId: String, pinned: Boolean) {
        if (trackId.isBlank()) return
        records.compute(trackId) { _, prev ->
            (prev ?: Record(trackId)).copy(pinned = pinned)
        }
        dirty.set(true)
    }

    /**
     * Higher score = keep in cache longer / higher prefetch priority.
     * Pinned tracks always return [Double.POSITIVE_INFINITY].
     */
    fun score(trackId: String): Double {
        val rec = records[trackId] ?: return 0.0
        return scoreRecord(rec, clockMs())
    }

    private fun scoreRecord(rec: Record, nowMs: Long): Double {
        if (rec.pinned) return Double.POSITIVE_INFINITY

        val base = rec.plays * 1.0 + rec.completions * 1.5 - rec.skips * 0.75
        val clamped = max(0.05, base)
        val ageDays = max(0.0, (nowMs - rec.lastPlayedMs) / MS_PER_DAY)
        val decay = exp(-LN_2 * ageDays / halfLifeDays)
        return clamped * decay
    }

    fun snapshot(): List<Record> = records.values.toList()

    fun get(trackId: String): Record? = records[trackId]

    fun clear() {
        records.clear()
        dirty.set(false)
        storeFile?.delete()
    }

    fun save() {
        val file = storeFile ?: return
        if (!dirty.getAndSet(false) && file.isFile) return
        val payload = json.encodeToString(records.values.toList())
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(payload)
        if (!tmp.renameTo(file)) {
            file.writeText(payload)
            tmp.delete()
        }
    }

    private fun load() {
        val file = storeFile ?: return
        if (!file.isFile) return
        runCatching {
            val items = json.decodeFromString<List<Record>>(file.readText())
            for (item in items) {
                if (item.trackId.isNotBlank()) records[item.trackId] = item
            }
        }.onFailure {
            // Corrupted state should never crash playback startup.
            records.clear()
        }
    }

    private fun trimIfNeeded() {
        if (records.size <= maxEntries) return
        val dropCount = records.size - maxEntries
        val now = clockMs()
        records.values
            .filterNot { it.pinned }
            .map { it.trackId to scoreRecord(it, now) }
            .sortedBy { it.second }
            .take(dropCount)
            .forEach { (id, _) -> records.remove(id) }
    }

    private companion object {
        const val MS_PER_DAY = 86_400_000.0
        val LN_2 = ln(2.0)
    }
}
