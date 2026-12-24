package com.music.spotui.cache

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.concurrent.Executors

/**
 * Unified owner for the playback cache stack:
 * - Media3 [SimpleCache] under `no_backup/media`
 * - Intro cache folder under `cache/ext-intros`
 * - Signal-aware [SmartCacheEvictor] + lock-free [CacheMirror]
 * - [ListeningSignals] persisted to `no_backup/listening_signals.json`
 *
 * Downloaded offline tracks live outside this directory and are never evicted here.
 */
@OptIn(UnstableApi::class)
class PlaybackCache(context: Context) {
    private val appContext = context.applicationContext
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "revera-cache-io").apply { isDaemon = true }
    }

    val settings = CacheSettings(appContext)
    val mirror = CacheMirror()
    val signals = ListeningSignals(
        storeFile = File(appContext.noBackupFilesDir, "listening_signals.json")
    )
    val mediaDir = File(appContext.noBackupFilesDir, "media")
    val introDir = File(appContext.cacheDir, "ext-intros")

    val evictor = SmartCacheEvictor(
        maxBytes = settings.current.maxBytes,
        signals = signals,
        mirror = mirror,
    )

    private val databaseProvider = StandaloneDatabaseProvider(appContext)

    @Volatile
    private var cacheInstance: SimpleCache? = null

    fun cache(): SimpleCache {
        cacheInstance?.let { return it }
        synchronized(this) {
            cacheInstance?.let { return it }
            mediaDir.mkdirs()
            introDir.mkdirs()
            val created = SimpleCache(mediaDir, evictor, databaseProvider)
            cacheInstance = created
            return created
        }
    }

    fun dataSourceFactory(
        upstreamFactory: DataSource.Factory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true),
    ): CacheDataSource.Factory {
        val sinkFactory = CacheDataSink.Factory()
            .setCache(cache())
            .setFragmentSize(CacheDataSink.DEFAULT_FRAGMENT_SIZE)
        return CacheDataSource.Factory()
            .setCache(cache())
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(sinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun updateLimitMb(maxSizeMb: Long) {
        val snap = settings.update { it.copy(maxSizeMb = maxSizeMb) }
        evictor.maxBytes = snap.maxBytes
        ioExecutor.execute {
            runCatching { evictor.trimToLimit(cache()) }
            runCatching { trimIntroDirLocked() }
        }
    }

    /** Total bytes used across SimpleCache fragments and extension intro files. */
    fun totalUsedBytes(): Long = evictor.usedBytes() + dirSizeBytes(introDir)

    fun saveSignalsAsync() {
        ioExecutor.execute { runCatching { signals.save() } }
    }

    fun clearAll() {
        ioExecutor.execute {
            runCatching {
                val c = cache()
                for (key in mirror.snapshotKeys()) {
                    runCatching { c.removeResource(key) }
                }
            }
            runCatching {
                introDir.listFiles()?.forEach { it.deleteRecursively() }
            }
            mirror.clear()
            mirror.markReady()
        }
    }

    fun hold(owner: Any, key: String): Boolean = evictor.hold(owner, key)

    fun drop(owner: Any) = evictor.drop(owner)

    fun release() {
        signals.save()
        synchronized(this) {
            runCatching { cacheInstance?.release() }
            cacheInstance = null
        }
        ioExecutor.shutdown()
    }

    private fun trimIntroDirLocked() {
        val introCap = (settings.current.maxBytes / 4L).coerceAtLeast(32L * 1024L * 1024L)
        val rawFiles = introDir.listFiles() ?: return
        var total = 0L
        val entries = ArrayList<IntroEntry>(rawFiles.size)
        for (file in rawFiles) {
            if (!file.isFile) continue
            val len = file.length()
            total += len
            entries.add(IntroEntry(file, len, file.lastModified(), signals.score(file.nameWithoutExtension)))
        }
        if (total <= introCap) return

        // Drop lowest-affinity intros first, oldest modified time breaks ties.
        entries.sortWith(compareBy<IntroEntry>({ it.score }, { it.lastModified }))
        for (entry in entries) {
            if (total <= introCap) break
            if (entry.file.delete()) total -= entry.length
        }
    }

    private class IntroEntry(
        val file: File,
        val length: Long,
        val lastModified: Long,
        val score: Double,
    )

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
