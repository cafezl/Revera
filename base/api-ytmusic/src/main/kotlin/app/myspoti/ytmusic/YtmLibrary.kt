/* SPDX-License-Identifier: GPL-3.0-only
 *
 * The browse ids (FEmusic_liked_playlists, VLLM, FEmusic_history) are those InnerTune and Metrolist use
 * (https://github.com/z-huang/InnerTune, GPL-3.0, innertube/.../YouTube.kt).
 */
package app.myspoti.ytmusic

import app.myspoti.api.Album
import app.myspoti.api.Artist
import app.myspoti.api.ArtistPage
import app.myspoti.api.Catalog
import app.myspoti.api.Episode
import app.myspoti.api.MediaCard
import app.myspoti.api.Page
import app.myspoti.api.Playlist
import app.myspoti.api.Search
import app.myspoti.api.SearchResults
import app.myspoti.api.TopTrack
import app.myspoti.api.Track
import app.myspoti.api.Uri
import app.myspoti.api.account.AccountLibrary
import app.myspoti.ytmusic.YtmParse.Item
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/** The account's library on YouTube Music, read on the user's session ([api]): Liked music, its playlists, its history. */
class YtmLibrary(private val api: InnerTube, private val maxPages: Int = 20, private val home: YtmHome? = null) : AccountLibrary {
    override val provider: String get() = Ytm.PROVIDER

    private class BrowseCursor(
        val items: ArrayList<Track> = ArrayList(),
        val entries: HashSet<String> = HashSet(),
        val tokens: HashSet<String> = HashSet(),
        var continuation: String? = null,
        var pages: Int = 0,
        var mutationVersion: Long = 0L,
        var updatedAtMs: Long = 0L,
    )

    private val cursors = ConcurrentHashMap<String, BrowseCursor>()
    private val cursorLocks = ConcurrentHashMap<String, Mutex>()

    /** Clears cached pagination state for [browseId], or all browse lists when null. */
    fun invalidate(browseId: String? = null) {
        if (browseId == null) cursors.clear() else cursors.remove(browseId)
    }

    /** Fetches pages until [offset] + [limit] tracks are available (or the list ends), returning only the requested slice. */
    private suspend fun page(browseId: String, offset: Int, limit: Int): Page<Track> {
        val needed = offset + limit
        val lock = cursorLocks.computeIfAbsent(browseId) { Mutex() }
        return lock.withLock {
            val now = System.currentTimeMillis()
            val version = api.mutationVersion.get()
            var cursor = cursors[browseId]
            if (cursor == null || cursor.mutationVersion != version || now - cursor.updatedAtMs > CURSOR_TTL_MS) {
                cursor = BrowseCursor(mutationVersion = version, updatedAtMs = now)
                val first = api.browse(browseId)
                val slice = YtmParse.playlistSlice(first)
                for (track in slice.tracks) {
                    if (cursor.entries.add(track.uid?.takeIf(String::isNotBlank) ?: track.uri)) cursor.items.add(track)
                }
                cursor.continuation = slice.continuation?.takeIf(cursor.tokens::add)
                cursor.pages = 1
                cursor.updatedAtMs = System.currentTimeMillis()
                if (cursors.size >= CURSOR_MAX_ENTRIES) {
                    val cutoff = cursor.updatedAtMs - CURSOR_TTL_MS
                    cursors.entries.removeIf { it.value.updatedAtMs < cutoff }
                    if (cursors.size >= CURSOR_MAX_ENTRIES) cursors.clear()
                }
                cursors[browseId] = cursor
            }
            while (cursor.continuation != null && cursor.items.size < needed && cursor.pages < maxPages) {
                val token = cursor.continuation!!
                val nextAnswer = api.browseMore(token)
                val slice = YtmParse.playlistSlice(nextAnswer)
                for (track in slice.tracks) {
                    if (cursor.entries.add(track.uid?.takeIf(String::isNotBlank) ?: track.uri)) cursor.items.add(track)
                }
                cursor.continuation = slice.continuation?.takeIf(cursor.tokens::add)
                cursor.pages++
                cursor.updatedAtMs = System.currentTimeMillis()
            }
            val total = cursor.items.size
            val from = offset.coerceIn(0, total)
            val to = (from + limit.coerceAtLeast(0)).coerceAtMost(total)
            val items = if (from < to) ArrayList(cursor.items.subList(from, to)) else emptyList()
            val more = cursor.continuation != null
            val hasNext = total > offset + limit || more
            Page(items, offset, if (more) total + 1 else total, if (hasNext) offset + items.size else null)
        }
    }

