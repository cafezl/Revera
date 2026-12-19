package com.music.spotui.audiobook

import okhttp3.OkHttpClient

/**
 * Facade for resolving free public-domain audiobooks matching a catalog title/author.
 */
class FreeAudiobooks(
    private val libriVox: LibriVox = LibriVox(OkHttpClient()),
) {
    data class Chapter(
        val id: String,
        val title: String,
        val streamUrl: String,
        val durationSeconds: Long,
    )

    data class MatchedBook(
        val source: String,
        val id: String,
        val title: String,
        val authors: List<String>,
        val language: String,
        val pageUrl: String,
        val matchScore: Double,
        val chapters: List<Chapter>,
    )

    suspend fun findBestMatch(title: String, author: String? = null): MatchedBook? {
        val candidates = runCatching { libriVox.searchByTitle(title, limit = 10) }
            .getOrDefault(emptyList())
        var best: Pair<LibriVox.Book, Double>? = null

        for (book in candidates) {
            if (book.sections.isEmpty()) continue
            val authorNames = book.authors.map { it.fullName() }.filter { it.isNotBlank() }
            val s = AudiobookMatch.score(title, author, book.title, authorNames)
            if (best == null || s > best.second) {
                best = book to s
            }
        }

        val (book, score) = best ?: return null
        if (!AudiobookMatch.isStrongMatch(score)) return null

        val chapters = book.sections
            .filter { it.listenUrl.startsWith("https://") || it.listenUrl.startsWith("http://") }
            .map { sec ->
                Chapter(
                    id = sec.id.ifBlank { sec.sectionNumber },
                    title = sec.title.ifBlank { "Chapter ${sec.sectionNumber}" },
                    streamUrl = sec.listenUrl,
                    durationSeconds = sec.durationSeconds(),
                )
            }
        if (chapters.isEmpty()) return null

        return MatchedBook(
            source = "librivox",
            id = book.id,
            title = book.title,
            authors = book.authors.map { it.fullName() }.filter { it.isNotBlank() },
            language = book.language,
            pageUrl = book.urlLibriVox,
            matchScore = score,
            chapters = chapters,
        )
    }
}
