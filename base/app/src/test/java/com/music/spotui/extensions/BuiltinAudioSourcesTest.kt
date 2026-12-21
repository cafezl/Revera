package com.music.spotui.extensions

import org.junit.Assert.*
import org.junit.Test

class BuiltinAudioSourcesTest {
    private val ytm = BuiltinAudioSources.YTM

    @Test fun pickerKeepsBundledYtmVisibleWhenDisabledOrSignedOut() {
        assertEquals(listOf(ACCOUNT_SOURCE, ytm), BuiltinAudioSources.pickerIds(listOf(ACCOUNT_SOURCE)))
        assertEquals(listOf(ytm), BuiltinAudioSources.pickerIds(emptyList()))
        assertEquals(listOf("qobuz", ytm, ACCOUNT_SOURCE), BuiltinAudioSources.pickerIds(listOf("qobuz", ytm, ACCOUNT_SOURCE)))
    }

    @Test fun rankKeepsExtensionRacingOnEachSideOfYtm() {
        assertEquals(listOf(listOf("a", "b"), listOf(ytm), listOf("c")),
            BuiltinAudioSources.groups(listOf("a", "b", ytm, "c", ACCOUNT_SOURCE, "ignored")))
    }
    @Test fun spotifyFirstDoesNotAskYtmOrExtensions() {
        assertTrue(BuiltinAudioSources.groups(listOf(ACCOUNT_SOURCE, ytm, "a")).isEmpty())
    }
    @Test fun temporaryYtmOverrideCrossesSpotifyBoundaryAndResets() {
        val saved = listOf(ACCOUNT_SOURCE, "a", ytm)
        val picked = SessionSource.pick(ytm, saved) { it == ytm }
        assertEquals(listOf(listOf(ytm)), BuiltinAudioSources.groups(SessionSource.choices(saved, picked) { it == ytm }))
        assertTrue(BuiltinAudioSources.groups(SessionSource.effective(saved, null)).isEmpty())
        assertNull(SessionSource.valid(picked, saved) { false })
    }
    @Test fun registryPersistsBuiltinRankAlongsideExtensions() {
        val registry = Registry()
        val moved = registry.move("audio-source", listOf("a", ytm, ACCOUNT_SOURCE), ytm, -1)
        assertEquals(listOf(ytm, "a", ACCOUNT_SOURCE), moved.bySourceOrder("audio-source", "audio", listOf("a", ytm, ACCOUNT_SOURCE)) { it })
    }

    @Test fun playerRoleFollowsPrimaryAccountProvider() {
        assertEquals(BuiltinAudioSources.PlayerRole.PRIMARY, BuiltinAudioSources.playerRole(ACCOUNT_SOURCE, "spotify"))
        assertEquals(BuiltinAudioSources.PlayerRole.SECONDARY, BuiltinAudioSources.playerRole(ytm, "spotify"))

        assertEquals(BuiltinAudioSources.PlayerRole.PRIMARY, BuiltinAudioSources.playerRole(ytm, "ytmusic"))
        assertEquals(BuiltinAudioSources.PlayerRole.SECONDARY, BuiltinAudioSources.playerRole(ACCOUNT_SOURCE, "ytmusic"))

        assertEquals(BuiltinAudioSources.PlayerRole.SECONDARY, BuiltinAudioSources.playerRole(ACCOUNT_SOURCE, "none"))
        assertEquals(BuiltinAudioSources.PlayerRole.SECONDARY, BuiltinAudioSources.playerRole(ytm, "none"))
        assertEquals(BuiltinAudioSources.PlayerRole.NONE, BuiltinAudioSources.playerRole("ext.a", "ytmusic"))

        assertEquals(
            listOf(ytm, ACCOUNT_SOURCE, "ext.a"),
            BuiltinAudioSources.pickerOrder(listOf("ext.a", ACCOUNT_SOURCE, ytm), "ytmusic"),
        )
        assertEquals(
            listOf(ACCOUNT_SOURCE, ytm, "ext.a"),
            BuiltinAudioSources.pickerOrder(listOf("ext.a", ytm, ACCOUNT_SOURCE), "spotify"),
        )
    }
}
