package com.music.spotui.audiobook

import java.text.Normalizer
import kotlin.math.max

/**
 * Normalizes and scores title/author matches between catalog audiobooks
 * and public-domain sources such as LibriVox.
 */
object AudiobookMatch {
    private val noiseSuffix = Regex(
        """\s*[\(\[](?:unabridged|abridged|audiobook|version\s*\d+|dramatic reading|solo reading)[\)\]]\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val nonAlnum = Regex("""[^a-z0-9\s]+""")
    private val multiSpace = Regex("""\s+""")

    fun normalize(raw: String): String {
        val stripped = noiseSuffix.replace(raw, "")
        val ascii = Normalizer.normalize(stripped, Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .lowercase()
        val cleaned = nonAlnum.replace(ascii, " ")
        return multiSpace.replace(cleaned, " ").trim()
    }

    fun tokenJaccard(a: String, b: String): Double {
        val sa = normalize(a).split(' ').filter { it.length > 1 }.toSet()
        val sb = normalize(b).split(' ').filter { it.length > 1 }.toSet()
        if (sa.isEmpty() || sb.isEmpty()) return 0.0
        val inter = sa.intersect(sb).size.toDouble()
        val union = sa.union(sb).size.toDouble()
        return inter / union
    }

    fun score(
        queryTitle: String,
        queryAuthor: String?,
        candidateTitle: String,
        candidateAuthors: List<String>,
    ): Double {
        val nt = normalize(queryTitle)
        val ct = normalize(candidateTitle)
        val titleScore = when {
            nt.isBlank() || ct.isBlank() -> 0.0
            nt == ct -> 1.0
            ct.startsWith(nt) || nt.startsWith(ct) -> 0.85
            else -> tokenJaccard(nt, ct)
        }
        if (queryAuthor.isNullOrBlank() || candidateAuthors.isEmpty()) {
            return titleScore
        }
        val authorScore = candidateAuthors.maxOfOrNull { author ->
            max(tokenJaccard(queryAuthor, author), if (normalize(author).contains(normalize(queryAuthor))) 0.9 else 0.0)
        } ?: 0.0
        return titleScore * 0.7 + authorScore * 0.3
    }

    fun isStrongMatch(score: Double): Boolean = score >= 0.78
}
