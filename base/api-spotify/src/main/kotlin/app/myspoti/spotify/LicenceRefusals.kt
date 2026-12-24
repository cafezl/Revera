package app.myspoti.spotify

/**
 * Tracks repeated audio licence failures from Spotify's Widevine server (`403` refusals and `5xx`
 * server errors) within a sliding window, and classifies Widevine HTTP status codes for both the
 * WebView host and the player. Only observed: requests and answers remain Spotify's.
 */
class LicenceRefusals(private val limit: Int = 3, private val windowMs: Long = 10_000) {
    private val times = ArrayDeque<Long>()

    /** A failure at [now]; true when it reaches [limit] within [windowMs] (counted again from zero then). */
    fun record(now: Long): Boolean {
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > windowMs) times.removeFirst()
        if (times.size < limit) return false
        times.clear()
        return true
    }

    /** Clears recorded failures (for example after a successful audio licence or a fresh play). */
    fun reset() = times.clear()

    /** How Spotify's Widevine licence HTTP status should be classified by the host. */
    enum class HttpOutcome {
        NONE,
        RATE_LIMITED,
        CLIENT_REFUSED,
        SERVER_ERROR,
    }

    companion object {
        /** A song's licence, not the Widevine certificate (both are under `widevine-license`). */
        fun isAudio(url: String): Boolean = "widevine-license" in url && "/audio/license" in url

        /** Classifies an HTTP status code from Spotify's Widevine licence endpoint. */
        fun classifyHttpStatus(statusCode: Int): HttpOutcome = when {
            statusCode == 429 -> HttpOutcome.RATE_LIMITED
            statusCode in 400..499 -> HttpOutcome.CLIENT_REFUSED
            statusCode in 500..599 -> HttpOutcome.SERVER_ERROR
            else -> HttpOutcome.NONE
        }

        /**
         * Whether [statusCode] is a Widevine licence failure (`4xx` or `5xx`, excluding `429` which
         * triggers its own rate-limit hold) after which the Web Player skips songs or pauses itself.
         */
        fun isLicenceFailureStatus(statusCode: Int): Boolean =
            classifyHttpStatus(statusCode).let { it == HttpOutcome.CLIENT_REFUSED || it == HttpOutcome.SERVER_ERROR }

        /** Whether [statusCode] is a server error (`5xx`) from Spotify's Widevine licence server. */
        fun isServerErrorStatus(statusCode: Int): Boolean =
            classifyHttpStatus(statusCode) == HttpOutcome.SERVER_ERROR
    }
}
