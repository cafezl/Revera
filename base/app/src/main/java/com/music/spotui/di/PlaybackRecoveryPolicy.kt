package com.music.spotui.di

import kotlin.math.min

/**
 * Classifies playback/stream errors into deterministic recovery actions
 * (re-resolve expired URL, backoff on 429, retry transient IO, or fail over to next provider).
 */
object PlaybackRecoveryPolicy {
    enum class Action {
        RETRY_SAME_URL,
        RE_RESOLVE_STREAM,
        BACKOFF_AND_RETRY,
        FALLBACK_NEXT_SOURCE,
        STOP_AND_REPORT,
    }

    data class Decision(
        val action: Action,
        val delayMs: Long = 0L,
    )

    fun decide(
        httpStatusCode: Int?,
        isNetworkError: Boolean,
        isDecoderError: Boolean,
        attempt: Int,
        maxAttempts: Int = 3,
    ): Decision {
        if (attempt >= maxAttempts) {
            return Decision(Action.FALLBACK_NEXT_SOURCE)
        }
        if (isDecoderError) {
            return Decision(Action.FALLBACK_NEXT_SOURCE)
        }
        return when (httpStatusCode) {
            // Signed stream URL expired or rejected - re-resolve immediately once.
            401, 403, 410 -> Decision(Action.RE_RESOLVE_STREAM, delayMs = 150L)
            // Rate-limited - exponential backoff.
            429 -> Decision(Action.BACKOFF_AND_RETRY, delayMs = backoffMs(attempt, baseMs = 2_000L, capMs = 30_000L))
            // Upstream server blip.
            in 500..599 -> Decision(Action.RETRY_SAME_URL, delayMs = backoffMs(attempt, baseMs = 600L, capMs = 8_000L))
            // Permanent client error - switch provider.
            400, 404, 451 -> Decision(Action.FALLBACK_NEXT_SOURCE)
            else -> if (isNetworkError) {
                Decision(Action.RETRY_SAME_URL, delayMs = backoffMs(attempt, baseMs = 500L, capMs = 6_000L))
            } else {
                Decision(Action.STOP_AND_REPORT)
            }
        }
    }

    private fun backoffMs(attempt: Int, baseMs: Long, capMs: Long): Long {
        val shift = attempt.coerceIn(0, 6)
        return min(capMs, baseMs shl shift)
    }
}
