package com.music.spotui.ui.immersive.shell

/**
 * Timestamped pill positions over a sliding window, kept in primitive arrays so tracking a
 * frame neither boxes nor allocates once the arrays have grown to the window's size.
 */
internal class PillSampleWindow(initialCapacity: Int = 48) {
    private var xs = DoubleArray(initialCapacity)
    private var ts = DoubleArray(initialCapacity)
    var size = 0
        private set

    fun x(i: Int): Double = xs[i]

    fun t(i: Int): Double = ts[i]

    fun clear() {
        size = 0
    }

    fun add(x: Double, t: Double) {
        if (size == xs.size) {
            val newCap = xs.size * 2
            xs = xs.copyOf(newCap)
            ts = ts.copyOf(newCap)
        }
        xs[size] = x
        ts[size] = t
        size++
    }

    /** Drops the oldest samples taken before [cutoff]. */
    fun dropBefore(cutoff: Double) {
        var drop = 0
        while (drop < size && ts[drop] < cutoff) drop++
        if (drop == 0) return
        val remaining = size - drop
        if (remaining > 0) {
            xs.copyInto(xs, 0, drop, size)
            ts.copyInto(ts, 0, drop, size)
        }
        size = remaining
    }
}
