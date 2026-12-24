package app.myspoti.spotify

import app.myspoti.api.MediaKind
import app.myspoti.api.Page
import app.myspoti.api.RecentEntry
import app.myspoti.api.RecentItem
import app.myspoti.api.Recents
import app.myspoti.spotify.gql.Gql
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/**
 * The account's "Recently played", read from the Web Player's own list page.
 *
 * The app keeps a play counter of its own, but it only knows what this phone played. Spotify
 * keeps the account's list, so this is the same one the Web Player shows: `recents` with
 * `uris: ["spotify:list:recents:page"]` (offset, limit) returns a list page like a playlist's.
 *
 * Each row also carries a `formatListAttributes` array, and that array holds the grouping the
 * official page renders: a context row announces `children_group_id: N`, the plays it collected
 * carry `group_id_N`, `group_metadata` gives the context's play count and content type (music or
 * not), and `recent_type_saved` marks rows that were added rather than played (Liked Songs).
 */
class SpotifyRecents(private val gql: Gql) : Recents {
    override suspend fun recentEntries(offset: Int, limit: Int): Page<RecentEntry> {
        val response = gql.query("recents", vars(
            "uris" to listOf(RECENTS_PAGE),
            "offset" to offset,
            "limit" to limit,
        ))
        // data.lists[0] is the page itself: {name, uri, items{items[], pagingInfo, totalCount}}.
        val list = response.list("data.lists").firstOrNull() ?: return Page(emptyList(), offset, 0, null)
        val rows = list.obj("items") ?: return Page(emptyList(), offset, 0, null)
        return page(rows, offset, ::recentEntry)
    }

    private fun recentEntry(row: JsonElement): RecentEntry? {
        val item = recentItem(row) ?: return null
        val attributes = row.list("formatListAttributes")
        var group: String? = null
        var childrenGroup: String? = null
        var groupMetaRaw: String? = null
        var saved = false
        var hasNonMusicContentType = false
        for (attr in attributes) {
            val k = attr.str("key") ?: continue
            if (group == null && k.startsWith("group_id_")) {
                val id = k.removePrefix("group_id_")
                if (id != "0") group = id
            }
            when (k) {
                "group_metadata" -> if (groupMetaRaw == null) groupMetaRaw = attr.str("value")
                "children_group_id" -> if (childrenGroup == null) childrenGroup = attr.str("value")
                "recent_type_saved" -> saved = true
                else -> if (!hasNonMusicContentType && k.startsWith("content_type_") && k != "content_type_music") {
                    hasNonMusicContentType = true
                }
            }
        }
        val metadata = groupMetadata(groupMetaRaw)
        return RecentEntry(
            item = item,
            childrenGroup = childrenGroup,
            group = group,
            groupCount = metadata?.count,
            saved = saved,
            music = when {
                metadata?.contentType != null -> metadata.contentType == "music"
                hasNonMusicContentType -> false
                else -> item.kind !in PODCAST_KINDS
            },
        )
    }

    private fun recentItem(row: JsonElement): RecentItem? {
        // A row wraps its entity: `entity.data` is the entity, `entity._uri` repeats its uri.
        val entity = row.obj("entity") ?: return null
        val d = entity.obj("data") ?: entity
        val uri = d.str("uri") ?: entity.str("_uri") ?: return null
        val identity = d.obj("identityTrait")
        val title = identity.str("name") ?: d.str("name") ?: return null
        // identityTrait.type is localised by the server ("Titre", "Playlist", "EP"): it is the
        // type label the page prints, so it is kept rather than rebuilt from the entity type.
        val people = identity.list("contributors.items").mapNotNull { it.str("name") }
        // Artists carry a plain image, not a square cover: without the fallback their rows would
        // show an empty circle.
        val square = d.list("visualIdentityTrait.squareCoverImage.image.data.sources")
        return RecentItem(
            uri = uri,
            kind = kindOf(d.str("entityTypeTrait.type"), uri),
            title = title,
            subtitle = people.joinToString(", ").ifBlank { null },
            images = images(square).ifEmpty { images(d.list("visualIdentityTrait.image.data.sources")) },
            // Durations come in seconds here, unlike the tracks of the other operations.
            durationMs = (d.long("consumptionExperienceTrait.duration.seconds") ?: 0) * 1000,
            explicit = d.list("consumptionExperienceTrait.contentRatings")
                .any { (it as? JsonPrimitive)?.content == "CONTENT_RATING_EXPLICIT" },
            playedAtMs = playedOn(row.obj("addedAt")),
            typeLabel = identity.str("type"),
        )
    }

