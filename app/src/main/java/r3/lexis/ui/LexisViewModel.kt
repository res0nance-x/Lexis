package r3.lexis.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import r3.lexis.data.DictionaryLoadState
import r3.lexis.data.DictionaryRepository
import r3.lexis.data.SearchResultItem
import r3.lexis.data.UserPrefsStore
import r3.lexis.data.VirtualPrefixList
import r3.lexis.data.WordLookupResult
import r3.lexis.data.WordStatus
import r3.lexis.dictionary.SearchMode
import r3.lexis.dictionary.TextNormalizer

enum class SearchFilterMode(val label: String) {
    PREFIX("Prefix"),
    CONTAINS("Contains"),
    FUZZY("Fuzzy"),
    SOUNDS_LIKE("Sounds like")
}

data class LexisUiState(
    val query: String = "",
    val scrabbleOnly: Boolean = false,
    val searchMode: SearchFilterMode = SearchFilterMode.PREFIX,
    val effectiveWildcard: Boolean = false,
    val loadState: DictionaryLoadState = DictionaryLoadState(),
    val wordStatus: WordStatus = WordStatus.EMPTY,
    val lookupResult: WordLookupResult? = null,
    val selectedVariantIndex: Int = 0,
    val isDefinitionExpanded: Boolean = false,
    val virtualPrefixResults: VirtualPrefixList? = null,
    val searchResults: List<SearchResultItem> = emptyList(),
    val hasMoreResults: Boolean = false,
    val isLoadingMore: Boolean = false,
    val didYouMean: List<SearchResultItem> = emptyList(),
    val isSearching: Boolean = false,
    val backStack: List<String> = emptyList(),
    val recentWords: List<String> = emptyList(),
    val bookmarks: List<String> = emptyList(),
    val scrollToTopSignal: Int = 0
)

class LexisViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DictionaryRepository(application)
    private val prefs = UserPrefsStore(application)

    private val _uiState = MutableStateFlow(
        LexisUiState(
            recentWords = prefs.loadRecent(),
            bookmarks = prefs.loadBookmarks()
        )
    )
    val uiState: StateFlow<LexisUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var nextPageCursor: Int = 0
    private var pagedQueryKey: String = ""

    init {
        viewModelScope.launch {
            var prevScrabbleReady = false
            var prevSearchReady = false
            var prevCoreReady = false
            repository.loadState.collect { load ->
                _uiState.update { it.copy(loadState = load) }
                val newlyReady = (load.coreReady && !prevCoreReady) ||
                    (load.scrabbleReady && !prevScrabbleReady) ||
                    (load.searchReady && !prevSearchReady)
                prevCoreReady = load.coreReady
                prevScrabbleReady = load.scrabbleReady
                prevSearchReady = load.searchReady
                if (newlyReady && _uiState.value.query.isNotBlank()) {
                    executeSearch(debounceMs = 0L, recordRecent = false)
                }
            }
        }
        viewModelScope.launch {
            repository.initialize()
        }
    }

    fun onQueryChange(newQuery: String) {
        val trimmed = newQuery
        val hasWild = trimmed.contains('*') || trimmed.contains('?')
        _uiState.update {
            it.copy(
                query = trimmed,
                effectiveWildcard = hasWild,
                selectedVariantIndex = 0,
                isDefinitionExpanded = false
            )
        }
        val delayMs = when {
            trimmed.isBlank() -> 0L
            hasWild -> 140L
            _uiState.value.searchMode == SearchFilterMode.PREFIX -> 35L
            else -> 180L
        }
        executeSearch(debounceMs = delayMs, recordRecent = false)
    }

    fun onClearQuery() {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        nextPageCursor = 0
        pagedQueryKey = ""
        _uiState.update {
            it.copy(
                query = "",
                effectiveWildcard = false,
                wordStatus = WordStatus.EMPTY,
                lookupResult = null,
                selectedVariantIndex = 0,
                isDefinitionExpanded = false,
                virtualPrefixResults = null,
                searchResults = emptyList(),
                hasMoreResults = false,
                isLoadingMore = false,
                didYouMean = emptyList(),
                isSearching = false,
                backStack = emptyList()
            )
        }
    }

    fun onSelectWord(word: String, pushCurrentToBackStack: Boolean = true) {
        val cleaned = word.trim()
        if (cleaned.isEmpty()) return
        val current = _uiState.value
        val currentExact = current.lookupResult?.query?.takeIf {
            current.wordStatus == WordStatus.SCRABBLE_VALID || current.wordStatus == WordStatus.DICTIONARY_VALID
        }
        val newStack = if (
            pushCurrentToBackStack &&
            !currentExact.isNullOrBlank() &&
            !currentExact.equals(cleaned, ignoreCase = true)
        ) {
            (current.backStack + currentExact).takeLast(20)
        } else {
            current.backStack
        }
        val updatedRecent = prefs.addRecent(cleaned)
        _uiState.update {
            it.copy(
                query = cleaned,
                effectiveWildcard = cleaned.contains('*') || cleaned.contains('?'),
                selectedVariantIndex = 0,
                isDefinitionExpanded = false,
                backStack = newStack,
                recentWords = updatedRecent,
                scrollToTopSignal = it.scrollToTopSignal + 1
            )
        }
        executeSearch(debounceMs = 0L, recordRecent = false)
    }

    fun onNavigateBack(): Boolean {
        val stack = _uiState.value.backStack
        if (stack.isEmpty()) return false
        val previous = stack.last()
        _uiState.update {
            it.copy(
                query = previous,
                effectiveWildcard = previous.contains('*') || previous.contains('?'),
                selectedVariantIndex = 0,
                isDefinitionExpanded = false,
                backStack = stack.dropLast(1),
                scrollToTopSignal = it.scrollToTopSignal + 1
            )
        }
        executeSearch(debounceMs = 0L, recordRecent = false)
        return true
    }

    fun onToggleScrabbleOnly() {
        _uiState.update { it.copy(scrabbleOnly = !it.scrabbleOnly) }
        if (_uiState.value.query.isNotBlank()) {
            executeSearch(debounceMs = 0L, recordRecent = false)
        }
    }

    fun onSelectSearchMode(mode: SearchFilterMode) {
        if (_uiState.value.searchMode == mode) return
        _uiState.update { it.copy(searchMode = mode) }
        if (_uiState.value.query.isNotBlank()) {
            executeSearch(debounceMs = 0L, recordRecent = false)
        }
    }

    fun onToggleDefinitionExpanded() {
        _uiState.update { it.copy(isDefinitionExpanded = !it.isDefinitionExpanded) }
    }

    fun onSelectVariant(index: Int) {
        _uiState.update { it.copy(selectedVariantIndex = index) }
    }

    fun onSubmitSearch() {
        val q = _uiState.value.query.trim()
        if (q.isEmpty()) return
        val status = _uiState.value.wordStatus
        if (status == WordStatus.SCRABBLE_VALID || status == WordStatus.DICTIONARY_VALID) {
            val updated = prefs.addRecent(q)
            _uiState.update { it.copy(recentWords = updated) }
        } else {
            executeSearch(debounceMs = 0L, recordRecent = true)
        }
    }

    fun onToggleBookmark(word: String) {
        val updated = prefs.toggleBookmark(word)
        _uiState.update { it.copy(bookmarks = updated) }
    }

    fun onClearRecent() {
        _uiState.update { it.copy(recentWords = prefs.clearRecent()) }
    }

    fun onRandomWord() {
        viewModelScope.launch {
            val picked = repository.randomWord(_uiState.value.scrabbleOnly) ?: return@launch
            onSelectWord(picked, pushCurrentToBackStack = true)
        }
    }

    fun onLoadMoreResults() {
        val snapshot = _uiState.value
        if (!snapshot.hasMoreResults || snapshot.isLoadingMore || snapshot.isSearching) return
        if (snapshot.virtualPrefixResults != null) return

        val query = snapshot.query.trim()
        if (query.isEmpty()) return
        val hasWildcard = query.contains('*') || query.contains('?')
        val mode = when {
            hasWildcard -> SearchMode.WILDCARD
            snapshot.searchMode == SearchFilterMode.CONTAINS -> SearchMode.SUBSTRING
            else -> return
        }
        val expectedKey = "$query|${snapshot.scrabbleOnly}|$mode"
        if (expectedKey != pagedQueryKey) return
        val cursor = nextPageCursor

        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val page = repository.searchPaged(
                query = query,
                mode = mode,
                scrabbleOnly = snapshot.scrabbleOnly,
                startIndex = cursor,
                limit = PAGE_SIZE
            )
            // Guard against query changing while scanning
            if (pagedQueryKey != expectedKey) return@launch
            nextPageCursor = page.nextCursor
            _uiState.update { current ->
                current.copy(
                    searchResults = current.searchResults + page.items,
                    hasMoreResults = page.hasMore,
                    isLoadingMore = false
                )
            }
        }
    }

    private fun executeSearch(debounceMs: Long, recordRecent: Boolean) {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        nextPageCursor = 0
        val snapshot = _uiState.value
        val query = snapshot.query.trim()
        if (query.isEmpty()) {
            pagedQueryKey = ""
            _uiState.update {
                it.copy(
                    wordStatus = WordStatus.EMPTY,
                    lookupResult = null,
                    virtualPrefixResults = null,
                    searchResults = emptyList(),
                    hasMoreResults = false,
                    isLoadingMore = false,
                    didYouMean = emptyList(),
                    isSearching = false
                )
            }
            return
        }

        val hasWildcard = query.contains('*') || query.contains('?')
        val mode = snapshot.searchMode
        val scrabbleOnly = snapshot.scrabbleOnly

        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, isLoadingMore = false) }
            if (debounceMs > 0L) delay(debounceMs)

            val lookup = repository.lookupWord(query)

            // Update exact match status right away so the search bar color feels instantaneous!
            _uiState.update {
                val safeVariant = it.selectedVariantIndex.coerceIn(0, (lookup.entries.size - 1).coerceAtLeast(0))
                it.copy(
                    wordStatus = lookup.status,
                    lookupResult = lookup,
                    selectedVariantIndex = safeVariant
                )
            }

            if (recordRecent && (lookup.status == WordStatus.SCRABBLE_VALID || lookup.status == WordStatus.DICTIONARY_VALID)) {
                _uiState.update { it.copy(recentWords = prefs.addRecent(query)) }
            }

            // 1. PREFIX mode: zero-copy virtualized range over ALL matching words!
            if (!hasWildcard && mode == SearchFilterMode.PREFIX) {
                pagedQueryKey = ""
                val virtual = repository.prefixVirtual(query, scrabbleOnly)
                val normQ = TextNormalizer.normalizeKey(query)
                val fallback = if (
                    lookup.status == WordStatus.NOT_FOUND &&
                    virtual.count == 0 &&
                    snapshot.loadState.searchReady
                ) {
                    repository.fuzzySuggestions(query, scrabbleOnly, limit = 12)
                        .filterNot { TextNormalizer.normalizeKey(it.word) == normQ }
                } else {
                    emptyList()
                }
                _uiState.update {
                    it.copy(
                        virtualPrefixResults = virtual,
                        searchResults = emptyList(),
                        hasMoreResults = false,
                        didYouMean = fallback,
                        isSearching = false
                    )
                }
                return@launch
            }

            // 2. WILDCARD / CONTAINS: cursor-paged infinite scrolling
            if (hasWildcard || mode == SearchFilterMode.CONTAINS) {
                val engineMode = if (hasWildcard) SearchMode.WILDCARD else SearchMode.SUBSTRING
                pagedQueryKey = "$query|$scrabbleOnly|$engineMode"
                val page = repository.searchPaged(
                    query = query,
                    mode = engineMode,
                    scrabbleOnly = scrabbleOnly,
                    startIndex = 0,
                    limit = PAGE_SIZE
                )
                nextPageCursor = page.nextCursor
                _uiState.update {
                    it.copy(
                        virtualPrefixResults = null,
                        searchResults = page.items,
                        hasMoreResults = page.hasMore,
                        didYouMean = emptyList(),
                        isSearching = false
                    )
                }
                return@launch
            }

            // 3. FUZZY / SOUNDS_LIKE: globally ranked results with generous cap
            pagedQueryKey = ""
            val hits = repository.search(
                query = query,
                mode = if (mode == SearchFilterMode.FUZZY) SearchMode.FUZZY else SearchMode.PREFIX,
                scrabbleOnly = scrabbleOnly,
                soundsLike = mode == SearchFilterMode.SOUNDS_LIKE,
                limit = RANKED_SEARCH_LIMIT
            )

            _uiState.update {
                it.copy(
                    virtualPrefixResults = null,
                    searchResults = hits,
                    hasMoreResults = false,
                    didYouMean = emptyList(),
                    isSearching = false
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        repository.close()
    }

    companion object {
        private const val PAGE_SIZE = 150
        private const val RANKED_SEARCH_LIMIT = 250
    }
}
