package app.myspoti.extensions

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The specific page elements an extension can replace, never the app's controls. */
object Artwork {
    const val ARTIST_LOGO = "artist-logo"
    const val ALBUM_LOGO = "album-logo"
    const val ARTIST_HEADER = "artist-header"
    val slots = setOf(ARTIST_LOGO, ALBUM_LOGO, ARTIST_HEADER)

    fun request(slot: String, uri: String, name: String, artist: String = "", originalUrl: String? = null): String {
        require(slot in slots)
        return buildJsonObject {
            put("slot", slot); put("uri", uri); put("name", name); put("artist", artist)
            originalUrl?.let { put("originalUrl", it) }
        }.toString()
    }

    /** Null or an empty answer leaves the app's own resource in place. Local files are never accepted. */
    fun parse(json: String): String? {
        val value = runCatching { ExtJson.parseToJsonElement(json).jsonObject["url"]?.jsonPrimitive }
            .getOrElse { throw ExtensionException("artwork: expected { url }") }
            ?: return null
        if (!value.isString) throw ExtensionException("artwork: url must be a string")
        val text = value.content.trim().ifEmpty { return null }
        val url = text.takeIf { it.length <= 8192 }?.toHttpUrlOrNull()
            ?: throw ExtensionException("artwork: invalid URL")
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || SafeNet.isBlockedHost(url.host))
            throw ExtensionException("artwork: expected a public HTTPS URL without credentials")
        return url.toString()
    }
}
