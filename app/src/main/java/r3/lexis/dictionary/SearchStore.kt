package r3.lexis.dictionary

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.InflaterInputStream

/**
 * Reader for WikiExtract's compact search sidecar (`dict.search`).
 * Optimized for Android:
 *  - Single-pass streaming load straight from InputStream / AssetManager (no copy to filesDir).
 *  - Zero-allocation fast-path & string sharing when normKeys[i] == words[i] or matches previous key.
 *  - Reuses byte scratch buffer during front-coded decoding.
 *  - Lazily builds phonetic inverted indices on first soundsLike() call.
 */
object SearchStore {
    private const val MAGIC = 0x57535231 // "WSR1"
    private const val VERSION = 1

    private fun readVarInt(input: DataInputStream): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = input.readUnsignedByte()
            result = result or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    class Index private constructor(
        val size: Int,
        private val words: Array<String>,
        private val normKeys: Array<String>,
        private val scrabbleBits: LongArray,
        private val ipaKeyByWordId: Array<Array<String>?>
    ) {
        @Volatile
        private var phoneticIndex: PhoneticIndex? = null

        private class PhoneticIndex(
            val byIpa: Map<String, IntArray>,
            val byMetaphone1: Map<String, IntArray>,
            val byMetaphone2: Map<String, IntArray>,
            val ipaKeys: Array<String>
        )

        fun isScrabble(id: Int): Boolean =
            (scrabbleBits[id ushr 6] and (1L shl (id and 63))) != 0L

        fun wordAt(id: Int): String = words[id]

        /**
         * Returns the contiguous index range [start, endExclusive) of all entries whose
         * normalized key starts with [prefix]. O(log N) with zero allocations.
         */
        fun prefixRange(prefix: String): IntRange {
            val q = TextNormalizer.normalizeKey(prefix)
            if (q.isEmpty()) return IntRange.EMPTY
            val start = findFirstNormalized(q)
            if (start >= size || !normKeys[start].startsWith(q)) return IntRange.EMPTY
            val end = findPrefixEnd(q, start)
            return start until end
        }

        private fun findPrefixEnd(prefix: String, start: Int): Int {
            var lo = start
            var hi = size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (normKeys[mid].startsWith(prefix)) lo = mid + 1 else hi = mid
            }
            return lo
        }

        data class PagedHits(
            val hits: List<SearchHit>,
            val nextIndex: Int,
            val hasMore: Boolean
        )

        fun substringSearchPaged(
            sub: String,
            startIndex: Int = 0,
            limit: Int = 150,
            scrabbleOnly: Boolean = false,
            scrabblePredicate: ((String) -> Boolean)? = null
        ): PagedHits {
            val q = TextNormalizer.normalizeKey(sub)
            if (q.isEmpty() || startIndex >= size) return PagedHits(emptyList(), size, false)
            val out = ArrayList<SearchHit>(minOf(limit, 64))
            var i = startIndex.coerceAtLeast(0)
            while (i < size) {
                val nk = normKeys[i]
                val pos = nk.indexOf(q)
                if (pos >= 0) {
                    val scrab = checkScrabble(i, scrabblePredicate)
                    if (!scrabbleOnly || scrab) {
                        val score = when {
                            nk == q -> 1000
                            pos == 0 -> 850 - minOf(200, nk.length - q.length)
                            else -> 600 - minOf(200, pos * 3 + (nk.length - q.length))
                        }
                        out.add(SearchHit(words[i], scrab, score, "substring"))
                        if (out.size >= limit) {
                            return PagedHits(out, i + 1, hasMore = i + 1 < size)
                        }
                    }
                }
                i++
            }
            return PagedHits(out, size, hasMore = false)
        }