    override suspend fun likedTracks(offset: Int, limit: Int): Page<Track> = page(LIKED_MUSIC, offset, limit)

    override suspend fun playlists(): List<Playlist> {
        val answer = api.browse(LIKED_PLAYLISTS)
        home?.remember(answer)
        return YtmParse.cards(answer).filterIsInstance<Item.PlaylistItem>().map { it.playlist }
    }

    /** One browse/continuation walk: publish each page without refetching all earlier pages. */
    suspend fun playlistPages(uri: Uri, accept: suspend (JsonObject, List<Track>, Boolean) -> Unit) {
        val first = api.browse("VL" + idOf(uri, "playlist"))
        var answer = first
        val out = LinkedHashMap<String, Track>()
        val tokens = mutableSetOf<String>()
        var pages = 0
        while (true) {
            val slice = YtmParse.playlistSlice(answer)
            slice.tracks.forEach { out.putIfAbsent(it.uid?.takeIf(String::isNotBlank) ?: it.uri, it) }
            val next = slice.continuation
            val more = next != null && tokens.add(next) && ++pages < maxPages
            accept(first, out.values.toList(), !more)
            if (!more) return
            answer = api.browseMore(next!!)
        }
    }

    override suspend fun playlistTracks(uri: Uri, offset: Int, limit: Int): Page<Track> = page("VL" + idOf(uri, "playlist"), offset, limit)

    override suspend fun history(limit: Int): List<Track> =
        YtmParse.rows(api.browse(HISTORY)).filterIsInstance<Item.Song>().map { it.track }.distinctBy { it.uri }.take(limit)

    companion object {
        private const val CURSOR_TTL_MS = 60_000L
        private const val CURSOR_MAX_ENTRIES = 32
        const val LIKED_MUSIC = "VLLM"
        const val LIKED_PLAYLISTS = "FEmusic_liked_playlists"
        const val HISTORY = "FEmusic_history"

        /** The id of a `ytmusic:{kind}:{id}` uri (or the bare id). */
        fun idOf(uri: Uri, kind: String): String {
            val prefix = "${Ytm.PROVIDER}:$kind:"
            require(!uri.contains(':') || uri.startsWith(prefix)) { "not a YouTube Music $kind: $uri" }
            return uri.removePrefix(prefix)
        }
    }
}

/**
 * YouTube Music's metadata on the user's session, through the app's contract (the catalog's
 * [app.myspoti.catalog.ApiProvider] wraps it): searches, songs, albums and artists. YouTube Music
 * gives no ISRC; kinds it does not have (shows, audiobooks, users, genres) answer empty. One page per
 * search: a later page is empty.
 */
class YtmMetadata(private val api: InnerTube) : Search, Catalog {
    private class Cached<T>(val value: T, val atMs: Long)

    private val albumCache = ConcurrentHashMap<String, Cached<Pair<Album, List<Track>>>>()
    private val artistCache = ConcurrentHashMap<String, Cached<YtmParse.ArtistPage>>()

    private fun <T> one(items: List<T>, offset: Int, limit: Int) =
        if (offset > 0) Page(emptyList<T>(), offset, items.size, null) else Page(items.take(limit), 0, items.size, null)

    private fun <T> slicePage(items: List<T>, offset: Int, limit: Int): Page<T> {
        val from = offset.coerceIn(0, items.size)
        val to = (from + limit.coerceAtLeast(0)).coerceAtMost(items.size)
        val pageItems = if (from < to) items.subList(from, to) else emptyList()
        return Page(pageItems, offset, items.size, (offset + limit).takeIf { it < items.size })
    }

    private suspend fun found(query: String) = YtmParse.search(api.search(query))

    override suspend fun all(query: String, limit: Int): SearchResults {
        val items = found(query)
        val tracks = ArrayList<Track>()
        val artists = ArrayList<Artist>()
        val albums = ArrayList<Album>()
        val playlists = ArrayList<Playlist>()
        for (item in items) {
            when (item) {
                is Item.Song -> tracks.add(item.track)
                is Item.ArtistItem -> artists.add(item.artist)
                is Item.AlbumItem -> albums.add(item.album)
                is Item.PlaylistItem -> playlists.add(item.playlist)
            }
        }
        return SearchResults(
            one(tracks, 0, limit),
            one(artists, 0, limit),
            one(albums, 0, limit),
            one(playlists, 0, limit),
        )
    }

