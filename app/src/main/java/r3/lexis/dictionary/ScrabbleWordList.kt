package r3.lexis.dictionary

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Arrays
import java.util.Locale
import kotlin.random.Random

/**
 * Authoritative Scrabble word list loaded from `words.txt` (sorted uppercase).
 *
 * Using a compact sorted Array<String> + binary search avoids the heap overhead of a 280k HashSet
 * while supporting instant validity checks, prefix browsing, wildcard/substring fallback (even
 * before `dict.search` finishes loading), random word selection, and tile scoring.
 */
class ScrabbleWordList private constructor(private val words: Array<String>) {

    val size: Int get() = words.size

    fun wordAt(id: Int): String = words[id].lowercase(Locale.ROOT)

    /**
     * Returns the contiguous index range [start, endExclusive) of all Scrabble words
     * starting with [prefix]. O(log N) with zero allocations.
     */
    fun prefixRange(prefix: String): IntRange {
        val upper = toScrabbleKey(prefix) ?: return IntRange.EMPTY
        val rawIdx = Arrays.binarySearch(words, upper)
        val start = if (rawIdx >= 0) rawIdx else -rawIdx - 1
        if (start >= words.size || !words[start].startsWith(upper)) return IntRange.EMPTY
        var lo = start
        var hi = words.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (words[mid].startsWith(upper)) lo = mid + 1 else hi = mid
        }
        return start until lo
    }

    data class PagedHits(
        val hits: List<SearchHit>,
        val nextIndex: Int,
        val hasMore: Boolean
    )

    fun substringSearchPaged(sub: String, startIndex: Int = 0, limit: Int = 150): PagedHits {
        val upper = toScrabbleKey(sub) ?: return PagedHits(emptyList(), words.size, false)
        if (startIndex >= words.size) return PagedHits(emptyList(), words.size, false)
        val out = ArrayList<SearchHit>(minOf(limit, 64))
        var i = startIndex.coerceAtLeast(0)
        while (i < words.size) {
            val w = words[i]
            val pos = w.indexOf(upper)
            if (pos >= 0) {
                val score = when {
                    w == upper -> 1000
                    pos == 0 -> 850 - minOf(200, w.length - upper.length)
                    else -> 600 - minOf(200, pos * 3 + (w.length - upper.length))
                }
                out.add(SearchHit(w.lowercase(Locale.ROOT), isScrabble = true, score = score, matchKind = "substring"))
                if (out.size >= limit) {
                    return PagedHits(out, i + 1, hasMore = i + 1 < words.size)
                }
            }
            i++
        }
        return PagedHits(out, words.size, hasMore = false)
    }

    fun wildcardSearchPaged(pattern: String, startIndex: Int = 0, limit: Int = 150): PagedHits {
        val upperPat = pattern.trim().uppercase(Locale.ROOT)
        if (upperPat.isEmpty()) return PagedHits(emptyList(), words.size, false)
        val rxStr = buildString {
            append('^')
            for (ch in upperPat) {
                when (ch) {
                    '*' -> append(".*")
                    '?' -> append('.')
                    else -> append(Regex.escape(ch.toString()))
                }
            }
            append('$')
        }
        val rx = Regex(rxStr)
        val firstWild = upperPat.indexOfFirst { it == '*' || it == '?' }
        val literalPrefix = if (firstWild > 0) upperPat.substring(0, firstWild) else ""
        val usePrefixBound = literalPrefix.isNotEmpty() && literalPrefix.all { it in 'A'..'Z' }
        val initialStart = if (usePrefixBound) {
            val raw = Arrays.binarySearch(words, literalPrefix)
            if (raw >= 0) raw else -raw - 1
        } else {
            0
        }
        var i = maxOf(startIndex, initialStart)
        val out = ArrayList<SearchHit>(minOf(limit, 64))
        while (i < words.size) {
            val w = words[i]
            if (usePrefixBound && !w.startsWith(literalPrefix)) {
                return PagedHits(out, words.size, hasMore = false)
            }
            if (rx.matches(w)) {
                out.add(SearchHit(w.lowercase(Locale.ROOT), isScrabble = true, score = 800 - minOf(200, w.length), matchKind = "wildcard"))
                if (out.size >= limit) {
                    val more = i + 1 < words.size && (!usePrefixBound || words[i + 1].startsWith(literalPrefix))
                    return PagedHits(out, i + 1, hasMore = more)
                }
            }
            i++
        }
        return PagedHits(out, words.size, hasMore = false)
    }

    fun contains(word: String): Boolean {
        val upper = toScrabbleKey(word) ?: return false
        return Arrays.binarySearch(words, upper) >= 0
    }

    fun prefixSearch(prefix: String, limit: Int = 80): List<SearchHit> {
        val upper = toScrabbleKey(prefix) ?: return emptyList()
        val rawIdx = Arrays.binarySearch(words, upper)
        var idx = if (rawIdx >= 0) rawIdx else -rawIdx - 1
        val out = ArrayList<SearchHit>(minOf(limit, 64))
        while (idx < words.size && out.size < limit) {
            val w = words[idx]
            if (!w.startsWith(upper)) break
            val score = if (w == upper) 1000 else maxOf(100, 900 - (w.length - upper.length) * 5)
            out.add(SearchHit(w.lowercase(Locale.ROOT), isScrabble = true, score = score, matchKind = "prefix"))
            idx++
        }
        return out
    }

    fun substringSearch(sub: String, limit: Int = 80): List<SearchHit> {
        val upper = toScrabbleKey(sub) ?: return emptyList()
        val out = ArrayList<SearchHit>(minOf(limit, 64))
        for (w in words) {
            val pos = w.indexOf(upper)
            if (pos >= 0) {
                val score = when {
                    w == upper -> 1000
                    pos == 0 -> 850 - minOf(200, w.length - upper.length)
                    else -> 600 - minOf(200, pos * 3 + (w.length - upper.length))
                }
                out.add(SearchHit(w.lowercase(Locale.ROOT), isScrabble = true, score = score, matchKind = "substring"))
                if (out.size >= limit * 4) break
            }
        }
        out.sortWith(compareByDescending<SearchHit> { it.score }.thenBy { it.word.length }.thenBy { it.word })
        return if (out.size > limit) out.subList(0, limit) else out
    }

    fun wildcardSearch(pattern: String, limit: Int = 80): List<SearchHit> {
        val upperPat = pattern.trim().uppercase(Locale.ROOT)
        if (upperPat.isEmpty()) return emptyList()
        val rxStr = buildString {
            append('^')
            for (ch in upperPat) {
                when (ch) {
                    '*' -> append(".*")
                    '?' -> append('.')
                    else -> append(Regex.escape(ch.toString()))
                }
            }
            append('$')
        }
        val rx = Regex(rxStr)
        val firstWild = upperPat.indexOfFirst { it == '*' || it == '?' }
        val literalPrefix = if (firstWild > 0) upperPat.substring(0, firstWild) else ""
        val startIdx = if (literalPrefix.isNotEmpty() && literalPrefix.all { it in 'A'..'Z' }) {
            val raw = Arrays.binarySearch(words, literalPrefix)
            if (raw >= 0) raw else -raw - 1
        } else {
            0
        }
        val out = ArrayList<SearchHit>(minOf(limit, 64))
        for (i in startIdx until words.size) {
            val w = words[i]
            if (literalPrefix.isNotEmpty() && !w.startsWith(literalPrefix)) break
            if (rx.matches(w)) {
                out.add(SearchHit(w.lowercase(Locale.ROOT), isScrabble = true, score = 800 - minOf(200, w.length), matchKind = "wildcard"))
                if (out.size >= limit) break
            }
        }
        return out
    }

    fun randomWord(random: Random = Random.Default): String {
        return words[random.nextInt(words.size)].lowercase(Locale.ROOT)
    }

    companion object {
        private val LETTER_SCORES = intArrayOf(
            // A  B  C  D  E  F  G  H  I  J  K  L  M  N  O  P  Q   R  S  T  U  V  W  X  Y  Z
            1, 3, 3, 2, 1, 4, 2, 4, 1, 8, 5, 1, 3, 1, 1, 3, 10, 1, 1, 1, 1, 4, 4, 8, 4, 10
        )

        fun load(inputStream: InputStream): ScrabbleWordList {
            val list = ArrayList<String>(285_000)
            BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8), 64 * 1024).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        list.add(trimmed.uppercase(Locale.ROOT))
                    }
                    line = reader.readLine()
                }
            }
            val arr = list.toTypedArray()
            var sorted = true
            for (i in 1 until arr.size) {
                if (arr[i] < arr[i - 1]) {
                    sorted = false
                    break
                }
            }
            if (!sorted) Arrays.sort(arr)
            return ScrabbleWordList(arr)
        }

        /** Standard English Scrabble tile score. Returns null if the string contains non A–Z characters. */
        fun tileScore(word: String): Int? {
            val trimmed = word.trim()
            if (trimmed.isEmpty()) return null
            var total = 0
            for (ch in trimmed) {
                val c = ch.uppercaseChar()
                if (c !in 'A'..'Z') return null
                total += LETTER_SCORES[c - 'A']
            }
            return total
        }

        private fun toScrabbleKey(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val sb = StringBuilder(trimmed.length)
            for (ch in trimmed) {
                val up = ch.uppercaseChar()
                if (up !in 'A'..'Z') return null
                sb.append(up)
            }
            return sb.toString()
        }
    }
}
