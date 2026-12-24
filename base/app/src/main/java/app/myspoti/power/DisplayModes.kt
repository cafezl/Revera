package app.myspoti.power

/** A screen mode as Android lists it: an id, a resolution and a refresh rate. */
data class DisplayModeInfo(val id: Int, val width: Int, val height: Int, val hz: Float)

/**
 * Which screen mode the window asks for (`preferredDisplayModeId`). Only modes of the current
 * resolution are considered, so asking for a rate never changes the sharpness.
 */
object DisplayModes {
    /**
     * The id of the mode to ask for, or 0 for no preference. [capHz] above 0: the fastest mode that
     * is not above it (the saver, or the heat: 60). Else [highest]: the fastest mode (120 Hz where
     * the screen has it). Else the system decides.
     */
    fun pick(modes: List<DisplayModeInfo>, current: DisplayModeInfo, capHz: Float, highest: Boolean): Int {
        if (capHz <= 0f && !highest) return 0
        val limit = if (capHz > 0f) capHz + 0.5f else Float.POSITIVE_INFINITY
        var bestId = 0
        var bestHz = Float.NEGATIVE_INFINITY
        for (mode in modes) {
            if (mode.width == current.width && mode.height == current.height && mode.hz <= limit && mode.hz > bestHz) {
                bestHz = mode.hz
                bestId = mode.id
            }
        }
        return bestId
    }
}