        fun wildcardSearchPaged(
            pattern: String,
            startIndex: Int = 0,
            limit: Int = 150,
            scrabbleOnly: Boolean = false,
            scrabblePredicate: ((String) -> Boolean)? = null
        ): PagedHits {
            val normPat = pattern.trim().lowercase(Locale.ROOT)
            if (normPat.isEmpty()) return PagedHits(emptyList(), size, false)
            val rxStr = buildString {
                append('^')
                for (ch in normPat) {
                    when (ch) {
                        '*' -> append(".*")
                        '?' -> append('.')
                        else -> append(Regex.escape(ch.toString()))
                    }
                }
                append('$')
            }
            val rx = Regex(rxStr)
            val firstWild = normPat.indexOfFirst { it == '*' || it == '?' }
            val literalPrefix = if (firstWild > 0) normPat.substring(0, firstWild) else ""
            val usePrefixBound = literalPrefix.isNotEmpty() && literalPrefix.all { it.isLetterOrDigit() || it == ' ' }
            val initialStart = if (usePrefixBound) findFirstNormalized(literalPrefix) else 0
            var i = maxOf(startIndex, initialStart)
            val out = ArrayList<SearchHit>(minOf(limit, 64))
            while (i < size) {
                val nk = normKeys[i]
                if (usePrefixBound && !nk.startsWith(literalPrefix)) {
                    return PagedHits(out, size, hasMore = false)
                }
                if (rx.matches(nk)) {
                    val scrab = checkScrabble(i, scrabblePredicate)
                    if (!scrabbleOnly || scrab) {
                        out.add(SearchHit(words[i], scrab, 800 - minOf(200, nk.length), "wildcard"))
                        if (out.size >= limit) {
                            val more = i + 1 < size && (!usePrefixBound || normKeys[i + 1].startsWith(literalPrefix))
                            return PagedHits(out, i + 1, hasMore = more)
                        }
                    }
                }
                i++
            }
            return PagedHits(out, size, hasMore = false)
        }

        fun searchLoose(
            query: String,
            mode: SearchMode = SearchMode.PREFIX,
            limit: Int = 50,
            scrabbleOnly: Boolean = false,
            maxDistance: Int = 2,
            scrabblePredicate: ((String) -> Boolean)? = null
        ): List<SearchHit> {
            val q = TextNormalizer.normalizeKey(query)
            if (q.isEmpty()) return emptyList()
            return when (mode) {
                SearchMode.EXACT_NORMALIZED -> exactNormalizedSearch(q, limit, scrabbleOnly, scrabblePredicate)
                SearchMode.PREFIX -> prefixSearch(q, limit, scrabbleOnly, scrabblePredicate)
                SearchMode.WILDCARD -> wildcardSearch(query.trim(), limit, scrabbleOnly, scrabblePredicate)
                SearchMode.SUBSTRING -> substringSearch(q, limit, scrabbleOnly, scrabblePredicate)
                SearchMode.FUZZY -> fuzzySearch(q, limit, scrabbleOnly, maxDistance, scrabblePredicate)
            }
        }

        private fun checkScrabble(id: Int, predicate: ((String) -> Boolean)?): Boolean {
            return if (predicate != null) predicate(words[id]) else isScrabble(id)
        }

        private fun exactNormalizedSearch(
            key: String,
            limit: Int,
            scrabbleOnly: Boolean,
            scrabblePredicate: ((String) -> Boolean)?
        ): List<SearchHit> {
            val out = ArrayList<SearchHit>(4)
            var idx = findFirstNormalized(key)
            while (idx < size && normKeys[idx] == key && out.size < limit) {
                val scrab = checkScrabble(idx, scrabblePredicate)
                if (!scrabbleOnly || scrab) {
                    out.add(SearchHit(words[idx], scrab, 1000, "exact"))
                }
                idx++
            }
            return out
        }

        private fun prefixSearch(
            prefix: String,
            limit: Int,
            scrabbleOnly: Boolean,
            scrabblePredicate: ((String) -> Boolean)?
        ): List<SearchHit> {
            val out = ArrayList<SearchHit>(minOf(limit, 64))
            var idx = findFirstNormalized(prefix)
            while (idx < size && out.size < limit) {
                val nk = normKeys[idx]
                if (!nk.startsWith(prefix)) break
                val scrab = checkScrabble(idx, scrabblePredicate)
                if (!scrabbleOnly || scrab) {
                    val score = if (nk == prefix) 1000 else maxOf(100, 900 - (nk.length - prefix.length) * 5)
                    out.add(SearchHit(words[idx], scrab, score, "prefix"))
                }
                idx++
            }
            return out
        }

