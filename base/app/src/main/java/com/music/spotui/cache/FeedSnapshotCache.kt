package com.music.spotui.cache

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.LinkedHashMap

/**
 * Disk-backed JSON snapshot cache for instant Home / Library / Search cold starts.
 *
 * Lets the UI render immediately from the last known snapshot while fresh data loads
 * in the background, and keeps the app usable offline.
 */
class FeedSnapshotCache(
    private val rootDir: File,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val defaultTtlMs: Long = DEFAULT_TTL_MS,
) {
    @Serializable
    data class Entry(
        val key: String,
        val savedAtMs: Long,
        val payloadJson: String,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val memoryLock = Any()
    private val memory = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_MEMORY_ENTRIES
    }

    init {
        rootDir.mkdirs()
    }

    fun get(key: String, maxAgeMs: Long = Long.MAX_VALUE): Entry? {
        val cached = synchronized(memoryLock) { memory[key] }
        val entry = cached ?: readFromDisk(key)?.also { loaded ->
            synchronized(memoryLock) { memory[key] = loaded }
        } ?: return null
        if (maxAgeMs != Long.MAX_VALUE && clockMs() - entry.savedAtMs > maxAgeMs) return null
        return entry
    }

    fun isStale(key: String, ttlMs: Long = defaultTtlMs): Boolean {
        val entry = get(key) ?: return true
        return clockMs() - entry.savedAtMs > ttlMs
    }

    fun put(key: String, payloadJson: String) {
        val entry = Entry(key = key, savedAtMs = clockMs(), payloadJson = payloadJson)
        synchronized(memoryLock) { memory[key] = entry }
        val encoded = json.encodeToString(entry)
        val target = fileFor(key)
        val tmp = File(rootDir, "${target.name}.tmp")
        rootDir.mkdirs()
        tmp.writeText(encoded)
        if (!tmp.renameTo(target)) {
            target.writeText(encoded)
            tmp.delete()
        }
    }

    fun remove(key: String) {
        synchronized(memoryLock) { memory.remove(key) }
        fileFor(key).delete()
    }

    fun clear() {
        synchronized(memoryLock) { memory.clear() }
        rootDir.listFiles()?.forEach { it.delete() }
    }

    private fun readFromDisk(key: String): Entry? {
        val file = fileFor(key)
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString<Entry>(file.readText())
        }.getOrNull()
    }

    private fun fileFor(key: String): File {
        val safe = key.replace(SAFE_KEY_REGEX, "_").take(80)
        val hash = key.hashCode().toUInt().toString(16)
        return File(rootDir, "${safe}_$hash.json")
    }

    companion object {
        const val DEFAULT_TTL_MS = 30L * 60L * 1000L
        private const val MAX_MEMORY_ENTRIES = 32
        private val SAFE_KEY_REGEX = Regex("[^a-zA-Z0-9._-]")

        fun fromContext(context: Context): FeedSnapshotCache =
            FeedSnapshotCache(File(context.noBackupFilesDir, "feed_snapshots"))
    }
}
