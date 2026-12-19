package com.music.spotui.extensions

import app.myspoti.api.ArtistRef
import app.myspoti.api.Track
import app.myspoti.extensions.AudioStream
import app.myspoti.extensions.TrackInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class YtmSourceResolverTest {
    private val wanted = TrackInfo("original", "spotify:track:original", "Hello", "Adele", listOf("Adele"), "25", 295_000)
    private val match = Track("ytmusic:track:abcdefghijk", "Hello", 296_000, listOf(ArtistRef("", "Adele")), null)

    @Test fun requiresLoginBeforeSearchingOrReturningAudio() = runBlocking {
        var searched = false
        val resolver = YtmSourceResolver(signedIn = { false }, search = { searched = true; listOf(match) })
        assertNull(resolver.resolve(wanted))
        assertFalse(searched)
    }
    @Test fun signedInMatchUsesWebPlayerAndKeepsSpotifyIdentity() = runBlocking {
        val answer = YtmSourceResolver({ true }, { listOf(match) }).resolve(wanted)!!
        assertEquals("abcdefghijk", answer.webVideoId)
        assertEquals(BuiltinAudioSources.YTM, answer.providerId)
        assertEquals("", answer.url)
        assertEquals("spotify:track:original", wanted.uri)
        assertTrue(LosslessStreamingPolicy.allows(answer, wifiOnly = true, wifi = false))
    }
    @Test fun nativeYtmIdentityDoesNotSearchOrSubstituteAnotherRecording() = runBlocking {
        val native = wanted.copy(uri = "ytmusic:track:abcdefghijk")
        val answer = YtmSourceResolver({ true }, { error("native recordings must not be searched") }).resolve(native)!!
        assertEquals("abcdefghijk", answer.webVideoId)
        assertNull(YtmSourceResolver({ false }, { error("signed out") }).resolve(native))
    }

    @Test fun expiredSessionCannotReuseSearchResult() = runBlocking {
        var signedIn = true
        val resolver = YtmSourceResolver({ signedIn }, { listOf(match) })
        assertNotNull(resolver.resolve(wanted))
        signedIn = false
        assertNull(resolver.resolve(wanted))
    }
    @Test fun doesNotSubstituteWrongVersionOrAcceptNonYtmId() = runBlocking {
        assertNull(YtmSourceResolver({ true }, { listOf(match.copy(name = "Hello (Live)")) }).resolve(wanted))
        assertNull(YtmSourceResolver({ true }, { listOf(match.copy(uri = "spotify:track:abcdefghijk")) }).resolve(wanted))
    }
    @Test fun episodesAreNotSentToYtm() = runBlocking {
        val resolver = YtmSourceResolver({ error("must not touch session") }, { error("must not search") })
        assertNull(resolver.resolve(wanted.copy(kind = "episode")))
    }
    @Test(expected = CancellationException::class) fun cancellationDoesNotStartFallbackFromResolver() = runBlocking<Unit> {
        YtmSourceResolver({ true }, { throw CancellationException("new pick") }).resolve(wanted)
    }
    @Test fun extensionJsonCannotSelectInternalWebTransport() {
        val parsed = AudioStream.parse("""{"url":"https://example.com/audio.mp3","webVideoId":"abcdefghijk"}""")!!
        assertNull(parsed.webVideoId)
    }
}