    override suspend fun tracks(query: String, offset: Int, limit: Int) = one(if (offset > 0) emptyList() else found(query).filterIsInstance<Item.Song>().map { it.track }, offset, limit)
    override suspend fun artists(query: String, offset: Int, limit: Int) = one(if (offset > 0) emptyList() else found(query).filterIsInstance<Item.ArtistItem>().map { it.artist }, offset, limit)
    override suspend fun albums(query: String, offset: Int, limit: Int) = one(if (offset > 0) emptyList() else found(query).filterIsInstance<Item.AlbumItem>().map { it.album }, offset, limit)
    override suspend fun playlists(query: String, offset: Int, limit: Int) = one(if (offset > 0) emptyList() else found(query).filterIsInstance<Item.PlaylistItem>().map { it.playlist }, offset, limit)
    override suspend fun shows(query: String, offset: Int, limit: Int) = Page(emptyList<MediaCard>(), offset, 0, null)
    override suspend fun episodes(query: String, offset: Int, limit: Int) = Page(emptyList<Episode>(), offset, 0, null)
    override suspend fun audiobooks(query: String, offset: Int, limit: Int) = Page(emptyList<MediaCard>(), offset, 0, null)
    override suspend fun users(query: String, offset: Int, limit: Int) = Page(emptyList<MediaCard>(), offset, 0, null)
    override suspend fun genres(query: String, offset: Int, limit: Int) = Page(emptyList<MediaCard>(), offset, 0, null)
    override suspend fun suggestions(query: String, limit: Int): List<String> = emptyList()
    override suspend fun recent(): List<MediaCard> = emptyList()
    override suspend fun clearRecent() {}

    override suspend fun track(uri: Uri): Track {
        val id = YtmLibrary.idOf(uri, "track")
        return YtmParse.watchNextTrack(id, api.next(id)) ?: throw NoSuchElementException("${Ytm.PROVIDER} has no track $id")
    }

    private suspend fun albumPage(uri: Uri): Pair<Album, List<Track>> {
        val id = YtmLibrary.idOf(uri, "album")
        val now = System.currentTimeMillis()
        albumCache[id]?.takeIf { now - it.atMs < METADATA_CACHE_TTL_MS }?.let { return it.value }
        val parsed = YtmParse.album(id, api.browse(id))
        putBounded(albumCache, id, parsed, System.currentTimeMillis())
        return parsed
    }

    private suspend fun artistOf(uri: Uri): YtmParse.ArtistPage {
        val id = YtmLibrary.idOf(uri, "artist")
        val now = System.currentTimeMillis()
        artistCache[id]?.takeIf { now - it.atMs < METADATA_CACHE_TTL_MS }?.let { return it.value }
        val parsed = YtmParse.artist(id, api.browse(id))
        putBounded(artistCache, id, parsed, System.currentTimeMillis())
        return parsed
    }

    private fun <T> putBounded(cache: ConcurrentHashMap<String, Cached<T>>, key: String, value: T, now: Long) {
        if (cache.size >= METADATA_CACHE_MAX) {
            val cutoff = now - METADATA_CACHE_TTL_MS
            cache.entries.removeIf { it.value.atMs < cutoff }
            if (cache.size >= METADATA_CACHE_MAX) cache.clear()
        }
        cache[key] = Cached(value, now)
    }

    override suspend fun album(uri: Uri): Album = albumPage(uri).first
    override suspend fun albumTracks(uri: Uri, offset: Int, limit: Int): Page<Track> =
        slicePage(albumPage(uri).second, offset, limit)
    override suspend fun artist(uri: Uri): Artist = artistOf(uri).artist
    override suspend fun artistTopTracks(uri: Uri): List<Track> = artistOf(uri).songs
    override suspend fun artistPage(uri: Uri): ArtistPage {
        val p = artistOf(uri)
        return ArtistPage(p.artist, p.about, p.artist.images, p.songs.map { TopTrack(it, null) }, p.albums, emptyList(), p.related)
    }
    override suspend fun isrc(trackUri: Uri): String? = null
    override suspend fun discography(uri: Uri, offset: Int, limit: Int): Page<Album> =
        slicePage(artistOf(uri).albums, offset, limit)
    override suspend fun relatedArtists(uri: Uri): List<Artist> = artistOf(uri).related
    override suspend fun appearsOn(uri: Uri): List<Album> = emptyList()
    override suspend fun similarAlbums(trackUri: Uri, limit: Int): List<Album> = emptyList()

    private companion object {
        const val METADATA_CACHE_TTL_MS = 30_000L
        const val METADATA_CACHE_MAX = 16
    }
}
