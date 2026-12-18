package app.myspoti.engine

/** Reject an invalid load offset, rather than clamping it to the end of the song. */
internal fun safeLoadPosition(requested: Long, duration: Long, previous: Long?): Long {
    fun valid(value: Long) = value >= 0L && (duration <= 0L || value < duration)
    return when {
        valid(requested) -> requested
        previous != null && valid(previous) -> previous
        else -> 0L
    }
}
