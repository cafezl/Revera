package com.music.spotui.cache

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Signal-aware Media3 [CacheEvictor] with lock-free [CacheMirror] updates
 * and owner-scoped key holds (for active playback / standby players).
 */
@OptIn(UnstableApi::class)
class SmartCacheEvictor(
    @Volatile var maxBytes: Long,
    private val signals: ListeningSignals,
    val mirror: CacheMirror = CacheMirror(),
    private val protectedKeysProvider: () -> Set<String> = { emptySet() },
    private val keyToTrackId: (String) -> String = { key -> key.substringBefore('#') },
) : CacheEvictor {

    private data class SpanEntry(
        val span: CacheSpan,
        val lastTouchMs: Long,
    )

    private val spansByKey = ConcurrentHashMap<String, MutableSet<SpanEntry>>()
    private val holdsByKey = ConcurrentHashMap<String, MutableSet<Any>>()
    private val keysByOwner = ConcurrentHashMap<Any, String>()
    private val evictingKeys = ConcurrentHashMap.newKeySet<String>()
    private val currentBytes = AtomicLong(0L)

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() {
        mirror.markReady()
    }

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length <= 0L) return
        evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        val set = spansByKey.computeIfAbsent(span.key) { mutableSetOf() }
        synchronized(set) {
            if (set.add(SpanEntry(span, span.lastTouchTimestamp))) {
                currentBytes.addAndGet(span.length)
            }
        }
        mirror.onSpanAdded(span)
        evict(cache, 0L)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        val set = spansByKey[span.key] ?: run {
            mirror.onSpanRemoved(span)
            return
        }
        synchronized(set) {
            val it = set.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (entry.span.position == span.position && entry.span.length == span.length) {
                    it.remove()
                    currentBytes.addAndGet(-entry.span.length)
                    break
                }
            }
            if (set.isEmpty()) spansByKey.remove(span.key)
        }
        mirror.onSpanRemoved(span)
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        if (oldSpan.key == newSpan.key &&
            oldSpan.position == newSpan.position &&
            oldSpan.length == newSpan.length
        ) {
            val set = spansByKey[newSpan.key]
            if (set != null) {
                synchronized(set) {
                    val it = set.iterator()
                    while (it.hasNext()) {
                        val entry = it.next()
                        if (entry.span.position == oldSpan.position && entry.span.length == oldSpan.length) {
                            it.remove()
                            set.add(SpanEntry(newSpan, newSpan.lastTouchTimestamp))
                            return
                        }
                    }
                }
            }
        }
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    /**
     * Prevents [key] from being evicted while [owner] (e.g. a standby player) holds it.
     * Returns `false` if [key] is currently being evicted.
     */
    @Synchronized
    fun hold(owner: Any, key: String): Boolean {
        if (key in evictingKeys) return false
        drop(owner)
        holdsByKey.computeIfAbsent(key) { mutableSetOf() }.add(owner)
        keysByOwner[owner] = key
        return true
    }

    @Synchronized
    fun drop(owner: Any) {
        val key = keysByOwner.remove(owner) ?: return
        val owners = holdsByKey[key] ?: return
        owners.remove(owner)
        if (owners.isEmpty()) holdsByKey.remove(key)
    }

    fun isHeld(key: String): Boolean = holdsByKey.containsKey(key)

    fun usedBytes(): Long = currentBytes.get()

    fun trimToLimit(cache: Cache) {
        evict(cache, 0L)
    }

    private fun evict(cache: Cache, requiredSpace: Long) {
        val target = maxBytes
        if (target <= 0L) return
        if (currentBytes.get() + requiredSpace <= target) return

        val protectedKeys = protectedKeysProvider()
        val candidates = ArrayList<SpanEntry>()
        val scoreByKey = HashMap<String, Double>()

        for ((key, set) in spansByKey) {
            if (key in protectedKeys || holdsByKey.containsKey(key)) continue
            synchronized(set) {
                if (set.isNotEmpty()) {
                    candidates.addAll(set)
                    scoreByKey[key] = signals.score(keyToTrackId(key))
                }
            }
        }

        candidates.sortWith(
            compareBy<SpanEntry>(
                { scoreByKey[it.span.key] ?: 0.0 },
                { it.lastTouchMs },
            )
        )

        for (entry in candidates) {
            if (currentBytes.get() + requiredSpace <= target) break
            val key = entry.span.key
            if (holdsByKey.containsKey(key)) continue
            evictingKeys.add(key)
            try {
                runCatching { cache.removeSpan(entry.span) }
            } finally {
                evictingKeys.remove(key)
            }
        }
    }
}
