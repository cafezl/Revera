package com.music.spotui.ui.screens

import app.myspoti.engine.R
import com.music.spotui.data.local.LibraryChip

/** Every chip of the library row with its label, before the ones the account does not support are dropped. */
internal val ALL_LIBRARY_CHIPS = listOf(
    LibraryChip.PLAYLISTS to R.string.library_chip_playlists,
    LibraryChip.BY_ME to R.string.library_chip_by_me,
    LibraryChip.ARTISTS to R.string.library_chip_artists,
    LibraryChip.ALBUMS to R.string.library_chip_albums,
    LibraryChip.PODCASTS to R.string.library_chip_podcasts,
    LibraryChip.SONGS to R.string.library_chip_songs,
)
