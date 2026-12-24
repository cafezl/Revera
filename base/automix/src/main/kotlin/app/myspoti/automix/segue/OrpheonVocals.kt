/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix.segue

/** The strongest of these vocals matching [pred], 0.0 when none does. */
internal inline fun List<SongVocal>.maxStrength(pred: (SongVocal) -> Boolean): Double {
    var strongest = 0.0
    for (v in this) if (v.strength > strongest && pred(v)) strongest = v.strength
    return strongest
}
