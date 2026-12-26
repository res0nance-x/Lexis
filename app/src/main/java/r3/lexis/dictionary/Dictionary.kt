package r3.lexis.dictionary

import java.io.Closeable
import java.io.File

/**
 * Binary decoder for `dict.core` and `dict.extras` payloads stored inside BlockStore.
 */
object DictCodec {
    fun decodeCore(bytes: ByteArray): WordRecord {
        val pos = IntArray(1)
        val word = BlockStore.readUtf(bytes, pos)
        val isScrabble = bytes[pos[0]++].toInt() != 0
        val entryCount = BlockStore.readVarInt(bytes, pos)
        val entries = ArrayList<DictEntry>(entryCount)
        for (i in 0 until entryCount) {
            val p = Pos.fromCode(bytes[pos[0]++])
            val etymNum = BlockStore.readVarInt(bytes, pos)
            val ipaCount = BlockStore.readVarInt(bytes, pos)
            val ipas = if (ipaCount == 0) emptyList() else List(ipaCount) { BlockStore.readUtf(bytes, pos) }
            val senseCount = BlockStore.readVarInt(bytes, pos)
            val senses = List(senseCount) {
                val gloss = BlockStore.readUtf(bytes, pos)
                val flags = BlockStore.readVarInt(bytes, pos)
                DictSense(gloss, flags)
            }
            entries.add(DictEntry(p, etymNum, ipas, senses))
        }
        return WordRecord(word, isScrabble, entries)
    }

    fun decodeExtras(bytes: ByteArray): WordExtras {
        val pos = IntArray(1)
        val word = BlockStore.readUtf(bytes, pos)
        val count = BlockStore.readVarInt(bytes, pos)
        val entries = ArrayList<EntryExtras>(count)
        for (i in 0 until count) {
            val p = Pos.fromCode(bytes[pos[0]++])
            val etymNum = BlockStore.readVarInt(bytes, pos)
            val etym = BlockStore.readUtf(bytes, pos).ifEmpty { null }
            val forms = readStringList(bytes, pos)
            val syns = readStringList(bytes, pos)
            val ants = readStringList(bytes, pos)
            val rhymes = readStringList(bytes, pos)
            val homophones = readStringList(bytes, pos)
            val relForms = readStringList(bytes, pos)
            entries.add(EntryExtras(p, etymNum, etym, forms, syns, ants, rhymes, homophones, relForms))
        }
        return WordExtras(word, entries)
    }

    private fun readStringList(bytes: ByteArray, pos: IntArray): List<String> {
        val count = BlockStore.readVarInt(bytes, pos)
        if (count == 0) return emptyList()
        return List(count) { BlockStore.readUtf(bytes, pos) }
    }
}

/**
 * Zero-dependency dictionary reader API (adapted from WikiExtract).
 * Supports Android AssetFileDescriptor-backed BlockStore readers and lazy attachment of dict.search.
 */
