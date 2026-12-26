/*
 * Copyright (c) 2020 Hemanth Savarla.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic.helper

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Multi-language partial and fuzzy matcher for voice search queries.
 * Handles omitted words, punctuation/diacritics across Latin, Cyrillic, Greek, Arabic/Persian,
 * Indic, and CJK scripts, compound-word spacing, locale-aware spoken numbers and filler words,
 * and cross-language ASR transcription errors.
 */
object FuzzySearchMatcher {

    const val DEFAULT_THRESHOLD = 0.62

    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val arabicDiacriticsRegex = Regex("[\u064B-\u065F\u0670\u0640]")
    private val apostropheRegex = Regex("['’`´]")
    private val parentheticalRegex = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val nonAlnumRegex = Regex("[^\\p{L}\\p{Nd}]+")
    private val leadingTrackNumRegex = Regex("^\\d{1,3}\\s+")

    data class PreparedToken(
        val text: String,
        val phonetic: String
    )

    data class PreparedQuery(
        val raw: String,
        val rules: VoiceSearchLocales.LocaleRules,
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

    fun prepare(
        query: String,
        rules: VoiceSearchLocales.LocaleRules = VoiceSearchLocales.defaultRules
    ): PreparedQuery {
        val norm = normalize(query, rules)
        val rawTokens = tokenizeNormalized(norm)
        val nonFiller = rawTokens.filterNot { it in rules.fillerWords }
        val effectiveTokens = nonFiller.ifEmpty { rawTokens }
        val strippedNorm = effectiveTokens.joinToString(" ")
        val compact = norm.replace(" ", "")
        val strippedCompact = strippedNorm.replace(" ", "")
        return PreparedQuery(
            raw = query,
            rules = rules,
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

    /**
     * Normalizes text across all supported scripts without applying locale number replacements.
     */
    fun normalizeRaw(text: String): String {
        if (text.isBlank()) return ""
        val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(apostropheRegex, "")
            .replace(arabicDiacriticsRegex, "")
        val scriptFolded = foldScriptCharacters(nfkc)
        val decomposed = Normalizer.normalize(scriptFolded, Normalizer.Form.NFD)
        val stripped = combiningMarksRegex.replace(decomposed, "")
        return nonAlnumRegex.replace(stripped, " ").trim()
    }

    fun normalize(
        text: String,
        rules: VoiceSearchLocales.LocaleRules = VoiceSearchLocales.defaultRules
    ): String {
        val cleaned = normalizeRaw(text)
        if (cleaned.isEmpty()) return ""
        if (rules.numberWords.isEmpty()) return cleaned
        return cleaned.split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { token -> rules.numberWords[token] ?: token }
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
     * Folds script-specific letters that Unicode NFD decomposition does not unify
     * (Latin ligatures/special letters, Cyrillic variants, Arabic/Persian/Kurdish variants,
     * Japanese Katakana -> Hiragana, and non-ASCII Unicode decimal digits).
     */
    private fun foldScriptCharacters(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                // Latin letters that don't decompose in NFD
                'ß' -> sb.append("ss")
                'æ' -> sb.append("ae")
                'œ' -> sb.append("oe")
                'ø' -> sb.append('o')
                'ł' -> sb.append('l')
                'đ' -> sb.append('d')
                'ð' -> sb.append('d')
                'þ' -> sb.append("th")
                'ı' -> sb.append('i')
                // Cyrillic variants (Russian / Ukrainian / Belarusian)
                'ё' -> sb.append('е')
                'й' -> sb.append('и')
                'ї' -> sb.append('і')
                'є' -> sb.append('е')
                'ґ' -> sb.append('г')
                'ў' -> sb.append('у')
                // Arabic / Persian / Sorani Kurdish variants
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ة' -> sb.append('ه')
                'ى', 'ی', 'ئ' -> sb.append('ي')
                'ک' -> sb.append('ك')
                'ؤ' -> sb.append('و')
                else -> {
                    when {
                        // Japanese Katakana -> Hiragana
                        ch in '\u30A1'..'\u30F6' -> sb.append((ch.code - 0x60).toChar())
                        // Convert any Unicode decimal digit (Arabic-Indic, Devanagari, Thai, Burmese, etc.) to ASCII
                        ch > '\u007F' && Character.isDigit(ch) -> {
                            val d = Character.digit(ch, 10)
                            if (d in 0..9) sb.append(('0'.code + d).toChar()) else sb.append(ch)
                        }
                        else -> sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    /**
     * Produces a phonetic canonical key for Latin tokens (absorbing cross-language ASR differences
     * such as "Thunderstruck" <-> "Sanderstrack", "Rhapsody" <-> "Rapsodi", "Highway" <-> "Haiwei",
     * "Rammstein" <-> "Ramstain") and collapses duplicate characters for all scripts.
     */
    fun phoneticKey(input: String): String {
        if (input.isEmpty()) return ""
        val hasLatin = input.any { it in 'a'..'z' }
        val transformed = if (hasLatin) {
            input.lowercase(Locale.ROOT)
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
        } else {
            input
        }

        val sb = StringBuilder(transformed.length)
        var prev = '\u0000'
        for (ch in transformed) {
            val mapped = if (hasLatin) {
                when (ch) {
                    'c', 'q' -> 'k'
                    'z' -> 's'
                    'v' -> 'w'
                    'y', 'j' -> 'i'
                    else -> ch
                }
            } else {
                ch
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
        val cNorm = normalize(candidate, query.rules)
        if (cNorm.isEmpty()) return 0.0

        val cCoreRaw = stripParentheticals(candidate)
        val cCore = normalize(cCoreRaw, query.rules).ifEmpty { cNorm }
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

        val minCompactLen = if (qMainCompact.any { it > '\u024F' }) 2 else 3
        if (qMainCompact.length >= minCompactLen) {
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
                val fullFuzzy = tokenSimilarity(qCompactToken, PreparedToken(cCoreCompact, cCorePhonCompact))
                if (fullFuzzy >= 0.65) {
                    bestScore = max(bestScore, fullFuzzy * 0.94)
                }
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

        val rules = query.rules
        val titleTokens = tokenizeNormalized(normalize(title, rules)).map { PreparedToken(it, phoneticKey(it)) }
        val artistNorm = normalize(artist, rules)
        val albumArtistNorm = normalize(albumArtist.orEmpty(), rules)
        val artistTokens = (tokenizeNormalized(artistNorm) + tokenizeNormalized(albumArtistNorm))
            .distinct()
            .map { PreparedToken(it, phoneticKey(it)) }
        val albumTokens = tokenizeNormalized(normalize(album, rules)).map { PreparedToken(it, phoneticKey(it)) }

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

        val minPrefixLen = if (qt.any { it > '\u024F' }) 2 else 3
        if (qt.length >= minPrefixLen && ct.startsWith(qt)) {
            return 0.85 + 0.10 * (qt.length.toDouble() / ct.length)
        }
        if (ct.length >= minPrefixLen && qt.startsWith(ct) && ct.length.toDouble() / qt.length >= 0.70) {
            return 0.80 + 0.08 * (ct.length.toDouble() / qt.length)
        }
        val minContainsLen = if (qt.any { it > '\u024F' }) 2 else 4
        if (qt.length >= minContainsLen && ct.contains(qt)) {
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
