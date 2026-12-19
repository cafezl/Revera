package com.music.spotui.extensions

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Startup must not consume the recording lookup's budget or count as a catalogue failure. */
internal suspend fun <T : Any> spotifySourceLookup(
    ready: StateFlow<Boolean>,
    start: () -> Unit,
    lookup: suspend () -> T?,
    startupMs: Long = 45_000,
    lookupMs: Long = 20_000,
): T? {
    start()
    if (withTimeoutOrNull(startupMs) { ready.first { it } } != true) return null
    return withTimeoutOrNull(lookupMs) { lookup() }
}
