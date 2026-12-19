package com.music.spotui.extensions

import app.myspoti.api.Track
import app.myspoti.extensions.AudioStream
import app.myspoti.extensions.TrackInfo
import app.myspoti.ytmusic.Ytm

/** Session validation precedes even catalog lookup; extensions cannot manufacture this transport. */
internal class YtmSourceResolver(
    private val signedIn: suspend () -> Boolean,
    private val search: suspend (String) -> List<Track>,
) {
    suspend fun resolve(track: TrackInfo): AudioStream? {
        if (track.kind != "track" || track.title.isBlank() || track.artist.isBlank() || !signedIn()) return null
        val nativeId = track.uri.removePrefix("ytmusic:track:").takeIf {
            track.uri.startsWith("ytmusic:track:") && Ytm.isVideoId(it)
        }
        if (nativeId != null) return AudioStream("", emptyMap(), null, track.durationMs,
            providerId = BuiltinAudioSources.YTM, expiresInMs = 10 * 60_000L,
            source = "YouTube Music", recordingId = nativeId, webVideoId = nativeId)
        val candidates = search("${track.title} ${track.artist}")
        val match = YtmAudioMatch.choose(track, candidates) ?: return null
        val videoId = match.uri.takeIf { it.startsWith("ytmusic:track:") }
            ?.removePrefix("ytmusic:track:")?.takeIf(Ytm::isVideoId) ?: return null
        return AudioStream("", emptyMap(), null, match.durationMs, providerId = BuiltinAudioSources.YTM,
            expiresInMs = 10 * 60_000L, source = "YouTube Music", recordingId = videoId, webVideoId = videoId)
    }
}
