package com.music.spotui.data.api

/** The lyrics source order the user set in Settings, as [LyricsApi.Source] ids. */
internal object LyricsOrder {
    fun current(): List<String> =
        runCatching { com.music.spotui.extensions.Extensions.lyricsOrder() }.getOrDefault(emptyList())

    /** Where [sourceId] sits in [order]; a source the user never placed comes after all placed ones. */
    fun rank(sourceId: String, order: List<String>): Int =
        order.indexOf(sourceId).let { if (it >= 0) it else Int.MAX_VALUE }
}