class Dictionary private constructor(
    private val coreReader: BlockStore.Reader,
    private val extrasReader: BlockStore.Reader?,
    private val searchLoader: (() -> SearchStore.Index)?
) : Closeable {

    @Volatile
    private var searchIndex: SearchStore.Index? = null

    val hasExtras: Boolean get() = extrasReader != null
    val isSearchLoaded: Boolean get() = searchIndex != null
    val headwordCount: Int get() = coreReader.recordCount

    fun attachSearchIndex(index: SearchStore.Index) {
        searchIndex = index
    }

    fun ensureSearchLoaded(): SearchStore.Index {
        searchIndex?.let { return it }
        synchronized(this) {
            searchIndex?.let { return it }
            val loader = searchLoader ?: throw IllegalStateException("No search index configured")
            val loaded = loader()
            searchIndex = loaded
            return loaded
        }
    }

    fun lookup(word: String, exactCaseOnly: Boolean = false): List<WordRecord> {
        val key = TextNormalizer.normalizeKey(word)
        if (key.isEmpty()) return emptyList()
        val payloads = coreReader.getAll(key)
        if (payloads.isEmpty()) return emptyList()
        val decoded = payloads.map { DictCodec.decodeCore(it) }
        return if (exactCaseOnly) {
            decoded.filter { it.word == word }
        } else {
            decoded.sortedByDescending { it.word == word }
        }
    }

    fun getExtras(word: String, exactCaseOnly: Boolean = false): List<WordExtras> {
        val reader = extrasReader ?: return emptyList()
        val key = TextNormalizer.normalizeKey(word)
        if (key.isEmpty()) return emptyList()
        val payloads = reader.getAll(key)
        if (payloads.isEmpty()) return emptyList()
        val decoded = payloads.map { DictCodec.decodeExtras(it) }
        return if (exactCaseOnly) {
            decoded.filter { it.word == word }
        } else {
            decoded.sortedByDescending { it.word == word }
        }
    }

    fun lookupFull(word: String, exactCaseOnly: Boolean = false): List<FullWordResult> {
        val coreList = lookup(word, exactCaseOnly)
        if (coreList.isEmpty()) return emptyList()
        val extrasByWord = if (extrasReader != null) {
            getExtras(word, exactCaseOnly).associateBy { it.word }
        } else {
            emptyMap()
        }
        return coreList.map { FullWordResult(it, extrasByWord[it.word]) }
    }

    fun lookupResolved(
        word: String,
        exactCaseOnly: Boolean = false,
        maxDepth: Int = 2,
        maxBaseEntries: Int = 6
    ): List<ResolvedWordResult> {
        val fullList = lookupFull(word, exactCaseOnly)
        if (fullList.isEmpty()) return emptyList()
        return fullList.map { r ->
            val bases = resolveBases(r.core, r.extras, maxDepth, maxBaseEntries)
            ResolvedWordResult(r.core, r.extras, bases)
        }
    }

    private fun resolveBases(
        core: WordRecord,
        extras: WordExtras?,
        maxDepth: Int,
        maxBaseEntries: Int
    ): List<ResolvedBase> {
        if (maxDepth <= 0 || maxBaseEntries <= 0) return emptyList()
        val selfNorm = TextNormalizer.normalizeKey(core.word)
        val visited = HashSet<Pair<String, Pos>>()
        val queue = ArrayDeque<Triple<String, Pos, Int>>()

        fun targetsForEntry(entry: DictEntry, entryExtras: EntryExtras?): Set<String> {
            val targets = LinkedHashSet<String>()
            entryExtras?.relatedForms?.forEach { rf -> targets.add(rf) }
            if (targets.isEmpty()) {
                for (s in entry.senses) {
                    if (s.flags and SenseFlags.REFERRAL_MASK != 0) {
                        extractBaseTargetFromGloss(s.gloss)?.let { targets.add(it) }
                    }
                }
            }
            return targets
        }

        fun enqueueFromRecord(c: WordRecord, ex: WordExtras?, depth: Int, restrictPos: Pos? = null) {
            if (depth > maxDepth) return
            val extrasList = ex?.entries.orEmpty()
            for (entry in c.entries) {
                if (restrictPos != null && entry.pos != restrictPos) continue
                val matchedExtras = extrasList.firstOrNull {
                    it.pos == entry.pos && it.etymologyNumber == entry.etymologyNumber
                } ?: extrasList.firstOrNull { it.pos == entry.pos }
                for (t in targetsForEntry(entry, matchedExtras)) {
                    val nk = TextNormalizer.normalizeKey(t)
                    if (nk.isNotEmpty() && nk != selfNorm && visited.add(nk to entry.pos)) {
                        queue.add(Triple(t, entry.pos, depth))
                    }
                }
            }
        }

        enqueueFromRecord(core, extras, 1)
        val resolved = ArrayList<ResolvedBase>()
        val seenResolved = HashSet<Triple<String, Pos, Int>>()

        while (queue.isNotEmpty() && resolved.size < maxBaseEntries) {
            val (target, referringPos, depth) = queue.removeFirst()
            val matches = lookup(target)
            val chosen = matches.firstOrNull { it.word.equals(target, ignoreCase = true) }
                ?: matches.firstOrNull()
                ?: continue
            val matchedEntry = pickBestEntryForPos(chosen, referringPos) ?: continue

            val key = Triple(chosen.word, matchedEntry.pos, matchedEntry.etymologyNumber)
            if (seenResolved.add(key)) {
                resolved.add(ResolvedBase(referringPos, chosen, matchedEntry))
            }

            val isStub = matchedEntry.senses.all { it.flags and SenseFlags.REFERRAL_MASK != 0 }
            if (depth < maxDepth && isStub) {
                val chosenExtras = if (extrasReader != null) {
                    getExtras(chosen.word).firstOrNull { it.word == chosen.word }
                } else null
                enqueueFromRecord(chosen, chosenExtras, depth + 1, restrictPos = matchedEntry.pos)
            }
        }
        return resolved
    }

    private fun pickBestEntryForPos(record: WordRecord, preferredPos: Pos): DictEntry? {
        if (record.entries.isEmpty()) return null
        val samePos = record.entries.filter { it.pos == preferredPos }
        if (samePos.isNotEmpty()) {
            return samePos.firstOrNull { e -> e.senses.any { it.flags and SenseFlags.REFERRAL_MASK == 0 } }
                ?: samePos.first()
        }
        return record.entries.firstOrNull { e -> e.senses.any { it.flags and SenseFlags.REFERRAL_MASK == 0 } }
            ?: record.entries.first()
    }

    private fun extractBaseTargetFromGloss(gloss: String): String? {
        val m = baseTargetRegex.find(gloss) ?: return null
        val target = m.groupValues[1].trim().trimEnd('.', ';', ',', ':')
        return target.takeIf { it.isNotEmpty() && it.length <= 64 }
    }

    fun searchLoose(
        query: String,
        mode: SearchMode = SearchMode.PREFIX,
        limit: Int = 50,
        scrabbleOnly: Boolean = false,
        maxDistance: Int = 2,
        scrabblePredicate: ((String) -> Boolean)? = null
    ): List<SearchHit> {
        return ensureSearchLoaded().searchLoose(query, mode, limit, scrabbleOnly, maxDistance, scrabblePredicate)
    }

    fun soundsLike(
        query: String,
        limit: Int = 50,
        scrabbleOnly: Boolean = false,
        includeNearIpa: Boolean = true,
        scrabblePredicate: ((String) -> Boolean)? = null
    ): List<SearchHit> {
        return ensureSearchLoaded().soundsLike(query, limit, scrabbleOnly, includeNearIpa, scrabblePredicate)
    }

    override fun close() {
        coreReader.close()
        extrasReader?.close()
    }

    companion object {
        const val CORE_FILE_NAME = "dict.core"
        const val EXTRAS_FILE_NAME = "dict.extras"
        const val SEARCH_FILE_NAME = "dict.search"
        const val SCRABBLE_WORDS_FILE_NAME = "words.txt"

        private val baseTargetRegex = Regex("""\b(?:of|for)\s+([^\s.;,:()]+(?:\s+[^\s.;,:()]+){0,3})[.?!]?\s*$""")

        fun open(
            coreReader: BlockStore.Reader,
            extrasReader: BlockStore.Reader? = null,
            searchLoader: (() -> SearchStore.Index)? = null
        ): Dictionary {
            return Dictionary(coreReader, extrasReader, searchLoader)
        }

        fun open(directory: File, includeExtras: Boolean = true, includeSearch: Boolean = true): Dictionary {
            val core = BlockStore.Reader(File(directory, CORE_FILE_NAME))
            val extrasFile = File(directory, EXTRAS_FILE_NAME)
            val extras = if (includeExtras && extrasFile.exists()) BlockStore.Reader(extrasFile) else null
            val searchFile = File(directory, SEARCH_FILE_NAME)
            val loader = if (includeSearch && searchFile.exists()) {
                { SearchStore.Index.load(searchFile) }
            } else {
                null
            }
            return Dictionary(core, extras, loader)
        }
    }
}
