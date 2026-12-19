package com.music.spotui.playcount

/**
 * Lightweight predicate helper for stripping ad/sponsored cards from catalog feeds.
 */
object PageAdFilter {
    private val adMarkers = setOf(
        "ad",
        "ads",
        "advertisement",
        "sponsored",
        "promoted",
        "upsell",
        "premium_promo",
    )

    private val adUriFragments = listOf(
        ":ad:",
        "/ad/",
        "doubleclick",
        "adservice",
    )

    fun isAdItem(
        id: String?,
        type: String?,
        uri: String?,
        isSponsoredFlag: Boolean = false,
    ): Boolean {
        if (isSponsoredFlag) return true
        val t = type?.trim()?.lowercase()
        if (t != null && t in adMarkers) return true
        val u = uri?.lowercase() ?: ""
        if (adUriFragments.any { u.contains(it) }) return true
        val i = id?.lowercase() ?: ""
        if (i.startsWith("ad_") || i.startsWith("sponsor_")) return true
        return false
    }

    fun <T> filter(
        items: List<T>,
        idOf: (T) -> String?,
        typeOf: (T) -> String? = { null },
        uriOf: (T) -> String? = { null },
        sponsoredOf: (T) -> Boolean = { false },
    ): List<T> = items.filterNot { item ->
        isAdItem(
            id = idOf(item),
            type = typeOf(item),
            uri = uriOf(item),
            isSponsoredFlag = sponsoredOf(item),
        )
    }
}