        private fun substringSearch(
            sub: String,
            limit: Int,
            scrabbleOnly: Boolean,
            scrabblePredicate: ((String) -> Boolean)?
        ): List<SearchHit> {
            val out = ArrayList<SearchHit>(minOf(limit, 64))
            for (i in 0 until size) {
                val nk = normKeys[i]
                val pos = nk.indexOf(sub)
                if (pos >= 0) {
                    val scrab = checkScrabble(i, scrabblePredicate)
                    if (scrabbleOnly && !scrab) continue
                    val score = when {
                        nk == sub -> 1000
                        pos == 0 -> 850 - minOf(200, nk.length - sub.length)
                        else -> 600 - minOf(200, pos * 3 + (nk.length - sub.length))
                    }
                    out.add(SearchHit(words[i], scrab, score, "substring"))
                    if (out.size >= limit * 4) break
                }
            }
            out.sortWith(compareByDescending<SearchHit> { it.score }.thenBy { it.word.length }.thenBy { it.word })
            return if (out.size > limit) out.subList(0, limit) else out
        }

        private fun wildcardSearch(
            pattern: String,
            limit: Int,
            scrabbleOnly: Boolean,
            scrabblePredicate: ((String) -> Boolean)?
        ): List<SearchHit> {
            val normPat = pattern.lowercase(Locale.ROOT)
            val rxStr = buildString {
                append('^')
                for (ch in normPat) {
                    when (ch) {
                        '*' -> append(".*")
                        '?' -> append('.')
                        else -> append(Regex.escape(ch.toString()))
                    }
                }
                append('$')
            }
            val rx = Regex(rxStr)
            val firstWild = normPat.indexOfFirst { it == '*' || it == '?' }
            val literalPrefix = if (firstWild > 0) normPat.substring(0, firstWild) else ""
            val startIdx = if (literalPrefix.isNotEmpty() && literalPrefix.all { it.isLetterOrDigit() || it == ' ' }) {
                findFirstNormalized(literalPrefix)
            } else {
                0
            }

            val out = ArrayList<SearchHit>(minOf(limit, 64))
            for (i in startIdx until size) {
                val nk = normKeys[i]
                if (literalPrefix.isNotEmpty() && startIdx > 0 && !nk.startsWith(literalPrefix)) break
                if (rx.matches(nk)) {
                    val scrab = checkScrabble(i, scrabblePredicate)
                    if (scrabbleOnly && !scrab) continue
                    out.add(SearchHit(words[i], scrab, 800 - minOf(200, nk.length), "wildcard"))
                    if (out.size >= limit) break
                }
            }
            return out
        }

        private fun fuzzySearch(
            query: String,
            limit: Int,
            scrabbleOnly: Boolean,
            maxDistance: Int,
            scrabblePredicate: ((String) -> Boolean)?
        ): List<SearchHit> {
            val qLen = query.length
            val effMax = maxDistance.coerceIn(1, 3)
            val qFirst = query[0]
            val hits = ArrayList<SearchHit>()
            for (i in 0 until size) {
                val nk = normKeys[i]
                val lenDiff = kotlin.math.abs(nk.length - qLen)
                if (lenDiff > effMax) continue
                val d = damerauLevenshteinBounded(query, nk, effMax)
                if (d <= effMax) {
                    val scrab = checkScrabble(i, scrabblePredicate)
                    if (scrabbleOnly && !scrab) continue
                    val bonus = if (nk.isNotEmpty() && nk[0] == qFirst) 25 else 0
                    val score = 1000 - d * 250 + bonus - lenDiff * 10
                    hits.add(SearchHit(words[i], scrab, score, if (d == 0) "exact" else "fuzzy"))
                }
            }
            hits.sortWith(compareByDescending<SearchHit> { it.score }.thenByDescending { it.isScrabble }.thenBy { it.word })
            return if (hits.size > limit) hits.subList(0, limit) else hits
        }

