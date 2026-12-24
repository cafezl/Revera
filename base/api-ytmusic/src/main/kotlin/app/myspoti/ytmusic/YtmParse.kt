/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.ytmusic

import app.myspoti.api.Album
import app.myspoti.api.AlbumRef
import app.myspoti.api.Artist
import app.myspoti.api.ArtistRef
import app.myspoti.api.Image
import app.myspoti.api.Playlist
import app.myspoti.api.Track
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Reads the web app's answers (browse, search, watch-next) into the app's models, leniently: the
 * answers are walked for the renderers that carry items (`musicResponsiveListItemRenderer` rows,
 * `musicTwoRowItemRenderer` cards, `playlistPanelVideoRenderer` queue rows), so a moved shelf or a new
 * wrapper does not break the read. Uris are the catalog's: `ytmusic:track:{videoId}`,
 * `ytmusic:album:{MPREb_…}`, `ytmusic:artist:{UC…}`, `ytmusic:playlist:{id}`.
 */
object YtmParse {
    sealed interface Item {
        data class Song(val track: Track) : Item
        data class AlbumItem(val album: Album) : Item
        data class ArtistItem(val artist: Artist) : Item
        data class PlaylistItem(val playlist: Playlist) : Item
    }

    // ── JSON helpers ──

    private fun JsonElement?.o(): JsonObject? = this as? JsonObject
    private fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.a(k: String): JsonArray? = this[k] as? JsonArray
    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    /** Every object found under [key], anywhere in [e], in document order. */
    fun deep(e: JsonElement?, key: String): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        fun walk(x: JsonElement?) {
            when (x) {
                is JsonObject -> for ((k, v) in x) { if (k == key && v is JsonObject) out += v; walk(v) }
                is JsonArray -> for (item in x) walk(item)
                else -> {}
            }
        }
        walk(e)
        return out
    }

    /** First object under [key] matching [predicate], stopping traversal immediately when found. */
    internal fun deepFirst(e: JsonElement?, key: String, predicate: (JsonObject) -> Boolean = { true }): JsonObject? {
        when (e) {
            is JsonObject -> for ((k, v) in e) {
                if (k == key && v is JsonObject && predicate(v)) return v
                val found = deepFirst(v, key, predicate)
                if (found != null) return found
            }
            is JsonArray -> for (item in e) {
                val found = deepFirst(item, key, predicate)
                if (found != null) return found
            }
            else -> {}
        }
        return null
    }

    internal fun deepAny(e: JsonElement?, key: String, predicate: (JsonObject) -> Boolean = { true }): Boolean =
        deepFirst(e, key, predicate) != null

    internal fun deepAnyKey(e: JsonElement?, keys: Set<String>): Boolean {
        when (e) {
            is JsonObject -> for ((k, v) in e) {
                if (v is JsonObject && k in keys) return true
                if (deepAnyKey(v, keys)) return true
            }
            is JsonArray -> for (item in e) {
                if (deepAnyKey(item, keys)) return true
            }
            else -> {}
        }
        return false
    }

    /** Collects objects for all [keys] in a single tree traversal, preserving document order per key. */
    internal fun deepMulti(e: JsonElement?, keys: Set<String>): Map<String, MutableList<JsonObject>> {
        val out = HashMap<String, MutableList<JsonObject>>(keys.size * 2)
        fun walk(x: JsonElement?) {
            when (x) {
                is JsonObject -> for ((k, v) in x) {
                    if (v is JsonObject && k in keys) out.getOrPut(k) { ArrayList() }.add(v)
                    walk(v)
                }
                is JsonArray -> for (item in x) walk(item)
                else -> {}
            }
        }
        walk(e)
        return out
    }

    private fun runs(o: JsonObject?): List<JsonObject> = o?.a("runs")?.mapNotNull { it.o() }.orEmpty()

    /** The text of a `{runs: [...]}` or `{simpleText}` field. */
    fun text(o: JsonObject?): String? {
        if (o == null) return null
        o.s("simpleText")?.let { return it }
        val arr = o.a("runs") ?: return null
        if (arr.isEmpty()) return null
        if (arr.size == 1) return arr[0].o()?.s("text")?.takeIf { it.isNotEmpty() }
        val sb = StringBuilder()
        for (el in arr) el.o()?.s("text")?.let { sb.append(it) }
        return if (sb.isEmpty()) null else sb.toString()
    }

    private fun browseOf(o: JsonObject?): Pair<String, String?>? {
        val b = o?.o("navigationEndpoint")?.o("browseEndpoint") ?: return null
        val id = b.s("browseId") ?: return null
        val type = b.o("browseEndpointContextSupportedConfigs")?.o("browseEndpointContextMusicConfig")?.s("pageType")
        return id to type
    }

    private fun watchOf(o: JsonObject?): JsonObject? = o?.o("navigationEndpoint")?.o("watchEndpoint")

    private fun videoType(watch: JsonObject?): String? =
        watch?.o("watchEndpointMusicSupportedConfigs")?.o("watchEndpointMusicConfig")?.s("musicVideoType")

    fun images(o: JsonObject?): List<Image> {
        if (o == null) return emptyList()
        val list = deepFirst(o, "thumbnail") { t -> t.a("thumbnails") != null }?.a("thumbnails") ?: o.a("thumbnails") ?: return emptyList()
        if (list.isEmpty()) return emptyList()
        val out = ArrayList<Image>(list.size)
        for (el in list) {
            val t = el.o() ?: continue
            val url = t.s("url") ?: continue
            out.add(Image(url, (t["width"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull(), (t["height"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()))
        }
        return out
    }

    /** "3:45" or "1:02:03" in ms; null when it is not a length. */
    fun lengthMs(s: String?): Long? {
        if (s == null) return null
        var start = 0
        var end = s.length
        while (start < end && s[start].isWhitespace()) start++
        while (end > start && s[end - 1].isWhitespace()) end--
        val len = end - start
        if (len != 4 && len != 5 && len != 7 && len != 8) return null
        var i = start
        var first = 0L
        var digits = 0
        while (i < end && s[i] in '0'..'9') {
            first = first * 10 + (s[i] - '0')
            digits++
            i++
        }
        if (digits !in 1..2 || i >= end || s[i] != ':') return null
        var acc = first
        var groups = 0
        while (i < end) {
            if (s[i] != ':' || i + 2 >= end) return null
            val d1 = s[i + 1]
            val d2 = s[i + 2]
            if (d1 !in '0'..'9' || d2 !in '0'..'9') return null
            acc = acc * 60 + (d1 - '0') * 10 + (d2 - '0')
            groups++
            i += 3
        }
        return if (groups in 1..2) acc * 1000L else null
    }

    private val YEAR = Regex("""(19|20)\d{2}""")

    private const val ALBUM = "MUSIC_PAGE_TYPE_ALBUM"
    private const val ARTIST = "MUSIC_PAGE_TYPE_ARTIST"
    private const val CHANNEL = "MUSIC_PAGE_TYPE_USER_CHANNEL"
    private const val PLAYLIST = "MUSIC_PAGE_TYPE_PLAYLIST"
    private const val EPISODE = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"

    private fun uri(kind: String, id: String) = "${Ytm.PROVIDER}:$kind:$id"
    fun playlistUri(browseId: String) = uri("playlist", browseId.removePrefix("VL"))

    private fun artistsIn(rs: List<JsonObject>): List<ArtistRef> = rs.mapNotNull { r ->
        val (id, type) = browseOf(r) ?: return@mapNotNull null
        if (type == ARTIST || type == CHANNEL) ArtistRef(uri("artist", id), r.s("text").orEmpty()) else null
    }

    private fun albumIn(rs: List<JsonObject>, images: List<Image> = emptyList()): AlbumRef? = rs.firstNotNullOfOrNull { r ->
        val (id, type) = browseOf(r) ?: return@firstNotNullOfOrNull null
        if (type == ALBUM) AlbumRef(uri("album", id), r.s("text").orEmpty(), images) else null
    }

    private fun explicit(o: JsonObject): Boolean = deepAny(o, "musicInlineBadgeRenderer") { b ->
        b.o("icon")?.s("iconType") == "MUSIC_EXPLICIT_BADGE"
    }

    /** One `musicResponsiveListItemRenderer`: a song, or an album, artist or playlist row (search, library). */
    fun row(r: JsonObject): Item? = rowWithImages(r, null)

    internal fun rowWithImages(r: JsonObject, precomputedImages: List<Image>?): Item? {
        val flex = r.a("flexColumns")?.mapNotNull { it.o()?.o("musicResponsiveListItemFlexColumnRenderer")?.o("text") }.orEmpty()
        val fixed = r.a("fixedColumns")?.mapNotNull { it.o()?.o("musicResponsiveListItemFixedColumnRenderer")?.o("text") }.orEmpty()
        val titleRuns = runs(flex.getOrNull(0))
        val title = titleRuns.firstOrNull()?.s("text") ?: return null
        val rest = if (flex.size <= 1) emptyList() else flex.drop(1).flatMap(::runs)
        val imgs = precomputedImages ?: images(r.o("thumbnail"))
        val watch = watchOf(titleRuns.firstOrNull())
            ?: r.o("overlay")?.let { deepFirst(it, "playNavigationEndpoint")?.o("watchEndpoint") }
        val videoId = r.o("playlistItemData")?.s("videoId") ?: watch?.s("videoId")
        val browse = browseOf(r)
        if (videoId != null && (browse == null || browse.second == null)) {
            if (videoType(watch) == EPISODE) return null
            var length = 0L
            var foundLen = false
            for (f in fixed) {
                val ms = lengthMs(text(f))
                if (ms != null) { length = ms; foundLen = true; break }
            }
            if (!foundLen) {
                for (run in rest) {
                    val ms = lengthMs(run.s("text"))
                    if (ms != null) { length = ms; break }
                }
            }
            var artists = artistsIn(rest)
            // A row of an album page or a playlist made by the account may name its artist without a link.
            if (artists.isEmpty()) rest.firstOrNull()?.s("text")?.takeIf { it.isNotBlank() && lengthMs(it) == null }?.let { artists = listOf(ArtistRef("", it)) }
            val greyed = r.s("musicItemRendererDisplayPolicy") == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT"
            return Item.Song(Track(uri("track", videoId), title, length, artists, albumIn(rest, imgs), explicit(r), playable = !greyed,
                uid = r.o("playlistItemData")?.s("playlistSetVideoId")))
        }
        val (id, type) = browse ?: return null
        return card(title, id, type, rest, imgs)
    }

    /** One `musicTwoRowItemRenderer`: an album, artist, playlist or song card (carousels, grids). */
    fun twoRow(c: JsonObject): Item? = twoRowWithImages(c, null)

    internal fun twoRowWithImages(c: JsonObject, precomputedImages: List<Image>?): Item? {
        val title = text(c.o("title")) ?: return null
        val sub = runs(c.o("subtitle"))
        val imgs = precomputedImages ?: images(c.o("thumbnailRenderer"))
        val (id, type) = browseOf(c) ?: run {
            val watch = watchOf(c) ?: return null
            val videoId = watch.s("videoId") ?: return null
            if (videoType(watch) == EPISODE) return null
            return Item.Song(Track(uri("track", videoId), title, 0, artistsIn(sub), albumIn(sub, imgs), explicit(c)))
        }
        return card(title, id, type, sub, imgs)
    }

    private fun card(title: String, id: String, type: String?, sub: List<JsonObject>, imgs: List<Image>): Item? {
        val words = sub.mapNotNull { it.s("text")?.trim() }.filter { it.isNotEmpty() && it != "•" }
        return when {
            type == ALBUM -> Item.AlbumItem(Album(
                uri("album", id), title, artistsIn(sub), imgs,
                type = words.firstOrNull()?.lowercase()?.takeIf { it in ALBUM_KINDS } ?: "album",
                releaseDate = words.firstOrNull { YEAR.matches(it) }, trackCount = 0,
            ))
            type == ARTIST || type == CHANNEL -> Item.ArtistItem(Artist(uri("artist", id), title, imgs))
            type == PLAYLIST || id.startsWith("VL") -> Item.PlaylistItem(Playlist(
                playlistUri(id), title, description = null,
                owner = words.firstOrNull { !it.equals("Playlist", ignoreCase = true) && countOf(it) == null },
                images = imgs, trackCount = words.firstNotNullOfOrNull(::countOf) ?: 0,
            ))
            else -> null
        }
    }

    private val ALBUM_KINDS = setOf("album", "single", "ep")
    private val COUNT = Regex("""([\d,.\s]+)\s+(songs?|tracks?|titres?|chansons?)""", RegexOption.IGNORE_CASE)
    private fun countOf(s: String): Int? {
        val value = COUNT.find(s)?.groups?.get(1)?.value ?: return null
        var result = 0
        var hasDigit = false
        for (i in value.indices) {
            val c = value[i]
            if (c in '0'..'9') {
                val d = c - '0'
                if (result > (Int.MAX_VALUE - d) / 10) return null
                result = result * 10 + d
                hasDigit = true
            }
        }
        return if (hasDigit) result else null
    }

    private val ROW_CONTAINERS = listOf(
        "musicPlaylistShelfRenderer", "musicShelfRenderer", "musicPlaylistShelfContinuation", "musicShelfContinuation",
        "appendContinuationItemsAction",
    )
    private val ROW_CONTAINER_SET = ROW_CONTAINERS.toSet()
    private val PLAYLIST_SLICE_KEYS = setOf("musicPlaylistShelfRenderer", "musicPlaylistShelfContinuation", "appendContinuationItemsAction")
    private val SEARCH_KEYS = setOf("musicCardShelfRenderer", "musicShelfRenderer", "musicTwoRowItemRenderer")
    private val ARTIST_KEYS = setOf("musicShelfRenderer", "musicTwoRowItemRenderer")

    /** The rows of an answer's lists (not those of its carousels of suggestions), in order, once each. */
    fun rows(answer: JsonElement): List<Item> {
        val byContainer = deepMulti(answer, ROW_CONTAINER_SET)
        val found = ArrayList<JsonObject>()
        // Nested containers hold the same rows: identity keeps each row once.
        val seen = java.util.IdentityHashMap<JsonObject, Boolean>()
        for (key in ROW_CONTAINERS) {
            val containers = byContainer[key] ?: continue
            for (c in containers) for (r in deep(c, "musicResponsiveListItemRenderer")) {
                if (seen.put(r, true) == null) found.add(r)
            }
        }
        return found.mapNotNull(::row)
    }

    /** A playlist's own rows and token. Section-list continuations can load suggestions instead. */
    data class PlaylistSlice(val tracks: List<Track>, val continuation: String?)

    fun playlistSlice(answer: JsonElement): PlaylistSlice {
        val found = deepMulti(answer, PLAYLIST_SLICE_KEYS)
        val shelves = ArrayList<JsonObject>().apply {
            found["musicPlaylistShelfRenderer"]?.let(::addAll)
            found["musicPlaylistShelfContinuation"]?.let(::addAll)
        }
        val lists = if (shelves.isNotEmpty()) shelves.mapNotNull { it.a("contents") } else
            found["appendContinuationItemsAction"].orEmpty().filterNot {
                val target = it.s("targetId").orEmpty().lowercase()
                "suggest" in target || "recommend" in target
            }.mapNotNull { it.a("continuationItems") }
        // Read direct playlist items only: nested menus and alternative renderers are not entries.
        val tracks = ArrayList<Track>()
        val seenKeys = HashSet<String>()
        for (entries in lists) {
            for (entry in entries) {
                val song = entry.o()?.o("musicResponsiveListItemRenderer")?.let(::row) as? Item.Song ?: continue
                val track = song.track
                if (seenKeys.add(track.uid?.takeIf(String::isNotBlank) ?: track.uri)) tracks.add(track)
            }
        }
        val next = shelves.firstNotNullOfOrNull { shelf ->
            shelf.a("continuations")?.let { deepFirst(it, "nextContinuationData") { c -> c.s("continuation") != null }?.s("continuation") }
        } ?: lists.firstNotNullOfOrNull { entries ->
            entries.firstNotNullOfOrNull { entry ->
                entry.o()?.o("continuationItemRenderer")?.let { renderer ->
                    deepFirst(renderer, "continuationCommand") { it.s("token") != null }?.s("token")
                        ?: deepFirst(renderer, "nextContinuationData") { it.s("continuation") != null }?.s("continuation")
                }
            }
        }
        return PlaylistSlice(tracks, next)
    }

    /** Every card of an answer (grids and carousels), in order. */
    data class RecommendationShelf(
        val title: String,
        val items: List<Item>,
        val speedDial: Boolean = false,
        val pinnedUris: Set<String> = emptySet(),
        val artwork: Map<String, List<Image>> = emptyMap(),
        val browseId: String? = null,
        val browseParams: String? = null,
        val subtitle: String = "",
        val profileImages: List<Image> = emptyList(),
    )

    fun home(answer: JsonElement): List<RecommendationShelf> =
        homeFromCarousels(deep(answer, "musicCarouselShelfRenderer"))

    internal fun homeFromCarousels(carousels: List<JsonObject>): List<RecommendationShelf> =
        carousels.mapNotNull { shelf ->
            val header = shelf.o("header")?.o("musicCarouselShelfBasicHeaderRenderer")
            val title = text(header?.o("title")) ?: return@mapNotNull null
            // This shelf is the web counterpart of the mobile app's Speed dial. Match its
            // endpoint, not a translated title or a particular pinned playlist.
            val speedDial = deepAny(header, "browseEndpoint") { it.s("browseId") == "FEmusic_listen_again" }
            val more = header?.o("moreContentButton")?.o("buttonRenderer")?.o("navigationEndpoint")?.o("browseEndpoint")
                ?: runs(header?.o("title")).firstOrNull()?.o("navigationEndpoint")?.o("browseEndpoint")
            val pinned = mutableSetOf<String>()
            val artwork = mutableMapOf<String, List<Image>>()
            val parsed = shelf.a("contents").orEmpty().mapNotNull { entry ->
                val entryObj = entry.o() ?: return@mapNotNull null
                val rowRenderer = entryObj.o("musicResponsiveListItemRenderer")
                val renderer = rowRenderer ?: entryObj.o("musicTwoRowItemRenderer") ?: return@mapNotNull null
                val imgs = images(renderer.o("thumbnailRenderer") ?: renderer.o("thumbnail"))
                val item = (if (rowRenderer != null) rowWithImages(rowRenderer, imgs) else twoRowWithImages(renderer, imgs))
                    ?: return@mapNotNull null
                val itemKey = key(item)
                // The default action describes the current state: KEEP_OFF removes an
                // existing pin; toggledIcon is the opposite action, not the current pin.
                if (deepAny(renderer, "toggleMenuServiceItemRenderer") { it.o("defaultIcon")?.s("iconType") == "KEEP_OFF" })
                    pinned += itemKey
                if (imgs.isNotEmpty()) artwork[itemKey] = imgs
                item
            }
            val items = if (speedDial) parsed else parsed.distinctBy(::key)
            // Repeated items in different shelves are intentional, including pinned cards.
            if (items.isEmpty()) null else RecommendationShelf(title, items, speedDial, pinned, artwork,
                more?.s("browseId"), more?.s("params"), text(header?.o("strapline")).orEmpty(), images(header?.o("thumbnail")))
        }

    fun cards(answer: JsonElement): List<Item> = deep(answer, "musicTwoRowItemRenderer").mapNotNull(::twoRow)

    /** The token of the answer's next page, when there is one. */
    fun continuation(answer: JsonElement): String? =
        deepFirst(answer, "nextContinuationData") { it.s("continuation") != null }?.s("continuation")
            ?: deepFirst(answer, "continuationCommand") { it.s("token") != null }?.s("token")

    /** The top result card of a search (`musicCardShelfRenderer`), as an item. */
    private fun topResultFrom(renderers: List<JsonObject>): List<Item> = renderers.mapNotNull { c ->
        val t = runs(c.o("title")).firstOrNull() ?: return@mapNotNull null
        val title = t.s("text") ?: return@mapNotNull null
        val sub = runs(c.o("subtitle"))
        val imgs = images(c.o("thumbnail"))
        val browse = browseOf(t)
        if (browse != null) card(title, browse.first, browse.second, sub, imgs)
        else watchOf(t)?.s("videoId")?.let { Item.Song(Track(uri("track", it), title, sub.firstNotNullOfOrNull { r -> lengthMs(r.s("text")) } ?: 0, artistsIn(sub), albumIn(sub, imgs))) }
    }

    /** A search answer: its top result, then its shelves' rows and cards, each item once. */
    fun search(answer: JsonElement): List<Item> {
        val found = deepMulti(answer, SEARCH_KEYS)
        val out = ArrayList<Item>()
        val seen = HashSet<String>()
        for (item in topResultFrom(found["musicCardShelfRenderer"].orEmpty())) {
            if (seen.add(key(item))) out.add(item)
        }
        for (s in found["musicShelfRenderer"].orEmpty()) {
            for (r in deep(s, "musicResponsiveListItemRenderer")) {
                val item = row(r) ?: continue
                if (seen.add(key(item))) out.add(item)
            }
        }
        for (c in found["musicTwoRowItemRenderer"].orEmpty()) {
            val item = twoRow(c) ?: continue
            if (seen.add(key(item))) out.add(item)
        }
        return out
    }

    private fun key(i: Item) = when (i) {
        is Item.Song -> i.track.uri
        is Item.AlbumItem -> i.album.uri
        is Item.ArtistItem -> i.artist.uri
        is Item.PlaylistItem -> i.playlist.uri
    }

    /** A page's header (album, artist, playlist): its title, its subtitle and strapline runs, its images. */
    class Header(val title: String?, val subtitle: List<String>, val artists: List<ArtistRef>, val images: List<Image>, val description: String?)

    fun header(answer: JsonElement): Header? {
        var bestPriority = Int.MAX_VALUE
        var h: JsonObject? = null
        fun walk(x: JsonElement?) {
            if (bestPriority == 0) return
            when (x) {
                is JsonObject -> for ((k, v) in x) {
                    if (v is JsonObject) {
                        val p = HEADER_PRIORITY[k]
                        if (p != null && p < bestPriority) {
                            bestPriority = p
                            h = v
                            if (p == 0) return
                        }
                    }
                    walk(v)
                    if (bestPriority == 0) return
                }
                is JsonArray -> for (item in x) {
                    walk(item)
                    if (bestPriority == 0) return
                }
                else -> {}
            }
        }
        walk(answer)
        val found = h ?: return null
        val sub = runs(found.o("subtitle")) + runs(found.o("secondSubtitle"))
        val strap = runs(found.o("straplineTextOne"))
        val desc = found.o("description")?.let { d -> text(d) ?: deepFirst(d, "description") { text(it) != null }?.let(::text) }
        return Header(
            text(found.o("title")),
            sub.mapNotNull { it.s("text")?.trim() }.filter { it.isNotEmpty() && it != "•" },
            artistsIn(strap).ifEmpty { artistsIn(sub) },
            images(found.o("thumbnail") ?: found.o("foregroundThumbnail")),
            desc,
        )
    }

    private val HEADER_PRIORITY = mapOf(
        "musicResponsiveHeaderRenderer" to 0,
        "musicDetailHeaderRenderer" to 1,
        "musicImmersiveHeaderRenderer" to 2,
        "musicVisualHeaderRenderer" to 3,
        "musicEditablePlaylistDetailHeaderRenderer" to 4,
    )

    /** An album page: the album and its songs (their album and cover are the page's). */
    fun album(browseId: String, answer: JsonElement): Pair<Album, List<Track>> {
        val h = header(answer)
        val name = h?.title.orEmpty()
        val images = h?.images.orEmpty()
        val ref = AlbumRef(uri("album", browseId), name, images)
        val artists = h?.artists.orEmpty()
        val songs = rows(answer).filterIsInstance<Item.Song>().map { s ->
            val t = s.track
            t.copy(album = t.album ?: ref, artists = t.artists.filter { it.uri.isNotEmpty() }.ifEmpty { artists.ifEmpty { t.artists } })
        }
        val words = h?.subtitle.orEmpty()
        val album = Album(
            ref.uri, name, artists, images,
            type = words.firstOrNull()?.lowercase()?.takeIf { it in ALBUM_KINDS } ?: "album",
            releaseDate = words.firstOrNull { YEAR.matches(it) }, trackCount = songs.size,
        )
        return album to songs
    }

    /** An artist page: the artist, its top songs, its releases and the artists like it. */
    class ArtistPage(val artist: Artist, val songs: List<Track>, val albums: List<Album>, val related: List<Artist>, val about: String?)

    fun artist(channelId: String, answer: JsonElement): ArtistPage {
        val h = header(answer)
        val artist = Artist(uri("artist", channelId), h?.title.orEmpty(), h?.images.orEmpty())
        val found = deepMulti(answer, ARTIST_KEYS)
        val songs = found["musicShelfRenderer"]?.firstOrNull()?.let { s -> deep(s, "musicResponsiveListItemRenderer").mapNotNull(::row) }
            .orEmpty().filterIsInstance<Item.Song>().map { it.track }
        val cards = found["musicTwoRowItemRenderer"].orEmpty().mapNotNull(::twoRow)
        val albums = ArrayList<Album>()
        val related = ArrayList<Artist>()
        val artistRef by lazy(LazyThreadSafetyMode.NONE) { listOf(ArtistRef(artist.uri, artist.name)) }
        for (c in cards) {
            when (c) {
                is Item.AlbumItem -> albums.add(c.album.copy(artists = c.album.artists.ifEmpty { artistRef }))
                is Item.ArtistItem -> if (c.artist.uri != artist.uri) related.add(c.artist)
                else -> {}
            }
        }
        return ArtistPage(artist, songs, albums, related, h?.description)
    }

    /** A song's own row in its watch-next list (`playlistPanelVideoRenderer`), or null. */
    fun watchNextTrack(videoId: String, answer: JsonElement): Track? {
        val r = deepFirst(answer, "playlistPanelVideoRenderer") { it.s("videoId") == videoId } ?: return null
        return watchNextTrackFromRenderer(videoId, r)
    }

    internal fun watchNextTrackFromRenderer(videoId: String, r: JsonObject): Track {
        val byline = runs(r.o("longBylineText"))
        val imgs = images(r.o("thumbnail"))
        return Track(
            uri("track", videoId), text(r.o("title")).orEmpty(), lengthMs(text(r.o("lengthText"))) ?: 0L,
            artistsIn(byline).ifEmpty { byline.firstOrNull()?.s("text")?.let { listOf(ArtistRef("", it)) }.orEmpty() },
            albumIn(byline, imgs), explicit(r),
        )
    }
}
