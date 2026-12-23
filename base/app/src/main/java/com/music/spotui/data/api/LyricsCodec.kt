package com.music.spotui.data.api

import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.LyricWord
import com.music.spotui.data.entity.Lyrics
import org.json.JSONArray
import org.json.JSONObject

/** Pure format helpers for sandboxed providers. They never fetch data or reach an account. */
object LyricsCodec {
    fun call(operation: String, input: String, newParser: () -> org.xmlpull.v1.XmlPullParser = { android.util.Xml.newPullParser() }): String {
        require(input.length <= 2 * 1024 * 1024) { "lyrics input too large" }
        val o = JSONObject(input)
        val body = o.optString("body")
        val track = o.optJSONObject("track") ?: JSONObject()
        val title = LyricsApi.cleanTitle(track.optString("title"))
        val artist = track.optString("artist").substringBefore(',').trim()
        val duration = track.optLong("durationMs")
        fun result(value: Lyrics?) = value?.let(::encode)?.toString() ?: "null"
        return when (operation) {
            "resolveUrl" -> JSONObject.quote(java.net.URI(o.getString("base")).resolve(body).toString())
            "clock" -> runCatching { body.removeSuffix("s").split(':').fold(0.0) { total, part -> total * 60 + part.toDouble() }.times(1000).toLong() }.getOrDefault(0).toString()
            "clean" -> JSONObject.quote(LyricsApi.cleanTitle(body))
            "match" -> LyricsApi.isPlausibleMatch(o.optString("title"), o.optString("artist"), (o.optLong("durationMs") / 1000).toInt(), title, artist, (duration / 1000).toInt()).toString()
            "sameSong" -> LyricsApi.sameSong(o.optString("title"), o.optString("artist"), o.optLong("durationMs"), title, artist, duration).toString()
            "geniusMatch" -> LyricsApi.geniusMatch(o.optString("title"), o.optString("artist"), o.optString("primaryArtist"), title, artist).toString()
            "ttml" -> result(LyricsApi.parseTtml(body, newParser))
            "lrclib" -> result(LyricsApi.parseLrclib(JSONObject(body)))
            "lyricsplus" -> result(LyricsApi.lyricsPlusLines(JSONObject(body)))
            "krc" -> result(LyricsApi.parseKugou(body))
            "netease" -> {
                val source = JSONObject(body)
                val words = if (o.optBoolean("words")) LyricsApi.parseYrc(source.optJSONObject("yrc")?.optString("lyric").orEmpty()) else emptyList()
                val lines = words.ifEmpty { LyricsApi.parseLrc(source.optJSONObject("lrc")?.optString("lyric").orEmpty()).filter { !it.text.contains(" : ") } }
                val all = LyricsExtras.attach(lines, LyricsApi.parseLrc(source.optJSONObject("tlyric")?.optString("lyric").orEmpty()), LyricsApi.parseLrc(source.optJSONObject("romalrc")?.optString("lyric").orEmpty()))
                result(if (all.isEmpty()) null else Lyrics(all, all.any { it.timeMs > 0 }, provider = "NetEase Cloud Music", translationLanguage = if (all.any { it.translation != null }) "zh" else null))
            }
            "genius" -> {
                val lines = LyricsApi.geniusText(body)?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() && !(it.startsWith('[') && it.endsWith(']')) }.orEmpty()
                result(if (lines.isEmpty()) null else Lyrics(lines.map { LyricLine(0, it) }, false, provider = "Genius"))
            }
            else -> throw IllegalArgumentException("unknown lyrics codec: $operation")
        }
    }

    fun encode(lyrics: Lyrics): JSONObject = JSONObject().apply {
        put("synced", lyrics.synced)
        put("provider", lyrics.provider)
        put("language", lyrics.language)
        put("translationLanguage", lyrics.translationLanguage)
        put("uncapped", lyrics.uncapped)
        lyrics.colors?.let { put("colors", JSONArray(listOf(it.background, it.text, it.highlight))) }
        put("lines", JSONArray(lyrics.lines.map { line -> JSONObject().apply {
            put("time", line.timeMs); put("text", line.text)
            line.words?.let { put("words", words(it)) }
            line.backgroundWords?.let { put("backgroundWords", words(it)) }
            put("translation", line.translation); put("romanization", line.romanization)
            put("voice", line.voice); put("background", line.background)
        } }))
    }

    private fun words(words: List<LyricWord>) = JSONArray(words.map { JSONObject().put("time", it.startMs).put("end", it.endMs).put("text", it.text) })
}