        fun soundsLike(
            query: String,
            limit: Int = 50,
            scrabbleOnly: Boolean = false,
            includeNearIpa: Boolean = true,
            scrabblePredicate: ((String) -> Boolean)? = null
        ): List<SearchHit> {
            val pi = ensurePhoneticIndex()
            val qNorm = TextNormalizer.normalizeKey(query)
            if (qNorm.isEmpty()) return emptyList()

            val bestById = HashMap<Int, SearchHit>()
            fun record(id: Int, score: Int, label: String) {
                val scrab = checkScrabble(id, scrabblePredicate)
                if (scrabbleOnly && !scrab) return
                val nk = normKeys[id]
                if (nk == qNorm) return
                val existing = bestById[id]
                if (existing == null || score > existing.score) {
                    bestById[id] = SearchHit(words[id], scrab, score, label)
                }
            }

            val queryIpaKeys = LinkedHashSet<String>()
            var idx = findFirstNormalized(qNorm)
            while (idx < size && normKeys[idx] == qNorm) {
                ipaKeyByWordId[idx]?.forEach { if (it.isNotEmpty()) queryIpaKeys.add(it) }
                idx++
            }

            for (ipa in queryIpaKeys) {
                pi.byIpa[ipa]?.forEach { id -> record(id, 1000, "homophone") }
            }

            if (includeNearIpa && queryIpaKeys.isNotEmpty() && bestById.size < limit) {
                for (qIpa in queryIpaKeys) {
                    val qLen = qIpa.length
                    for (candIpa in pi.ipaKeys) {
                        if (candIpa == qIpa) continue
                        if (kotlin.math.abs(candIpa.length - qLen) > 1) continue
                        if (damerauLevenshteinBounded(qIpa, candIpa, 1) == 1) {
                            pi.byIpa[candIpa]?.forEach { id -> record(id, 820, "near-IPA") }
                        }
                    }
                }
            }

            val (mp1, mp2) = Phonetics.doubleMetaphone(query)
            if (mp1.isNotEmpty()) {
                pi.byMetaphone1[mp1]?.forEach { id -> record(id, 650, "sounds like") }
                pi.byMetaphone2[mp1]?.forEach { id -> record(id, 560, "sounds like") }
            }
            if (mp2.isNotEmpty() && mp2 != mp1) {
                pi.byMetaphone1[mp2]?.forEach { id -> record(id, 580, "sounds like") }
                pi.byMetaphone2[mp2]?.forEach { id -> record(id, 520, "sounds like") }
            }

            val sorted = bestById.values.sortedWith(
                compareByDescending<SearchHit> { it.score }
                    .thenByDescending { it.isScrabble }
                    .thenBy { it.word.length }
                    .thenBy { it.word }
            )
            return if (sorted.size > limit) sorted.subList(0, limit) else sorted
        }

        private fun ensurePhoneticIndex(): PhoneticIndex {
            phoneticIndex?.let { return it }
            synchronized(this) {
                phoneticIndex?.let { return it }
                val ipaMap = HashMap<String, MutableList<Int>>()
                val mp1Map = HashMap<String, MutableList<Int>>()
                val mp2Map = HashMap<String, MutableList<Int>>()

                for (i in 0 until size) {
                    val ipas = ipaKeyByWordId[i]
                    if (ipas != null) {
                        for (k in ipas) {
                            if (k.isNotEmpty()) ipaMap.getOrPut(k) { ArrayList(2) }.add(i)
                        }
                    }
                    val (m1, m2) = Phonetics.doubleMetaphone(words[i])
                    if (m1.isNotEmpty()) mp1Map.getOrPut(m1) { ArrayList(2) }.add(i)
                    if (m2.isNotEmpty() && m2 != m1) mp2Map.getOrPut(m2) { ArrayList(2) }.add(i)
                }

                val frozenIpa = ipaMap.mapValues { it.value.toIntArray() }
                val frozenMp1 = mp1Map.mapValues { it.value.toIntArray() }
                val frozenMp2 = mp2Map.mapValues { it.value.toIntArray() }
                val built = PhoneticIndex(frozenIpa, frozenMp1, frozenMp2, frozenIpa.keys.toTypedArray())
                phoneticIndex = built
                return built
            }
        }

