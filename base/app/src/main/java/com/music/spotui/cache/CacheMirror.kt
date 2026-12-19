package com.music.spotui.cache

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import java.util.concurrent.ConcurrentHashMap

/**
 * Clean-room lock-free read mirror of Media3's SimpleCache state.
 *
 * Media3's SimpleCache synchronizes all reads and writes on a single monitor lock.
 * During cold-start folder indexing or concurrent writes/evictions, calling SimpleCache
 * from the main thread can stall UI rendering or trigger ANRs.
 *
 * Update this mirror exclusively from [SmartCacheEvictor] callbacks (which already run
 * serialized under SimpleCache's monitor). Readers on any thread inspect immutable
 * [LongArray] snapshots with zero locking.
 */
@OptIn(UnstableApi::class)
class CacheMirror {
    /** Sorted, merged byte ranges per key as `[start0, len0, start1, len1, ...]`. */
    private val ranges = ConcurrentHashMap<String, LongArray>()
    private val metadata = ConcurrentHashMap<String, ContentMetadata>()

    @Volatile
    var ready: Boolean = false
        internal set

    fun markReady() {
        ready = true
    }

    /** Returns total contiguous cached bytes starting from byte 0. */
    fun cachedPrefixBytes(key: String): Long {
        val arr = ranges[key] ?: return 0L
        var pos = 0L
        var i = 0
        while (i + 1 < arr.size) {
            val start = arr[i]
            val len = arr[i + 1]
            if (start > pos) break
            val end = start + len
            if (end > pos) pos = end
            i += 2
        }
        return pos
    }

    fun hasIntro(key: String, minBytes: Long): Boolean = cachedPrefixBytes(key) >= minBytes

    fun totalCachedBytes(key: String): Long {
        val arr = ranges[key] ?: return 0L
        var sum = 0L
        var i = 0
        while (i + 1 < arr.size) {
            sum += arr[i + 1]
            i += 2
        }
        return sum
    }

    fun isFullyCached(key: String): Boolean {
        val expectedLen = metadata[key]?.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L) ?: -1L
        return expectedLen > 0L && cachedPrefixBytes(key) >= expectedLen
    }

    fun isCached(key: String, position: Long, length: Long): Boolean {
        if (length <= 0L) return false
        val arr = ranges[key] ?: return false
        val targetEnd = position + length
        var covered = position
        var i = 0
        while (i + 1 < arr.size) {
            val start = arr[i]
            val end = start + arr[i + 1]
            if (end <= covered) {
                i += 2
                continue
            }
            if (start > covered) return false
            covered = end
            if (covered >= targetEnd) return true
            i += 2
        }
        return false
    }

    fun contentMetadata(key: String): ContentMetadata? = metadata[key]

    fun snapshotKeys(): Set<String> = ranges.keys.toSet()

    internal fun onSpanAdded(span: CacheSpan) {
        if (span.length <= 0L) return
        val prev = ranges[span.key]
        ranges[span.key] = mergeSpan(prev, span.position, span.length)
    }

    internal fun onSpanRemoved(span: CacheSpan) {
        val prev = ranges[span.key] ?: return
        val next = subtractSpan(prev, span.position, span.length)
        if (next.isEmpty()) {
            ranges.remove(span.key)
            metadata.remove(span.key)
        } else {
            ranges[span.key] = next
        }
    }

    internal fun onMetadataUpdated(key: String, contentMetadata: ContentMetadata) {
        metadata[key] = contentMetadata
    }

    internal fun clear() {
        ranges.clear()
        metadata.clear()
        ready = false
    }

    private fun mergeSpan(prev: LongArray?, start: Long, len: Long): LongArray {
        val end = start + len
        if (prev == null || prev.isEmpty()) return longArrayOf(start, len)

        val pairs = ArrayList<LongArray>(prev.size / 2 + 1)
        var i = 0
        while (i + 1 < prev.size) {
            pairs.add(longArrayOf(prev[i], prev[i] + prev[i + 1]))
            i += 2
        }
        pairs.add(longArrayOf(start, end))
        pairs.sortBy { it[0] }

        val merged = ArrayList<Long>(pairs.size * 2)
        var curStart = pairs[0][0]
        var curEnd = pairs[0][1]
        for (idx in 1 until pairs.size) {
            val s = pairs[idx][0]
            val e = pairs[idx][1]
            if (s <= curEnd) {
                if (e > curEnd) curEnd = e
            } else {
                merged.add(curStart)
                merged.add(curEnd - curStart)
                curStart = s
                curEnd = e
            }
        }
        merged.add(curStart)
        merged.add(curEnd - curStart)
        return merged.toLongArray()
    }

    private fun subtractSpan(prev: LongArray, remStart: Long, remLen: Long): LongArray {
        val remEnd = remStart + remLen
        val out = ArrayList<Long>(prev.size + 2)
        var i = 0
        while (i + 1 < prev.size) {
            val s = prev[i]
            val e = s + prev[i + 1]
            if (e <= remStart || s >= remEnd) {
                out.add(s)
                out.add(e - s)
            } else {
                if (s < remStart) {
                    out.add(s)
                    out.add(remStart - s)
                }
                if (e > remEnd) {
                    out.add(remEnd)
                    out.add(e - remEnd)
                }
            }
            i += 2
        }
        return out.toLongArray()
    }
}
