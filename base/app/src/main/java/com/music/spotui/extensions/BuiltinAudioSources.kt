package com.music.spotui.extensions

    /** Reserved ids live outside the extension registry; source order and session overrides include them. */
object BuiltinAudioSources {
    const val YTM = "revera:ytmusic"
    enum class PlayerRole { PRIMARY, SECONDARY, NONE }

    fun name(id: String?): String? = if (id == YTM) "YouTube Music" else null

    fun playerRole(id: String, primaryAccountId: String): PlayerRole = when (id) {
        ACCOUNT_SOURCE -> if (primaryAccountId == app.myspoti.api.account.AccountProviders.SPOTIFY) PlayerRole.PRIMARY else PlayerRole.SECONDARY
        YTM -> if (primaryAccountId == app.myspoti.api.account.AccountProviders.YTMUSIC) PlayerRole.PRIMARY else PlayerRole.SECONDARY
        else -> PlayerRole.NONE
    }

    /** Puts the primary account's built-in player first, then the secondary built-in player, then extensions in order. */
    fun pickerOrder(ids: List<String>, primaryAccountId: String): List<String> = ids.sortedBy {
        when (playerRole(it, primaryAccountId)) {
            PlayerRole.PRIMARY -> 0
            PlayerRole.SECONDARY -> 1
            PlayerRole.NONE -> 2
        }
    }

    /** A bundled source remains discoverable when disabled or signed out. Picking it enables it. */
    fun pickerIds(available: List<String>): List<String> = (available + YTM).distinct()

    /** Spotify terminates local routing; a source below it is deliberately not asked. */
    fun beforeAccount(order: List<String>): List<String> = order.takeWhile { it != ACCOUNT_SOURCE }

    /** Keep extension racing within contiguous groups, while respecting the built-in source's rank. */
    fun groups(order: List<String>): List<List<String>> {
        val result = mutableListOf<List<String>>()
        var extensions = mutableListOf<String>()
        for (id in beforeAccount(order)) {
            if (id == YTM) {
                if (extensions.isNotEmpty()) result += extensions.toList()
                extensions = mutableListOf()
                result += listOf(YTM)
            } else extensions += id
        }
        if (extensions.isNotEmpty()) result += extensions
        return result
    }
}
