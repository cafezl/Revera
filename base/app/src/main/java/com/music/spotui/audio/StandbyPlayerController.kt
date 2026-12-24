package com.music.spotui.audio

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import com.music.spotui.cache.SmartCacheEvictor
import java.util.concurrent.ConcurrentHashMap

/**
 * Clean-room standby player controller for zero-gap transitions and instant next-track starts.
 *
 * Inside [windowMs] of the current track's end, prepares the immediate next queue track
 * in a muted secondary [ExoPlayer] while holding its cache key via [SmartCacheEvictor.hold].
 * Enforces rate-limit spacing ([minIntervalMs] globally, [perTrackIntervalMs] per track)
 * so repeated UI ticks never hammer stream resolvers.
 */
@OptIn(UnstableApi::class)
class StandbyPlayerController(
    private val context: Context,
    private val evictor: SmartCacheEvictor? = null,
    private val playerFactory: (Context) -> ExoPlayer = { ctx ->
        ExoPlayer.Builder(ctx).build().apply {
            volume = 0f
            playWhenReady = false
        }
    },
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    val windowMs: Long = DEFAULT_WINDOW_MS,
    val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    val perTrackIntervalMs: Long = DEFAULT_TRACK_INTERVAL_MS,
) {
    data class PreparedStandby(
        val trackId: String,
        val cacheKey: String,
        val player: ExoPlayer,
        val preparedAtMs: Long,
    )

    @Volatile private var active: PreparedStandby? = null
    @Volatile private var lastOfferMs: Long = 0L
    private val lastTrackOfferMs = ConcurrentHashMap<String, Long>()

    fun shouldPrepareNow(remainingMs: Long, trackId: String): Boolean {
        if (trackId.isBlank() || remainingMs <= 0L || remainingMs > windowMs) return false
        if (active?.trackId == trackId) return false
        val now = clockMs()
        if (lastOfferMs != 0L && now - lastOfferMs < minIntervalMs) return false
        val lastForTrack = lastTrackOfferMs[trackId] ?: 0L
        if (lastForTrack != 0L && now - lastForTrack < perTrackIntervalMs) return false
        return true
    }

    /**
     * Prepares [mediaSource] for [trackId] in the muted standby player if allowed by the
     * boundary window and rate limits. Returns `true` when preparation started.
     */
    @Synchronized
    fun prepareNext(
        trackId: String,
        cacheKey: String,
        remainingMs: Long,
        mediaSource: MediaSource,
    ): Boolean {
        if (!shouldPrepareNow(remainingMs, trackId)) return false
        return prepareInternal(trackId, cacheKey) { player ->
            player.setMediaSource(mediaSource)
            player.prepare()
        }
    }

    @Synchronized
    fun prepareNext(
        trackId: String,
        cacheKey: String,
        remainingMs: Long,
        mediaItem: MediaItem,
    ): Boolean {
        if (!shouldPrepareNow(remainingMs, trackId)) return false
        return prepareInternal(trackId, cacheKey) { player ->
            player.setMediaItem(mediaItem)
            player.prepare()
        }
    }

    /**
     * Transfers ownership of the prepared standby player to the caller when transitioning.
     * Caller becomes responsible for calling `release()` on the returned [ExoPlayer]
     * and releasing its cache hold when playback ends.
     */
    @Synchronized
    fun promote(expectedTrackId: String): PreparedStandby? {
        val current = active ?: return null
        if (current.trackId != expectedTrackId) return null
        active = null
        return current
    }

    @Synchronized
    fun currentTrackId(): String? = active?.trackId

    @Synchronized
    fun release() {
        val current = active ?: return
        active = null
        evictor?.drop(current)
        runCatching { current.player.release() }
    }

    private fun prepareInternal(
        trackId: String,
        cacheKey: String,
        configure: (ExoPlayer) -> Unit,
    ): Boolean {
        val now = clockMs()
        release()

        val player = playerFactory(context)
        val standby = PreparedStandby(
            trackId = trackId,
            cacheKey = cacheKey,
            player = player,
            preparedAtMs = now,
        )

        if (evictor != null && !evictor.hold(standby, cacheKey)) {
            runCatching { player.release() }
            return false
        }

        return try {
            lastOfferMs = now
            if (lastTrackOfferMs.size >= MAX_TRACK_HISTORY) {
                val cutoff = now - perTrackIntervalMs
                val it = lastTrackOfferMs.entries.iterator()
                while (it.hasNext()) {
                    if (it.next().value <= cutoff) it.remove()
                }
            }
            lastTrackOfferMs[trackId] = now
            configure(player)
            active = standby
            true
        } catch (_: Throwable) {
            evictor?.drop(standby)
            runCatching { player.release() }
            false
        }
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 45_000L
        const val DEFAULT_MIN_INTERVAL_MS = 20_000L
        const val DEFAULT_TRACK_INTERVAL_MS = 25_000L
        private const val MAX_TRACK_HISTORY = 64
    }
}
