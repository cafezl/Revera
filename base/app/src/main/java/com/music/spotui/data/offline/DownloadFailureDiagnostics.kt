package com.music.spotui.data.offline

import java.util.Locale

/**
 * Pure diagnostic mapping and source-switching helpers for failed or unavailable downloads.
 * Turns raw provider/transport errors into concise user-readable reasons and picks alternate
 * download sources for one-tap retry.
 */
object DownloadFailureDiagnostics {
    private val HTTP_CODE_RE = Regex("""\bHTTP\s+(\d{3})\b""", RegexOption.IGNORE_CASE)

    /**
     * Produces a short, user-facing failure reason from a download error, prefixing tried
     * download-source extension names when available.
     */
    fun describeFailure(
        rawMessage: String?,
        triedSources: List<TriedDownloadSource> = emptyList(),
        requiredQuality: String? = null,
        notAnsweringSources: List<String> = emptyList(),
        isUnavailable: Boolean = false,
    ): String {
        val sourceNames = buildSourceLabel(triedSources, notAnsweringSources)
        val detail = classifyDetail(rawMessage, requiredQuality, isUnavailable, sourceNames)
        if (sourceNames.isBlank()) return detail
        if (detail.contains(sourceNames, ignoreCase = true)) return detail
        return "$sourceNames · $detail"
    }

    /**
     * Picks a different enabled `download-source` extension to retry with.
     *
     * Prefers an enabled source that was not tried in the failed attempt. When every enabled
     * source was already asked (e.g. a broadcast round), rotates past [lastUsedSourceId] or the
     * first tried source so a second installed source can be pinned directly. Returns null when
     * fewer than two enabled download sources exist.
     */
    fun pickAlternateSource(
        enabledSources: List<TriedDownloadSource>,
        triedSources: List<TriedDownloadSource>,
        lastUsedSourceId: String? = null,
    ): TriedDownloadSource? {
        val unique = enabledSources.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (unique.size < 2) return null

        val triedIds = buildSet {
            triedSources.forEach { if (it.id.isNotBlank()) add(it.id) }
            if (!lastUsedSourceId.isNullOrBlank()) add(lastUsedSourceId)
        }
        unique.firstOrNull { it.id !in triedIds }?.let { return it }

        val pivotId = lastUsedSourceId?.takeIf { it.isNotBlank() }
            ?: triedSources.firstOrNull { it.id.isNotBlank() }?.id
            ?: return unique.firstOrNull()
        val idx = unique.indexOfFirst { it.id == pivotId }
        if (idx < 0) return unique.first()
        return unique[(idx + 1) % unique.size]
    }

    /** Picks the most relevant installed extension id whose logs explain a download failure. */
    fun primaryLogSourceId(
        triedSources: List<TriedDownloadSource>,
        lastUsedSourceId: String?,
        enabledSources: List<TriedDownloadSource>,
    ): String? {
        val installedIds = enabledSources.mapTo(HashSet()) { it.id }
        val candidates = buildList {
            if (!lastUsedSourceId.isNullOrBlank()) add(lastUsedSourceId)
            triedSources.asReversed().forEach { if (it.id.isNotBlank()) add(it.id) }
            enabledSources.forEach { if (it.id.isNotBlank()) add(it.id) }
        }
        return candidates.firstOrNull { it in installedIds } ?: candidates.firstOrNull()
    }

    /** Returns track ids that currently stand in a retryable failure or unavailable state. */
    fun retryableTrackIds(
        requestedIds: Collection<String>,
        statusOf: (String) -> OfflineStatus?,
    ): List<String> = requestedIds.filter { id ->
        val s = statusOf(id)
        s is OfflineStatus.Failed || s is OfflineStatus.Unavailable
    }

    /** Converts a queued/failed download request back into a [SongsModel] for [OfflineDownloader.redownload]. */
    fun requestToSong(r: OfflineDownloader.Request): com.music.spotui.data.entity.SongsModel =
        com.music.spotui.data.entity.SongsModel(
            id = "track:${r.trackId}".hashCode() and 0x7fffffff,
            title = r.title,
            album = r.album,
            singer = r.artist,
            coverUri = r.coverUrl,
            url = OfflineSongKey.ytmUri(r.trackId)?.let { "catalog:$it" } ?: "spotify:track:${r.trackId}",
            spotifyTrackId = if (OfflineSongKey.ytmUri(r.trackId) != null) "" else r.trackId,
            durationMs = r.durationMs.toInt(),
            albumId = r.albumId,
        )

    /** Builds [TriedDownloadSource] entries from parallel extension ids and display names. */
    fun triedSourcesOf(ids: List<String>, names: List<String>): List<TriedDownloadSource> =
        ids.mapIndexed { i, id -> TriedDownloadSource(id, names.getOrElse(i) { id }) }

    private fun buildSourceLabel(
        triedSources: List<TriedDownloadSource>,
        notAnsweringSources: List<String>,
    ): String {
        val names = (triedSources.map { it.name.ifBlank { it.id } } + notAnsweringSources)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return when {
            names.isEmpty() -> ""
            names.size <= 2 -> names.joinToString(", ")
            else -> "${names[0]}, ${names[1]} +${names.size - 2}"
        }
    }

    private fun classifyDetail(
        rawMessage: String?,
        requiredQuality: String?,
        isUnavailable: Boolean,
        sourceNames: String,
    ): String {
        if (!requiredQuality.isNullOrBlank()) {
            return when (requiredQuality.uppercase(Locale.ROOT)) {
                "HI_RES" -> "No Hi-Res FLAC available"
                "CD" -> "No CD FLAC available"
                "SMALL" -> "Requested quality unavailable"
                else -> "Required quality ($requiredQuality) unavailable"
            }
        }
        val msg = rawMessage?.trim().orEmpty()
        val lower = msg.lowercase(Locale.ROOT)

        HTTP_CODE_RE.find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { code ->
            return when (code) {
                429 -> "Rate limited (HTTP 429)"
                401, 403 -> "Access denied (HTTP $code)"
                404, 410 -> "File not found (HTTP $code)"
                in 500..599 -> "Server error (HTTP $code)"
                else -> "HTTP $code"
            }
        }

        return when {
            "timeout" in lower || "timed out" in lower -> "Timed out"
            "rate-limit" in lower || "rate_limit" in lower || "rate limit" in lower -> "Rate limited"
            "set aside" in lower -> "Temporarily rate-limited"
            "sign-in" in lower || "sign_in" in lower || "sign in" in lower -> "Sign-in required"
            "server-down" in lower || "server down" in lower || "inactive" in lower -> "Provider unavailable"
            "still starting" in lower -> "Extension still starting"
            "enospc" in lower || "no space" in lower || "could not create document" in lower ||
                "could not move" in lower || "storage" in lower -> "Storage write failed"
            "preview" in lower -> "Preview only (wrong length)"
            "another version" in lower -> "Wrong track length"
            "not send a flac" in lower -> "Source did not return FLAC"
            "not send an audio" in lower || "could not be read" in lower -> "Invalid audio file"
            "unknownhost" in lower || "connect" in lower || "socket" in lower || "network" in lower -> "Network error"
            isUnavailable && sourceNames.isNotBlank() -> "Not found on $sourceNames"
            isUnavailable -> "No matching recording found"
            msg.isNotBlank() -> cleanSnippet(msg)
            else -> "Download failed"
        }
    }

    private fun cleanSnippet(raw: String): String {
        val cleaned = raw
            .replace(Regex("""\b\w+://\S+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (cleaned.length > 72) cleaned.take(69).trimEnd() + "…" else cleaned
    }
}
