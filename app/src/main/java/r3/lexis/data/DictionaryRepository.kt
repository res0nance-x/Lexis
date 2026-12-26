package r3.lexis.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import r3.lexis.dictionary.BlockStore
import r3.lexis.dictionary.Dictionary
import r3.lexis.dictionary.ResolvedWordResult
import r3.lexis.dictionary.ScrabbleWordList
import r3.lexis.dictionary.SearchHit
import r3.lexis.dictionary.SearchMode
import r3.lexis.dictionary.SearchStore
import r3.lexis.dictionary.TextNormalizer
import java.io.Closeable
import kotlin.random.Random

enum class WordStatus {
    EMPTY,
    SCRABBLE_VALID,
    DICTIONARY_VALID,
    NOT_FOUND
}

data class DictionaryLoadState(
    val coreReady: Boolean = false,
    val scrabbleReady: Boolean = false,
    val searchReady: Boolean = false,
    val errorMessage: String? = null
)

data class WordLookupResult(
    val query: String,
    val status: WordStatus,
    val isScrabbleValid: Boolean,
    val tileScore: Int?,
    val entries: List<ResolvedWordResult>
)

data class SearchResultItem(
    val word: String,
    val isScrabble: Boolean,
    val tileScore: Int?,
    val matchKind: String
)

/**
 * Zero-copy virtual list over a contiguous sorted range inside SearchStore.Index or ScrabbleWordList.
 * Allows Compose LazyColumn to scroll through tens/hundreds of thousands of prefix matches in O(1) per row.
 */
class VirtualPrefixList(
    val count: Int,
    private val itemProvider: (offset: Int) -> SearchResultItem
) {
    fun get(offset: Int): SearchResultItem = itemProvider(offset)

    companion object {
        val EMPTY = VirtualPrefixList(0) { throw IndexOutOfBoundsException("Empty VirtualPrefixList") }
    }
}

data class PagedSearchResponse(
    val items: List<SearchResultItem>,
    val nextCursor: Int,
    val hasMore: Boolean
)

/**
 * Coordinates direct-from-APK loading of WikiExtract's binary stores and the authoritative
 * Scrabble word list (`words.txt`), keeping startup responsive and memory-conscious.
 */
