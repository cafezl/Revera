/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

/** The bar holding [t], walking forward from bar [i]: a scan along a blend never searches from the start again. */
internal fun TrackAnalysis.barFrom(i: Int, t: Double): Int {
    var j = i
    while (j + 1 < bars && barStarts[j + 1] <= t) j++
    return j
}

/** Vocal risk of bar [i], 0 past the analysed bars. */
internal fun TrackAnalysis.riskAt(i: Int): Float = if (i < barVocalRisk.size) barVocalRisk[i] else 0f
