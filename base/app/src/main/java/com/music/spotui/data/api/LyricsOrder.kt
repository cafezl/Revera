package com.music.spotui.data.api

/**
 * Pure lyrics provider ordering helpers backed by the user's Settings order (`LyricsApi.Source` ids).
 * Kept separate from [LyricsApi] so every ordering decision across `sources()`, `wordFirst()`,
 * and `lineFallbacks()` shares one implementation and can be verified directly in unit tests.
 */
internal object LyricsOrder {
    val WORD_TIER2_IDS: List<String> = listOf("betterlyrics", "lyricsplus", "lrcred", "kugou", "netease")

    fun current(): List<String> =
        runCatching { com.music.spotui.extensions.Extensions.lyricsOrder() }.getOrDefault(emptyList())

    /** Where [sourceId] sits in [order]; a source the user never placed comes after all placed ones. */
    fun rank(sourceId: String, order: List<String>): Int =
        order.indexOf(sourceId).let { if (it >= 0) it else Int.MAX_VALUE }

    /** Stably orders [items] according to [order], preserving original order when [order] is empty. */
    fun <T> sortByOrder(items: List<T>, order: List<String>, idOf: (T) -> String): List<T> =
        if (order.isEmpty()) items else items.sortedBy { rank(idOf(it), order) }

    /** Picks the highest-ranked non-null candidate according to [order] (default order when empty). */
    fun <T> pickPreferred(candidates: List<Pair<String, T?>>, order: List<String>): Pair<String, T>? =
        sortByOrder(candidates, order) { it.first }
            .firstNotNullOfOrNull { (id, found) -> found?.let { id to it } }

    /** True when Spotify's uncapped word-synced lyrics rank at or ahead of AMLL and all tier-2 sources. */
    fun spotifyWinsWordEarly(order: List<String>, tier2Ids: List<String> = WORD_TIER2_IDS): Boolean {
        val spotifyRank = rank("spotify", order)
        val amllRank = rank("amll", order)
        val tier2MinRank = tier2Ids.minOf { rank(it, order) }
        return spotifyRank <= amllRank && spotifyRank <= tier2MinRank
    }

    /** True when AMLL word-synced lyrics can return before querying tier-2 word sources. */
    fun amllWinsWordEarly(
        order: List<String>,
        spotifyHasUncappedWords: Boolean,
        tier2Ids: List<String> = WORD_TIER2_IDS,
    ): Boolean {
        val amllRank = rank("amll", order)
        val spotifyRank = rank("spotify", order)
        val tier2MinRank = tier2Ids.minOf { rank(it, order) }
        return amllRank <= tier2MinRank && (!spotifyHasUncappedWords || amllRank < spotifyRank)
    }

    /** True when Spotify line lyrics should beat LRCLIB fallback under [order]. */
    fun preferSpotifyOverLrclib(order: List<String>): Boolean =
        order.isEmpty() || rank("spotify", order) <= rank("lrclib", order)

    /** True when an opt-in fallback source (NetEase / Genius) should be queried under [extraSources] or [order]. */
    fun shouldQueryOptIn(sourceId: String, extraSources: Boolean, order: List<String>): Boolean =
        extraSources || rank(sourceId, order) < Int.MAX_VALUE
}
