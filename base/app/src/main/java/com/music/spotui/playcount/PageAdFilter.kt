package com.music.spotui.playcount

/**
 * Lightweight predicate helper for stripping ad/sponsored cards from catalog feeds.
 */
object PageAdFilter {
    private val adMarkers = arrayOf(
        "ad",
        "ads",
        "advertisement",
        "sponsored",
        "promoted",
        "upsell",
        "premium_promo",
    )

    private val adUriFragments = arrayOf(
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
        if (type != null) {
            val trimmed = type.trim()
            if (trimmed.length in 2..13) {
                for (i in adMarkers.indices) {
                    if (trimmed.equals(adMarkers[i], ignoreCase = true)) return true
                }
            }
        }
        if (!uri.isNullOrEmpty()) {
            for (i in adUriFragments.indices) {
                if (uri.contains(adUriFragments[i], ignoreCase = true)) return true
            }
        }
        if (!id.isNullOrEmpty() && (id.startsWith("ad_", ignoreCase = true) || id.startsWith("sponsor_", ignoreCase = true))) {
            return true
        }
        return false
    }

    fun <T> filter(
        items: List<T>,
        idOf: (T) -> String?,
        typeOf: (T) -> String? = { null },
        uriOf: (T) -> String? = { null },
        sponsoredOf: (T) -> Boolean = { false },
    ): List<T> {
        if (items.isEmpty()) return emptyList()
        return items.filterNot { item ->
            isAdItem(
                id = idOf(item),
                type = typeOf(item),
                uri = uriOf(item),
                isSponsoredFlag = sponsoredOf(item),
            )
        }
    }
}