class DictionaryRepository(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val assets = appContext.assets

    @Volatile
    private var dictionary: Dictionary? = null

    @Volatile
    private var scrabbleWords: ScrabbleWordList? = null

    @Volatile
    private var searchIndex: SearchStore.Index? = null

    private val _loadState = MutableStateFlow(DictionaryLoadState())
    val loadState: StateFlow<DictionaryLoadState> = _loadState.asStateFlow()

    suspend fun initialize() {
        if (_loadState.value.coreReady && _loadState.value.scrabbleReady && _loadState.value.searchReady) {
            return
        }
        // Stage 1: Open dict.core + dict.extras directly from uncompressed APK assets (near-instant).
        withContext(Dispatchers.IO) {
            try {
                if (dictionary == null) {
                    val coreReader = openAssetBlockStore(Dictionary.CORE_FILE_NAME, cacheBlocks = 16)
                    val extrasReader = try {
                        openAssetBlockStore(Dictionary.EXTRAS_FILE_NAME, cacheBlocks = 8)
                    } catch (_: Exception) {
                        null
                    }
                    dictionary = Dictionary.open(coreReader, extrasReader)
                }
                _loadState.value = _loadState.value.copy(coreReady = true, errorMessage = null)
            } catch (e: Exception) {
                _loadState.value = _loadState.value.copy(
                    errorMessage = "Failed to open dictionary assets: ${e.message ?: "unknown error"}"
                )
                return@withContext
            }

            // Stage 2: Load authoritative Scrabble list (fast, enables instant Scrabble checks & browse).
            try {
                if (scrabbleWords == null) {
                    assets.open(Dictionary.SCRABBLE_WORDS_FILE_NAME).use { stream ->
                        scrabbleWords = ScrabbleWordList.load(stream)
                    }
                }
                _loadState.value = _loadState.value.copy(scrabbleReady = true)
            } catch (e: Exception) {
                _loadState.value = _loadState.value.copy(
                    errorMessage = "Failed to load Scrabble word list: ${e.message ?: "unknown error"}"
                )
            }

            // Stage 3: Stream dict.search into memory for full 1.4M-word browse, fuzzy & sounds-like.
            try {
                if (searchIndex == null) {
                    assets.open(Dictionary.SEARCH_FILE_NAME).use { stream ->
                        val loaded = SearchStore.Index.load(stream, Dictionary.SEARCH_FILE_NAME)
                        searchIndex = loaded
                        dictionary?.attachSearchIndex(loaded)
                    }
                }
                _loadState.value = _loadState.value.copy(searchReady = true)
            } catch (e: Exception) {
                _loadState.value = _loadState.value.copy(
                    errorMessage = "Search index unavailable: ${e.message ?: "unknown error"}"
                )
            }
        }
    }

    private fun openAssetBlockStore(assetName: String, cacheBlocks: Int): BlockStore.Reader {
        val afd = assets.openFd(assetName)
        return BlockStore.Reader(
            fd = afd.fileDescriptor,
            startOffset = afd.startOffset,
            length = afd.length,
            closeable = Closeable {
                try {
                    afd.close()
                } catch (_: Exception) {
                    // Already closed via FileInputStream descriptor
                }
            },
            sourceName = assetName,
            cacheBlocks = cacheBlocks
        )
    }

    suspend fun lookupWord(query: String): WordLookupResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext WordLookupResult(
                query = "",
                status = WordStatus.EMPTY,
                isScrabbleValid = false,
                tileScore = null,
                entries = emptyList()
            )
        }
        val dict = dictionary
        val scrab = scrabbleWords
        val hasWildcard = trimmed.contains('*') || trimmed.contains('?')
        val resolved = if (dict != null && !hasWildcard) {
            dict.lookupResolved(trimmed)
        } else {
            emptyList()
        }
        val isScrabbleValid = if (!hasWildcard) {
            if (scrab != null) {
                scrab.contains(trimmed)
            } else {
                resolved.any { it.core.isScrabble && it.core.word.equals(trimmed, ignoreCase = true) }
            }
        } else {
            false
        }
        val status = when {
            isScrabbleValid -> WordStatus.SCRABBLE_VALID
            resolved.isNotEmpty() -> WordStatus.DICTIONARY_VALID
            else -> WordStatus.NOT_FOUND
        }
        val score = if (isScrabbleValid) ScrabbleWordList.tileScore(trimmed) else null
        WordLookupResult(
            query = trimmed,
            status = status,
            isScrabbleValid = isScrabbleValid,
            tileScore = score,
            entries = resolved
        )
    }

    /**
     * O(log N) virtual prefix view covering ALL matching words without allocating a result list.
     */
    fun prefixVirtual(query: String, scrabbleOnly: Boolean): VirtualPrefixList {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return VirtualPrefixList.EMPTY

        val scrab = scrabbleWords
        val index = searchIndex

        if ((scrabbleOnly || index == null) && scrab != null) {
            val range = scrab.prefixRange(trimmed)
            if (range.isEmpty()) return VirtualPrefixList.EMPTY
            val start = range.first
            val count = range.last - start + 1
            return VirtualPrefixList(count) { offset ->
                val word = scrab.wordAt(start + offset)
                SearchResultItem(
                    word = word,
                    isScrabble = true,
                    tileScore = ScrabbleWordList.tileScore(word),
                    matchKind = "prefix"
                )
            }
        }

        if (index != null) {
            val range = index.prefixRange(trimmed)
            if (range.isEmpty()) return VirtualPrefixList.EMPTY
            val start = range.first
            val count = range.last - start + 1
            return VirtualPrefixList(count) { offset ->
                val id = start + offset
                val word = index.wordAt(id)
                val isScrab = scrab?.contains(word) ?: index.isScrabble(id)
                SearchResultItem(
                    word = word,
                    isScrabble = isScrab,
                    tileScore = if (isScrab) ScrabbleWordList.tileScore(word) else null,
                    matchKind = "prefix"
                )
            }
        }

        return VirtualPrefixList.EMPTY
    }

    suspend fun searchPaged(
        query: String,
        mode: SearchMode,
        scrabbleOnly: Boolean,
        startIndex: Int = 0,
        limit: Int = 150
    ): PagedSearchResponse = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext PagedSearchResponse(emptyList(), 0, false)
        val scrab = scrabbleWords
        val index = searchIndex

        if (scrabbleOnly && scrab != null) {
            val paged = when (mode) {
                SearchMode.WILDCARD -> scrab.wildcardSearchPaged(trimmed, startIndex, limit)
                else -> scrab.substringSearchPaged(trimmed, startIndex, limit)
            }
            val items = paged.hits.map { hit ->
                SearchResultItem(
                    word = hit.word,
                    isScrabble = true,
                    tileScore = ScrabbleWordList.tileScore(hit.word),
                    matchKind = hit.matchKind
                )
            }
            return@withContext PagedSearchResponse(items, paged.nextIndex, paged.hasMore)
        }

        if (index != null) {
            val predicate = scrab?.let { list -> { w: String -> list.contains(w) } }
            val paged = when (mode) {
                SearchMode.WILDCARD -> index.wildcardSearchPaged(trimmed, startIndex, limit, scrabbleOnly, predicate)
                else -> index.substringSearchPaged(trimmed, startIndex, limit, scrabbleOnly, predicate)
            }
            val items = paged.hits.map { hit ->
                val isScrab = scrab?.contains(hit.word) ?: hit.isScrabble
                SearchResultItem(
                    word = hit.word,
                    isScrabble = isScrab,
                    tileScore = if (isScrab) ScrabbleWordList.tileScore(hit.word) else null,
                    matchKind = hit.matchKind
                )
            }
            return@withContext PagedSearchResponse(items, paged.nextIndex, paged.hasMore)
        }

        if (scrab != null) {
            val paged = when (mode) {
                SearchMode.WILDCARD -> scrab.wildcardSearchPaged(trimmed, startIndex, limit)
                else -> scrab.substringSearchPaged(trimmed, startIndex, limit)
            }
            val items = paged.hits.map { hit ->
                SearchResultItem(
                    word = hit.word,
                    isScrabble = true,
                    tileScore = ScrabbleWordList.tileScore(hit.word),
                    matchKind = hit.matchKind
                )
            }
            return@withContext PagedSearchResponse(items, paged.nextIndex, paged.hasMore)
        }

        PagedSearchResponse(emptyList(), 0, false)
    }

    suspend fun search(
        query: String,
        mode: SearchMode,
        scrabbleOnly: Boolean,
        soundsLike: Boolean = false,
        limit: Int = 80
    ): List<SearchResultItem> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val scrab = scrabbleWords
        val index = searchIndex

        val rawHits: List<SearchHit> = when {
            soundsLike -> {
                if (index != null) {
                    index.soundsLike(
                        query = trimmed,
                        limit = limit,
                        scrabbleOnly = scrabbleOnly,
                        scrabblePredicate = scrab?.let { list -> { w -> list.contains(w) } }
                    )
                } else {
                    emptyList()
                }
            }
            scrabbleOnly && scrab != null && mode != SearchMode.FUZZY -> {
                when (mode) {
                    SearchMode.WILDCARD -> scrab.wildcardSearch(trimmed, limit)
                    SearchMode.SUBSTRING -> scrab.substringSearch(trimmed, limit)
                    else -> scrab.prefixSearch(trimmed, limit)
                }
            }
            index != null -> {
                index.searchLoose(
                    query = trimmed,
                    mode = mode,
                    limit = limit,
                    scrabbleOnly = scrabbleOnly,
                    scrabblePredicate = scrab?.let { list -> { w -> list.contains(w) } }
                )
            }
            scrab != null -> {
                when (mode) {
                    SearchMode.WILDCARD -> scrab.wildcardSearch(trimmed, limit)
                    SearchMode.SUBSTRING -> scrab.substringSearch(trimmed, limit)
                    else -> scrab.prefixSearch(trimmed, limit)
                }
            }
            else -> emptyList()
        }

        // Deduplicate exact-case duplicates when displaying list items while preferring exact Scrabble words.
        val deduped = ArrayList<SearchResultItem>(rawHits.size)
        val seenNorm = HashSet<String>(rawHits.size * 2)
        for (hit in rawHits) {
            val isScrab = scrab?.contains(hit.word) ?: hit.isScrabble
            val displayKey = if (scrabbleOnly) TextNormalizer.normalizeKey(hit.word) else hit.word
            if (seenNorm.add(displayKey)) {
                deduped.add(
                    SearchResultItem(
                        word = hit.word,
                        isScrabble = isScrab,
                        tileScore = if (isScrab) ScrabbleWordList.tileScore(hit.word) else null,
                        matchKind = hit.matchKind
                    )
                )
            }
        }
        deduped
    }

    suspend fun fuzzySuggestions(
        query: String,
        scrabbleOnly: Boolean,
        limit: Int = 10
    ): List<SearchResultItem> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        val index = searchIndex ?: return@withContext emptyList()
        if (trimmed.length < 2 || trimmed.contains('*') || trimmed.contains('?')) {
            return@withContext emptyList()
        }
        val scrab = scrabbleWords
        index.searchLoose(
            query = trimmed,
            mode = SearchMode.FUZZY,
            limit = limit,
            scrabbleOnly = scrabbleOnly,
            maxDistance = 2,
            scrabblePredicate = scrab?.let { list -> { w -> list.contains(w) } }
        ).map { hit ->
            val isScrab = scrab?.contains(hit.word) ?: hit.isScrabble
            SearchResultItem(
                word = hit.word,
                isScrabble = isScrab,
                tileScore = if (isScrab) ScrabbleWordList.tileScore(hit.word) else null,
                matchKind = hit.matchKind
            )
        }
    }

    suspend fun randomWord(scrabbleOnly: Boolean): String? = withContext(Dispatchers.Default) {
        if (scrabbleOnly) {
            return@withContext scrabbleWords?.randomWord()
        }
        val idx = searchIndex
        if (idx != null && idx.size > 0) {
            // Try a few times to land on a pleasant single word (prefer alphabetic headwords).
            repeat(10) {
                val candidate = idx.wordAt(Random.nextInt(idx.size))
                if (candidate.length in 3..14 && candidate.all { it.isLetter() }) {
                    return@withContext candidate
                }
            }
            return@withContext idx.wordAt(Random.nextInt(idx.size))
        }
        return@withContext scrabbleWords?.randomWord()
    }

    override fun close() {
        dictionary?.close()
    }
}
