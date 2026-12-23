package code.name.monkey.retromusic.helper

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Language-tolerant (DE/EN) partial and fuzzy matcher for voice search queries.
 * Handles omitted words, punctuation/diacritics, compound word spacing, number words,
 * and common German/English ASR transcription errors.
 */
object FuzzySearchMatcher {

    const val DEFAULT_THRESHOLD = 0.62

    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val apostropheRegex = Regex("['’`´]")
    private val parentheticalRegex = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val nonAlnumRegex = Regex("[^\\p{L}\\p{Nd}]+")
    private val leadingTrackNumRegex = Regex("^\\d{1,3}\\s+")

    private val fillerWords = setOf(
        // German articles, prepositions & voice framing
        "der", "die", "das", "den", "dem", "des",
        "ein", "eine", "einen", "einem", "einer",
        "von", "vom", "und", "mit", "aus", "im", "in", "am", "an",
        "song", "lied", "titel", "track", "musik", "music",
        "album", "playlist", "wiedergabeliste", "kunstler", "kuenstler", "artist", "band", "genre",
        // English articles, prepositions & feature tags
        "the", "a", "of", "by", "from", "and", "with", "feat", "featuring", "ft"
    )

    private val numberWordMap = mapOf(
        "zero" to "0", "null" to "0",
        "one" to "1", "eins" to "1",
        "two" to "2", "zwei" to "2", "zwo" to "2",
        "three" to "3", "drei" to "3",
        "four" to "4", "vier" to "4",
        "five" to "5", "funf" to "5", "fuenf" to "5",
        "six" to "6", "sechs" to "6",
        "seven" to "7", "sieben" to "7",
        "eight" to "8", "acht" to "8",
        "nine" to "9", "neun" to "9",
        "ten" to "10", "zehn" to "10",
        "eleven" to "11", "elf" to "11",
        "twelve" to "12", "zwolf" to "12", "zwoelf" to "12",
        "thirteen" to "13", "dreizehn" to "13",
        "fourteen" to "14", "vierzehn" to "14",
        "fifteen" to "15", "funfzehn" to "15", "fuenfzehn" to "15",
        "sixteen" to "16", "sechzehn" to "16",
        "seventeen" to "17", "siebzehn" to "17",
        "eighteen" to "18", "achtzehn" to "18",
        "nineteen" to "19", "neunzehn" to "19",
        "twenty" to "20", "zwanzig" to "20",
        "sechziger" to "60", "60er" to "60", "60s" to "60",
        "siebziger" to "70", "70er" to "70", "70s" to "70",
        "achtziger" to "80", "80er" to "80", "80s" to "80",
        "neunziger" to "90", "90er" to "90", "90s" to "90",
        "zweitausender" to "2000", "2000er" to "2000", "2000s" to "2000"
    )

    data class PreparedToken(
        val text: String,
        val phonetic: String
    )

    data class PreparedQuery(
        val raw: String,
        val normalized: String,
        val compact: String,
        val phoneticCompact: String,
        val allTokens: List<PreparedToken>,
        val tokens: List<PreparedToken>,
        val strippedNormalized: String,
        val strippedCompact: String,
        val strippedPhoneticCompact: String
    ) {
        val isEmpty: Boolean get() = normalized.isEmpty() || tokens.isEmpty()
    }