        private fun findFirstNormalized(key: String): Int {
            var lo = 0
            var hi = size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (normKeys[mid] < key) lo = mid + 1 else hi = mid
            }
            return lo
        }

        private fun damerauLevenshteinBounded(a: String, b: String, maxDist: Int): Int {
            val n = a.length
            val m = b.length
            if (kotlin.math.abs(n - m) > maxDist) return maxDist + 1
            if (n == 0) return m
            if (m == 0) return n
            if (a == b) return 0

            var prevPrev = IntArray(m + 1)
            var prev = IntArray(m + 1) { it }
            var curr = IntArray(m + 1)

            for (i in 1..n) {
                curr[0] = i
                var rowMin = curr[0]
                val ca = a[i - 1]
                for (j in 1..m) {
                    val cb = b[j - 1]
                    val cost = if (ca == cb) 0 else 1
                    var v = minOf(
                        prev[j] + 1,
                        curr[j - 1] + 1,
                        prev[j - 1] + cost
                    )
                    if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                        v = minOf(v, prevPrev[j - 2] + 1)
                    }
                    curr[j] = v
                    if (v < rowMin) rowMin = v
                }
                if (rowMin > maxDist) return maxDist + 1
                val tmp = prevPrev
                prevPrev = prev
                prev = curr
                curr = tmp
            }
            return prev[m]
        }

        companion object {
            fun load(file: File): Index {
                FileInputStream(file).use { fis -> return load(fis, file.path) }
            }

            fun load(rawStream: InputStream, sourceName: String = "dict.search"): Index {
                // Read 10-byte header directly (unbuffered) so we can hand the exact remaining stream to InflaterInputStream.
                val header = DataInputStream(rawStream)
                val magic = header.readInt()
                require(magic == MAGIC) { "Invalid search store magic in $sourceName" }
                val version = header.readUnsignedShort()
                require(version == VERSION) { "Unsupported search store version $version in $sourceName" }
                val size = header.readInt()

                val words = Array(size) { "" }
                val normKeys = Array(size) { "" }
                val scrabbleBits = LongArray((size + 63) ushr 6)
                val ipaKeyByWordId = arrayOfNulls<Array<String>>(size)

                InflaterInputStream(BufferedInputStream(rawStream, 64 * 1024)).use { zis ->
                    val input = DataInputStream(BufferedInputStream(zis, 64 * 1024))
                    var wordBuf = ByteArray(128)
                    var ipaScratch = ByteArray(64)
                    var prevNormKey = ""

                    for (i in 0 until size) {
                        val shared = input.readUnsignedByte()
                        val suffixLen = readVarInt(input)
                        val totalLen = shared + suffixLen
                        if (totalLen > wordBuf.size) {
                            wordBuf = wordBuf.copyOf(maxOf(totalLen, wordBuf.size * 2))
                        }
                        if (suffixLen > 0) {
                            input.readFully(wordBuf, shared, suffixLen)
                        }

                        val word = String(wordBuf, 0, totalLen, StandardCharsets.UTF_8)
                        words[i] = word
                        val norm = TextNormalizer.normalizeKey(word)
                        val sharedNorm = when {
                            norm === word -> word
                            norm == prevNormKey -> prevNormKey
                            else -> {
                                prevNormKey = norm
                                norm
                            }
                        }
                        normKeys[i] = sharedNorm

                        val flags = input.readUnsignedByte()
                        if (flags and 1 != 0) {
                            scrabbleBits[i ushr 6] = scrabbleBits[i ushr 6] or (1L shl (i and 63))
                        }
                        val ipaCount = flags ushr 1
                        if (ipaCount > 0) {
                            val arr = Array(ipaCount) { "" }
                            for (j in 0 until ipaCount) {
                                val len = readVarInt(input)
                                if (len > ipaScratch.size) ipaScratch = ByteArray(len)
                                input.readFully(ipaScratch, 0, len)
                                arr[j] = String(ipaScratch, 0, len, StandardCharsets.UTF_8)
                            }
                            ipaKeyByWordId[i] = arr
                        }
                    }
                }
                return Index(size, words, normKeys, scrabbleBits, ipaKeyByWordId)
            }
        }
    }
}