    private fun kindOf(entityType: String?, uri: String): MediaKind = when (entityType) {
        "ENTITY_TYPE_TRACK" -> MediaKind.TRACK
        "ENTITY_TYPE_ALBUM" -> MediaKind.ALBUM
        "ENTITY_TYPE_ARTIST" -> MediaKind.ARTIST
        "ENTITY_TYPE_PLAYLIST" -> MediaKind.PLAYLIST
        "ENTITY_TYPE_SHOW", "ENTITY_TYPE_PODCAST" -> MediaKind.SHOW
        "ENTITY_TYPE_EPISODE" -> MediaKind.EPISODE
        "ENTITY_TYPE_AUDIOBOOK" -> MediaKind.AUDIOBOOK
        else -> MediaKind.of(uri)
    }

    /** The row dates the play (`addedAt: {year, month, day}`): a day, with no time of day. */
    private fun playedOn(node: JsonElement?): Long? {
        val year = node.int("year") ?: return null
        val month = node.int("month") ?: return null
        val day = node.int("day") ?: return null
        return runCatching {
            LocalDate.of(year, month, day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    /** What `group_metadata` names: the row's content type ("music") and its play count. */
    private data class GroupMeta(val contentType: String?, val count: Int?)

    /**
     * `group_metadata` is a small protobuf blob: `1: index`, `4: {1: content type, 2: plays}`.
     * Its count is the "N titres lus" the row prints, and it stays right where counting the rows
     * would not: the last group of a page is cut by the page size.
     */
    private fun groupMetadata(base64: String?): GroupMeta? {
        if (base64.isNullOrBlank()) return null
        return runCatching {
            val bytes = Base64.getDecoder().decode(base64)
            var i = 0
            var type: String? = null
            var count: Int? = null
            while (i < bytes.size) {
                val tag = bytes[i++].toInt() and 0xFF
                when (tag and 7) {
                    // Varint field (the index): skipped, it repeats what children_group_id says.
                    0 -> { while (i < bytes.size && (bytes[i].toInt() and 0x80) != 0) i++; i++ }
                    2 -> {
                        val length = bytes[i++].toInt() and 0xFF
                        if (tag ushr 3 == 4 && i + length <= bytes.size) {
                            val inner = parseInnerGroupMeta(bytes, i, i + length)
                            type = inner.contentType
                            count = inner.count
                        }
                        i += length
                    }
                    else -> return@runCatching GroupMeta(type, count)
                }
            }
            GroupMeta(type, count)
        }.getOrNull()
    }

    /** Field 1 (content type) and field 2 (play count) of the inner message in one pass. */
    private fun parseInnerGroupMeta(bytes: ByteArray, start: Int, end: Int): GroupMeta {
        var i = start
        var type: String? = null
        var count: Int? = null
        while (i < end) {
            val tag = bytes[i++].toInt() and 0xFF
            when (tag and 7) {
                0 -> {
                    var value = 0
                    var shift = 0
                    while (i < end) {
                        val b = bytes[i++].toInt() and 0xFF
                        value = value or ((b and 0x7F) shl shift)
                        shift += 7
                        if (b and 0x80 == 0) break
                    }
                    if (tag ushr 3 == 2 && count == null) count = value
                }
                2 -> {
                    if (i >= end) break
                    val length = bytes[i++].toInt() and 0xFF
                    if (i + length > end) break
                    if (tag ushr 3 == 1 && type == null) type = String(bytes, i, length)
                    i += length
                }
                else -> break
            }
        }
        return GroupMeta(type, count)
    }

    private companion object {
        const val RECENTS_PAGE = "spotify:list:recents:page"

        /** Kinds that never count as music for the page's pills, whatever the attributes say. */
        val PODCAST_KINDS = setOf(MediaKind.SHOW, MediaKind.EPISODE, MediaKind.AUDIOBOOK, MediaKind.CHAPTER)
    }
}