    fun prepare(query: String): PreparedQuery {
        val norm = normalize(query)
        val rawTokens = tokenizeNormalized(norm)
        val nonFiller = rawTokens.filterNot { it in fillerWords }
        val effectiveTokens = nonFiller.ifEmpty { rawTokens }
        val strippedNorm = effectiveTokens.joinToString(" ")
        val compact = norm.replace(" ", "")
        val strippedCompact = strippedNorm.replace(" ", "")
        return PreparedQuery(
            raw = query,
            normalized = norm,
            compact = compact,
            phoneticCompact = phoneticKey(compact),
            allTokens = rawTokens.map { PreparedToken(it, phoneticKey(it)) },
            tokens = effectiveTokens.map { PreparedToken(it, phoneticKey(it)) },
            strippedNormalized = strippedNorm,
            strippedCompact = strippedCompact,
            strippedPhoneticCompact = phoneticKey(strippedCompact)
        )
    }

    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        val lowered = text.lowercase(Locale.ROOT)
            .replace("ß", "ss")
            .replace(apostropheRegex, "")
        val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
        val stripped = combiningMarksRegex.replace(decomposed, "")
        val cleaned = nonAlnumRegex.replace(stripped, " ").trim()
        if (cleaned.isEmpty()) return ""
        return cleaned.split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { token -> numberWordMap[token] ?: token }
    }

    fun stripParentheticals(text: String): String {
        val withoutParens = parentheticalRegex.replace(text, " ")
        return leadingTrackNumRegex.replace(withoutParens.trim(), "").trim()
    }

    private fun tokenizeNormalized(normalized: String): List<String> {
        if (normalized.isEmpty()) return emptyList()
        return normalized.split(' ').filter { it.isNotEmpty() }
    }

    /**
     * Produces a German/English phonetic canonical key to absorb cross-language
     * ASR transcription differences (e.g. "Thunderstruck" <-> "Sanderstrack",
     * "Rhapsody" <-> "Rapsodi", "Highway" <-> "Haiwei", "Rammstein" <-> "Ramstain").
     */
    fun phoneticKey(input: String): String {
        if (input.isEmpty()) return ""
        val s = input.lowercase(Locale.ROOT)
            .replace("ß", "s")
            .replace("ae", "e")
            .replace("oe", "o")
            .replace("ue", "u")
            .replace("tsch", "c")
            .replace("sch", "s")
            .replace("sh", "s")
            .replace("igh", "ai")
            .replace("ph", "f")
            .replace("rh", "r")
            .replace("th", "s")
            .replace("wh", "w")
            .replace("gh", "")
            .replace("ck", "k")
            .replace("qu", "kw")
            .replace("ei", "ai")
            .replace("ey", "ai")
            .replace("ay", "ai")
            .replace("ie", "i")
            .replace("ee", "i")
            .replace("ea", "i")
            .replace("oo", "u")
            .replace("ou", "u")
            .replace("tz", "s")
            .replace("ts", "s")

        val sb = StringBuilder(s.length)
        var prev = '\u0000'
        for (ch in s) {
            val mapped = when (ch) {
                'c', 'q' -> 'k'
                'z' -> 's'
                'v' -> 'w'
                'y', 'j' -> 'i'
                else -> ch
            }
            if (mapped != prev) {
                sb.append(mapped)
                prev = mapped
            }
        }
        return sb.toString()
    }

    /**
     * Scores how well [query] matches [candidate] in range 0.0..1.0.
     * Supports exact matches, partial titles (prefix/substring/omitted middle words),
     * compound word splits, and fuzzy/phonetic transcription errors.
     */
    fun scoreTextMatch(query: PreparedQuery, candidate: String): Double {
        if (query.isEmpty || candidate.isBlank()) return 0.0
        val cNorm = normalize(candidate)
        if (cNorm.isEmpty()) return 0.0

        val cCoreRaw = stripParentheticals(candidate)
        val cCore = normalize(cCoreRaw).ifEmpty { cNorm }
        val cCompact = cNorm.replace(" ", "")
        val cCoreCompact = cCore.replace(" ", "")

        // 1. Exact matches (full or core title without "(Remastered ...)")
        if (query.normalized == cNorm ||
            query.normalized == cCore ||
            query.strippedNormalized == cNorm ||
            query.strippedNormalized == cCore
        ) {
            return 1.0
        }

        // 2. Exact spaceless match (e.g. "Atem los" == "Atemlos", "Linkinpark" == "Linkin Park")
        if (query.compact == cCompact ||
            query.compact == cCoreCompact ||
            query.strippedCompact == cCompact ||
            query.strippedCompact == cCoreCompact
        ) {
            return 0.98
        }

        val cPhonCompact = phoneticKey(cCompact)
        val cCorePhonCompact = phoneticKey(cCoreCompact)

        // 3. Exact phonetic whole-string match (e.g. "Haiwei to Hell" == "Highway to Hell")
        if ((query.phoneticCompact.length >= 3 &&
                (query.phoneticCompact == cPhonCompact || query.phoneticCompact == cCorePhonCompact)) ||
            (query.strippedPhoneticCompact.length >= 3 &&
                (query.strippedPhoneticCompact == cPhonCompact || query.strippedPhoneticCompact == cCorePhonCompact))
        ) {
            return 0.95
        }

        var bestScore = 0.0

        // 4. Prefix & substring checks (normalized, spaceless, and phonetic spaceless)
        val qMain = query.strippedNormalized
        val qMainCompact = query.strippedCompact
        val qMainPhonCompact = query.strippedPhoneticCompact

        if (qMain.length >= 2) {
            if (cCore.startsWith(qMain) || cNorm.startsWith(qMain)) {
                val cov = (qMain.length.toDouble() / cCore.length.coerceAtLeast(1)).coerceAtMost(1.0)
                bestScore = max(bestScore, 0.89 + 0.07 * cov)
            } else if (cCore.contains(qMain) || cNorm.contains(qMain)) {
                val cov = (qMain.length.toDouble() / cCore.length.coerceAtLeast(1)).coerceAtMost(1.0)
                bestScore = max(bestScore, 0.83 + 0.08 * cov)
            }
        }

        if (qMainCompact.length >= 3) {
            if (cCoreCompact.startsWith(qMainCompact) || cCompact.startsWith(qMainCompact)) {
                val cov = (qMainCompact.length.toDouble() / cCoreCompact.length.coerceAtLeast(1)).coerceAtMost(1.0)
                bestScore = max(bestScore, 0.87 + 0.07 * cov)
            } else if (cCoreCompact.contains(qMainCompact) || cCompact.contains(qMainCompact)) {
                val cov = (qMainCompact.length.toDouble() / cCoreCompact.length.coerceAtLeast(1)).coerceAtMost(1.0)
                bestScore = max(bestScore, 0.81 + 0.08 * cov)
            }
        }

        if (qMainPhonCompact.length >= 4) {
            if (cCorePhonCompact.startsWith(qMainPhonCompact) || cPhonCompact.startsWith(qMainPhonCompact)) {
                val cov = (qMainPhonCompact.length.toDouble() / cCorePhonCompact.length.coerceAtLeast(1)).coerceAtMost(1.0)
                bestScore = max(bestScore, 0.84 + 0.07 * cov)
            } else if (cCorePhonCompact.contains(qMainPhonCompact) || cPhonCompact.contains(qMainPhonCompact)) {
                val cov = (qMainPhonCompact.length.toDouble() / cCorePhonCompact.length.coerceAtLeast(1)).coerceAtMost(1.0)
                bestScore = max(bestScore, 0.79 + 0.07 * cov)
            }
        }

        // Fast return if already a very strong substring/prefix hit
        if (bestScore >= 0.92) return bestScore

        // 5. Tokenized partial + fuzzy matching (handles skipped words AND mis-transcribed words)
        val cTokensRaw = tokenizeNormalized(cNorm)
        if (cTokensRaw.isNotEmpty()) {
            val cTokens = cTokensRaw.map { PreparedToken(it, phoneticKey(it)) }
            val tokenScore = scoreTokenList(query.tokens, cTokens)
            bestScore = max(bestScore, tokenScore)

            // 6. Compound-word / split-word fuzzy fallback (e.g. "Sander strack" <-> "Thunderstruck",
            //    "Linkenpark" <-> "Linkin Park")
            if (qMainCompact.length >= 4) {
                val qCompactToken = PreparedToken(qMainCompact, qMainPhonCompact)
                // Compare against full core compact
                val fullFuzzy = tokenSimilarity(qCompactToken, PreparedToken(cCoreCompact, cCorePhonCompact))
                if (fullFuzzy >= 0.65) {
                    bestScore = max(bestScore, fullFuzzy * 0.94)
                }
                // Compare against each individual candidate token and adjacent token pairs
                for (i in cTokens.indices) {
                    val simSingle = tokenSimilarity(qCompactToken, cTokens[i])
                    if (simSingle >= 0.68) {
                        val cov = (cTokens[i].text.length.toDouble() / cCompact.length.coerceAtLeast(1)).coerceAtMost(1.0)
                        bestScore = max(bestScore, simSingle * (0.86 + 0.06 * cov))
                    }
                    if (i + 1 < cTokens.size) {
                        val pairText = cTokens[i].text + cTokens[i + 1].text
                        val pairToken = PreparedToken(pairText, phoneticKey(pairText))
                        val simPair = tokenSimilarity(qCompactToken, pairToken)
                        if (simPair >= 0.68) {
                            val cov = (pairText.length.toDouble() / cCompact.length.coerceAtLeast(1)).coerceAtMost(1.0)
                            bestScore = max(bestScore, simPair * (0.88 + 0.06 * cov))
                        }
                    }
                }
            }
        }

        return bestScore.coerceIn(0.0, 1.0)
    }

    /**
     * Scores a song when the user speaks a combined query such as "Bohemian Rapsody Queen"
     * or "Namb von Linken Park" without Gemini splitting title and artist extras.
     */
    fun scoreSongAcrossFields(
        query: PreparedQuery,
        title: String,
        artist: String,
        albumArtist: String?,
        album: String
    ): Double {
        if (query.isEmpty) return 0.0
        val titleScore = scoreTextMatch(query, title)
        if (titleScore >= 0.95) return titleScore

        val qTokens = query.tokens
        if (qTokens.size < 2) {
            return titleScore
        }

        val titleTokens = tokenizeNormalized(normalize(title)).map { PreparedToken(it, phoneticKey(it)) }
        val artistNorm = normalize(artist)
        val albumArtistNorm = normalize(albumArtist.orEmpty())
        val artistTokens = (tokenizeNormalized(artistNorm) + tokenizeNormalized(albumArtistNorm))
            .distinct()
            .map { PreparedToken(it, phoneticKey(it)) }
        val albumTokens = tokenizeNormalized(normalize(album)).map { PreparedToken(it, phoneticKey(it)) }

        var matchedCount = 0
        var totalWeightedSim = 0.0
        var matchedTitle = false
        var matchedArtist = false
        var matchedAlbum = false
        var titleHits = 0

        for (qTok in qTokens) {
            var bestTitleSim = 0.0
            for (cTok in titleTokens) {
                val sim = tokenSimilarity(qTok, cTok)
                if (sim > bestTitleSim) bestTitleSim = sim
            }
            var bestArtistSim = 0.0
            for (cTok in artistTokens) {
                val sim = tokenSimilarity(qTok, cTok)
                if (sim > bestArtistSim) bestArtistSim = sim
            }
            var bestAlbumSim = 0.0
            for (cTok in albumTokens) {
                val sim = tokenSimilarity(qTok, cTok)
                if (sim > bestAlbumSim) bestAlbumSim = sim
            }

            val bestFieldSim = max(bestTitleSim, max(bestArtistSim * 0.96, bestAlbumSim * 0.90))
            if (bestFieldSim > 0.0) {
                matchedCount++
                totalWeightedSim += bestFieldSim
                if (bestTitleSim >= bestArtistSim && bestTitleSim >= bestAlbumSim && bestTitleSim > 0.0) {
                    matchedTitle = true
                    titleHits++
                } else if (bestArtistSim >= bestAlbumSim && bestArtistSim > 0.0) {
                    matchedArtist = true
                } else if (bestAlbumSim > 0.0) {
                    matchedAlbum = true
                }
            }
        }

        // Cross-field song matching must touch the song's title; pure artist/album queries
        // should be handled by artist/album matching instead of picking a random track.
        if (!matchedTitle) return titleScore

        val minRequired = if (qTokens.size == 2) 2 else ceil(qTokens.size * 0.66).toInt()
        if (matchedCount < minRequired) return titleScore

        val avgSim = totalWeightedSim / qTokens.size
        if (avgSim < 0.56) return titleScore

        val crossBonus = when {
            matchedArtist -> 0.06
            matchedAlbum -> 0.04
            else -> 0.0
        }
        val titleCoverage = if (titleTokens.isNotEmpty()) {
            (titleHits.toDouble() / titleTokens.size).coerceAtMost(1.0)
        } else 0.0
        val combinedScore = (avgSim * 0.90 + crossBonus + 0.04 * titleCoverage).coerceAtMost(0.97)
        return max(titleScore, combinedScore)
    }

    private fun scoreTokenList(
        qTokens: List<PreparedToken>,
        cTokens: List<PreparedToken>
    ): Double {
        if (qTokens.isEmpty() || cTokens.isEmpty()) return 0.0

        var matchedCount = 0
        var sumSim = 0.0
        var matchedSumSim = 0.0
        var lastIndex = -1
        var inOrder = true
        val usedCandidateIndices = HashSet<Int>(qTokens.size)

        for (qTok in qTokens) {
            var bestSim = 0.0
            var bestIdx = -1
            for (i in cTokens.indices) {
                val sim = tokenSimilarity(qTok, cTokens[i])
                if (sim > bestSim || (sim == bestSim && sim > 0.0 && i !in usedCandidateIndices && bestIdx in usedCandidateIndices)) {
                    bestSim = sim
                    bestIdx = i
                }
            }
            if (bestSim > 0.0 && bestIdx >= 0) {
                matchedCount++
                sumSim += bestSim
                matchedSumSim += bestSim
                usedCandidateIndices.add(bestIdx)
                if (bestIdx < lastIndex) {
                    inOrder = false
                }
                lastIndex = bestIdx
            }
        }

        if (matchedCount == 0) return 0.0

        val qSize = qTokens.size
        val minRequired = when {
            qSize == 1 -> 1
            qSize == 2 -> 2
            else -> ceil(qSize * 0.66).toInt()
        }

        // Allow 1 of 2 tokens ONLY if one token is an exact/strong hit on a longer word (>=5 chars)
        // and the unmatched token was short (e.g. misheard article/word)
        if (matchedCount < minRequired) {
            if (qSize == 2 && matchedCount == 1 && matchedSumSim >= 0.88 && qTokens.any { it.text.length >= 5 }) {
                val cov = (usedCandidateIndices.size.toDouble() / cTokens.size).coerceAtMost(1.0)
                return (matchedSumSim * 0.70 + 0.04 * cov).coerceAtMost(0.68)
            }
            return 0.0
        }

        val avgAll = sumSim / qSize
        val avgMatched = matchedSumSim / matchedCount
        if (avgAll < 0.55 || avgMatched < 0.62) return 0.0

        val coverage = (usedCandidateIndices.size.toDouble() / cTokens.size).coerceAtMost(1.0)
        val orderBonus = if (inOrder && matchedCount >= 2) 0.03 else 0.0
        val rawScore = avgAll * 0.86 + 0.06 * coverage + orderBonus
        return rawScore.coerceIn(0.0, 0.96)
    }

    fun tokenSimilarity(q: PreparedToken, c: PreparedToken): Double {
        val qt = q.text
        val ct = c.text
        if (qt.isEmpty() || ct.isEmpty()) return 0.0
        if (qt == ct) return 1.0

        // Prefix / partial word match (e.g. "bohem" -> "bohemian", "rhaps" -> "rhapsody")
        if (qt.length >= 3 && ct.startsWith(qt)) {
            return 0.85 + 0.10 * (qt.length.toDouble() / ct.length)
        }
        if (ct.length >= 3 && qt.startsWith(ct) && ct.length.toDouble() / qt.length >= 0.70) {
            return 0.80 + 0.08 * (ct.length.toDouble() / qt.length)
        }
        if (qt.length >= 4 && ct.contains(qt)) {
            return 0.78 + 0.10 * (qt.length.toDouble() / ct.length)
        }

        val qp = q.phonetic
        val cp = c.phonetic
        if (qp.length >= 2 && qp == cp) return 0.93
        if (qp.length >= 3 && cp.startsWith(qp)) {
            return 0.82 + 0.08 * (qp.length.toDouble() / cp.length)
        }
        if (qp.length >= 4 && cp.contains(qp)) {
            return 0.76 + 0.08 * (qp.length.toDouble() / cp.length)
        }

        // For very short tokens (<= 2 chars), require exact or phonetic exact to avoid noise
        val maxLen = max(qt.length, ct.length)
        if (maxLen <= 2) return 0.0

        val rawSim = boundedSimilarity(qt, ct)
        val phonSim = if (qp.length >= 2 && cp.length >= 2) {
            boundedSimilarity(qp, cp) * 0.96
        } else 0.0
        val best = max(rawSim, phonSim)

        val minThreshold = when {
            maxLen <= 3 -> 0.66
            maxLen <= 5 -> 0.60
            else -> 0.58
        }
        return if (best >= minThreshold) best else 0.0
    }

    /**
     * Optimal String Alignment (restricted Damerau-Levenshtein) similarity in 0.0..1.0
     * with O(1) length-difference fast rejection for large libraries.
     */
    private fun boundedSimilarity(a: String, b: String): Double {
        val lenA = a.length
        val lenB = b.length
        val maxLen = max(lenA, lenB)
        if (maxLen == 0) return 1.0

        // Fast reject: if length difference alone exceeds ~45% of maxLen, similarity < 0.55
        val maxEdits = ceil(maxLen * 0.45).toInt().coerceAtLeast(1)
        if (abs(lenA - lenB) > maxEdits) return 0.0

        val dist = damerauLevenshtein(a, b, maxEdits)
        if (dist > maxEdits) return 0.0
        return 1.0 - (dist.toDouble() / maxLen)
    }

    private fun damerauLevenshtein(a: String, b: String, maxEdits: Int): Int {
        val lenA = a.length
        val lenB = b.length
        var prevPrev = IntArray(lenB + 1)
        var prev = IntArray(lenB + 1) { it }
        var curr = IntArray(lenB + 1)

        for (i in 1..lenA) {
            curr[0] = i
            var rowMin = curr[0]
            val ca = a[i - 1]
            for (j in 1..lenB) {
                val cb = b[j - 1]
                val cost = if (ca == cb) 0 else 1
                var v = min(
                    min(prev[j] + 1, curr[j - 1] + 1),
                    prev[j - 1] + cost
                )
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                    v = min(v, prevPrev[j - 2] + 1)
                }
                curr[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > maxEdits) return maxEdits + 1
            val tmp = prevPrev
            prevPrev = prev
            prev = curr
            curr = tmp
        }
        return prev[lenB]
    }
}
