package app.myspoti.spotify.sync

import app.myspoti.api.sync.ListenSyncRules
import app.myspoti.api.sync.ListenSyncRules.Follow

/**
 * Backoff and storm guard for [SpotifyListenSync] when Spotify's Widevine licence server returns
 * errors (`4xx`/`5xx`) and the hidden WebView skips tracks or pauses itself.
 *
 * A single failure backs off retrying the affected track ([BACKOFF_MS] step 0) without blocking a
 * switch to a different track. Repeated failures within [STORM_WINDOW_MS] escalate backoff
 * exponentially and hold new mirror plays across track changes until the hold expires, preventing
 * Spotify request storms while leaving the local player untouched.
 */
internal class MirrorLicenceGuard(
    private val stormWindowMs: Long = STORM_WINDOW_MS,
    private val forgetMs: Long = FORGET_MS,
) {
    data class Backoff(val delayMs: Long, val storm: Boolean, val failures: Int)

    private var failures = 0
    private var lastFailureAt = Long.MIN_VALUE
    private var holdUntil = 0L
    private var stormActive = false
    private var lastPlaySentAt = Long.MIN_VALUE
    private var pausedUri: String? = null

    /** Notes that the mirror sent a play command to the page at [now]. */
    fun onPlaySent(now: Long) {
        lastPlaySentAt = now
        pausedUri = null
    }

    /**
     * Records a licence-induced page failure (skip, self-pause, or rejected play) at [now].
     * Returns the backoff delay before the next mirror attempt and whether a storm hold is active.
     */
    fun recordFailure(now: Long): Backoff {
        if (lastFailureAt == Long.MIN_VALUE || now - lastFailureAt > forgetMs) {
            failures = 0
            stormActive = false
        }
        val repeated = lastFailureAt != Long.MIN_VALUE && now - lastFailureAt <= stormWindowMs
        failures = if (failures == 0 || repeated || stormActive) failures + 1 else 1
        lastFailureAt = now
        stormActive = failures >= STORM_FAILURES
        val delayMs = BACKOFF_MS[(failures - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
        holdUntil = now + delayMs
        return Backoff(delayMs, stormActive, failures)
    }

    /** Remaining ms of a cross-track storm hold at [now], or 0 when no storm hold is active. */
    fun stormHoldRemainingMs(now: Long): Long =
        if (stormActive && now < holdUntil) holdUntil - now else 0L

    /** Remaining ms of any active licence backoff hold (single-track or storm) at [now], or 0. */
    fun holdRemainingMs(now: Long): Long =
        if (now < holdUntil) holdUntil - now else 0L

    /**
     * Whether a runaway page still playing [uri] while backed off should be sent a pause.
     * Returns true at most once per distinct [uri] so pause commands are not spammed.
     */
    fun shouldPauseRunaway(uri: String): Boolean {
        if (uri == pausedUri) return false
        pausedUri = uri
        return true
    }

    /**
     * Resets the backoff once the page has been playing cleanly for at least [stableMs] since the
     * last play attempt without a recent licence refusal.
     */
    fun onHealthyPlayback(now: Long, stableMs: Long) {
        if (failures == 0 && !stormActive) return
        if (lastPlaySentAt == Long.MIN_VALUE || now - lastPlaySentAt < stableMs) return
        reset()
    }

    fun reset() {
        failures = 0
        lastFailureAt = Long.MIN_VALUE
        holdUntil = 0L
        stormActive = false
        pausedUri = null
    }

    companion object {
        /** Exponential backoff steps after licence-induced failures: 15 s, 30 s, 60 s, 120 s. */
        val BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L)
        /** Failures this close together (or during an active storm) trigger cross-track backoff. */
        const val STORM_WINDOW_MS = 90_000L
        /** Number of failures to escalate from single-track backoff to a cross-track storm hold. */
        const val STORM_FAILURES = 2
        /** Quiet period without licence failures after which the backoff ladder resets. */
        const val FORGET_MS = 5 * 60_000L

        /**
         * Whether [follow] would mutate the local player (skip, pick, pause, resume, seek).
         * None of these may run after a recent Widevine licence failure on the hidden page.
         */
        fun affectsLocal(follow: Follow): Boolean = when (follow) {
            is Follow.Play, Follow.Next, Follow.Previous, Follow.Pause, Follow.Resume, is Follow.Seek -> true
            Follow.Nothing, Follow.Retry, Follow.Resend, Follow.Back, is Follow.Align -> false
        }

        /**
         * Whether [follow] indicates the hidden page failed to play or stay on the mirrored track
         * after a Widevine licence error and should trigger pause + backoff instead of retrying.
         */
        fun triggersBackoff(follow: Follow): Boolean = when (follow) {
            is Follow.Play, Follow.Next, Follow.Previous, Follow.Pause, Follow.Retry, Follow.Resend, Follow.Back -> true
            Follow.Nothing, Follow.Resume, is Follow.Seek, is Follow.Align -> false
        }

        /** Formats a concise log message describing the suppressed licence-induced page event. */
        fun describeFailure(follow: Follow, webUri: String, wantUri: String, backoff: Backoff): String {
            val what = when {
                ListenSyncRules.movesSong(follow) -> "went to $webUri"
                follow == Follow.Pause -> "paused on $webUri"
                else -> "did not play $wantUri"
            }
            return "the page $what after a licence failure: not followed, retrying in ${backoff.delayMs / 1000} s (failure #${backoff.failures})"
        }
    }
}
