package r3.lexis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import r3.lexis.R
import r3.lexis.data.SearchResultItem
import r3.lexis.data.WordStatus
import r3.lexis.ui.components.WordDefinitionCard
import r3.lexis.ui.theme.LexisThemeExtras
import java.text.NumberFormat
import java.util.Locale

@Composable
fun LexisScreen(
    state: LexisUiState,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
    onSelectWord: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onToggleScrabbleOnly: () -> Unit,
    onSelectSearchMode: (SearchFilterMode) -> Unit,
    onToggleDefinitionExpanded: () -> Unit,
    onSelectVariant: (Int) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onClearRecent: () -> Unit,
    onRandomWord: () -> Unit,
    onSpeak: (String) -> Unit,
    onLoadMoreResults: () -> Unit
) {
    val semantic = LexisThemeExtras.colors
    val listState = rememberLazyListState()

    LaunchedEffect(state.scrollToTopSignal) {
        if (state.scrollToTopSignal > 0) {
            listState.scrollToItem(0)
        }
    }

    // Automatically pull the next page when scrolling near the end of paged results.
    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 15
        }
    }
    LaunchedEffect(shouldLoadMore, state.hasMoreResults, state.isLoadingMore, state.searchResults.size) {
        if (shouldLoadMore && state.hasMoreResults && !state.isLoadingMore) {
            onLoadMoreResults()
        }
    }

    // 3-state search bar color feedback:
    //   Green   = valid Scrabble word
    //   Neutral = valid dictionary word (not in Scrabble), or empty/wildcard
    //   Red     = not a word
    val accentColor = when {
        state.query.isBlank() || state.effectiveWildcard -> MaterialTheme.colorScheme.primary
        state.wordStatus == WordStatus.SCRABBLE_VALID -> semantic.scrabbleValid
        state.wordStatus == WordStatus.DICTIONARY_VALID -> MaterialTheme.colorScheme.primary
        state.wordStatus == WordStatus.NOT_FOUND -> semantic.wordInvalid
        else -> MaterialTheme.colorScheme.primary
    }

    val textColor = when {
        state.query.isBlank() || state.effectiveWildcard -> MaterialTheme.colorScheme.onSurface
        state.wordStatus == WordStatus.SCRABBLE_VALID -> semantic.scrabbleValid
        state.wordStatus == WordStatus.DICTIONARY_VALID -> MaterialTheme.colorScheme.onSurface
        state.wordStatus == WordStatus.NOT_FOUND -> semantic.wordInvalid
        else -> MaterialTheme.colorScheme.onSurface
    }

    val isBookmarked = state.lookupResult?.entries?.getOrNull(
        state.selectedVariantIndex.coerceIn(0, (state.lookupResult.entries.size - 1).coerceAtLeast(0))
    )?.core?.word?.let { word ->
        state.bookmarks.any { it.equals(word, ignoreCase = true) }
    } ?: state.bookmarks.any { it.equals(state.query.trim(), ignoreCase = true) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentWindowInsets = WindowInsets.systemBars,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Compact header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.backStack.isNotEmpty()) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "Back to ${state.backStack.last()}",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(12.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Lexis",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (state.backStack.isNotEmpty()) {
                        Text(
                            text = "Back to ${state.backStack.last()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                TextButton(onClick = onRandomWord) {
                    Icon(
                        painter = painterResource(R.drawable.ic_shuffle),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Random")
                }
            }

            // Search bar with 3-state tinting
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        text = if (state.scrabbleOnly) "Search Scrabble words…" else "Search words, or use * and ?",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        tint = if (state.query.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = onClearQuery) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Clear search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textColor,
                    unfocusedTextColor = textColor,
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = if (state.query.isBlank()) {
                        MaterialTheme.colorScheme.outline
                    } else {
                        accentColor.copy(alpha = 0.65f)
                    },
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    cursorColor = accentColor
                ),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // Filter & search mode strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = state.scrabbleOnly,
                    onClick = onToggleScrabbleOnly,
                    label = { Text("Scrabble only") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = semantic.scrabbleValidContainer,
                        selectedLabelColor = semantic.scrabbleValid
                    )
                )

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )

                if (state.effectiveWildcard) {
                    FilterChip(
                        selected = true,
                        onClick = {},
                        label = { Text("Wildcard (* ?)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }

                for (mode in SearchFilterMode.entries) {
                    val isSelected = !state.effectiveWildcard && state.searchMode == mode
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectSearchMode(mode) },
                        enabled = !state.effectiveWildcard,
                        label = { Text(mode.label) }
                    )
                }
            }

            // Subtle progress line while full search index loads or error banner
            if (!state.loadState.searchReady && state.loadState.errorMessage == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            } else if (state.loadState.errorMessage != null) {
                Text(
                    text = state.loadState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = semantic.wordInvalid,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(2.dp))
            }

            // Main scrollable body
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                if (state.query.isBlank()) {
                    item(key = "home") {
                        DiscoveryHome(
                            bookmarks = state.bookmarks,
                            recentWords = state.recentWords,
                            searchReady = state.loadState.searchReady,
                            scrabbleReady = state.loadState.scrabbleReady,
                            onWordClick = onSelectWord,
                            onClearRecent = onClearRecent,
                            onTryQuery = onQueryChange
                        )
                    }
                } else {
                    // Definition summary / expanded card right at the top
                    val lookup = state.lookupResult
                    if (lookup != null && !state.effectiveWildcard &&
                        (lookup.status == WordStatus.SCRABBLE_VALID || lookup.status == WordStatus.DICTIONARY_VALID)
                    ) {
                        item(key = "definition_card") {
                            WordDefinitionCard(
                                lookup = lookup,
                                selectedVariantIndex = state.selectedVariantIndex,
                                expanded = state.isDefinitionExpanded,
                                isBookmarked = isBookmarked,
                                onSelectVariant = onSelectVariant,
                                onToggleExpand = onToggleDefinitionExpanded,
                                onToggleBookmark = onToggleBookmark,
                                onSpeak = onSpeak,
                                onWordClick = onSelectWord,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                    } else if (!state.effectiveWildcard && state.wordStatus == WordStatus.NOT_FOUND) {
                        item(key = "not_found_banner") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = semantic.wordInvalidContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                            ) {
                                Text(
                                    text = "“${state.query.trim()}” is not a recognized word",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = semantic.wordInvalid,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    // Automatic fuzzy fallback when prefix returns no matches
                    if (state.didYouMean.isNotEmpty()) {
                        item(key = "did_you_mean") {
                            DidYouMeanSection(
                                items = state.didYouMean,
                                onSelectWord = onSelectWord
                            )
                        }
                    }

                    // Browse list header & items (virtualized unlimited prefix OR paged/ranked list)
                    val virtualPrefix = state.virtualPrefixResults
                    val totalDisplayedCount = virtualPrefix?.count ?: state.searchResults.size

                    if (totalDisplayedCount > 0) {
                        item(key = "results_header") {
                            val headerLabel = buildResultsHeader(state, totalDisplayedCount)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = headerLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!state.loadState.searchReady && !state.scrabbleOnly) {
                                    Text(
                                        text = "Loading full index…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (virtualPrefix != null) {
                            items(
                                count = virtualPrefix.count,
                                key = { index -> "vp_$index" }
                            ) { index ->
                                val item = virtualPrefix.get(index)
                                WordBrowseRow(
                                    item = item,
                                    onClick = { onSelectWord(item.word) }
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    thickness = 0.5.dp
                                )
                            }
                        } else {
                            items(
                                items = state.searchResults,
                                key = { "${it.word}|${it.matchKind}" }
                            ) { item ->
                                WordBrowseRow(
                                    item = item,
                                    onClick = { onSelectWord(item.word) }
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    thickness = 0.5.dp
                                )
                            }

                            if (state.isLoadingMore) {
                                item(key = "loading_more") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Loading more…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    } else if (!state.isSearching && state.didYouMean.isEmpty()) {
                        item(key = "no_matches") {
                            val message = if (state.searchMode == SearchFilterMode.SOUNDS_LIKE && !state.loadState.searchReady) {
                                "Phonetic search is still loading — try again in a moment."
                            } else {
                                "No matching words found."
                            }
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WordBrowseRow(
    item: SearchResultItem,
    onClick: () -> Unit
) {
    val semantic = LexisThemeExtras.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 5.5.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.word,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (item.isScrabble) FontWeight.Medium else FontWeight.Normal
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.matchKind != "prefix" && item.matchKind != "exact") {
                Text(
                    text = item.matchKind,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (item.isScrabble) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = semantic.tileBadge,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Text(
                    text = item.tileScore?.toString() ?: "S",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif
                    ),
                    color = semantic.tileBadgeText,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DidYouMeanSection(
    items: List<SearchResultItem>,
    onSelectWord: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Did you mean?",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (hit in items) {
                AssistChip(
                    onClick = { onSelectWord(hit.word) },
                    label = {
                        Text(
                            text = if (hit.isScrabble && hit.tileScore != null) {
                                "${hit.word} · ${hit.tileScore}"
                            } else {
                                hit.word
                            }
                        )
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoveryHome(
    bookmarks: List<String>,
    recentWords: List<String>,
    searchReady: Boolean,
    scrabbleReady: Boolean,
    onWordClick: (String) -> Unit,
    onClearRecent: () -> Unit,
    onTryQuery: (String) -> Unit
) {
    val semantic = LexisThemeExtras.colors

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        if (bookmarks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_bookmark_filled),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Bookmarks",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (word in bookmarks) {
                        AssistChip(
                            onClick = { onWordClick(word) },
                            label = { Text(word) }
                        )
                    }
                }
            }
        }

        if (recentWords.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Recent",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    TextButton(
                        onClick = onClearRecent,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Clear", style = MaterialTheme.typography.labelMedium)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (word in recentWords) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onWordClick(word) }
                        ) {
                            Text(
                                text = word,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // Compact legend & search tips
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Color Guide",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                LegendRow(color = semantic.scrabbleValid, label = "Valid Scrabble word (with tile score badge)")
                LegendRow(color = MaterialTheme.colorScheme.primary, label = "Dictionary word — not playable in Scrabble")
                LegendRow(color = semantic.wordInvalid, label = "Not a recognized word")

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 2.dp)
                )

                Text(
                    text = "Search Tips",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Type to browse prefixes live. Use * for any letters or ? for a single letter, or switch to Contains, Fuzzy, or Sounds like.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(onClick = { onTryQuery("q*z") }, label = { Text("Try q*z") })
                    AssistChip(onClick = { onTryQuery("?at") }, label = { Text("Try ?at") })
                    AssistChip(onClick = { onTryQuery("set") }, label = { Text("Try set") })
                }

                if (!searchReady || !scrabbleReady) {
                    Text(
                        text = "Loading offline dictionary index…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendRow(
    color: androidx.compose.ui.graphics.Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, RoundedCornerShape(999.dp))
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun buildResultsHeader(state: LexisUiState, count: Int): String {
    val formatted = NumberFormat.getIntegerInstance(Locale.getDefault()).format(count)
    val countText = if (state.hasMoreResults) "$formatted+" else formatted
    val q = state.query.trim()
    val scope = if (state.scrabbleOnly) "Scrabble " else ""
    return when {
        state.effectiveWildcard -> "${scope}Matches '$q' ($countText)"
        state.searchMode == SearchFilterMode.CONTAINS -> "${scope}Contains '$q' ($countText)"
        state.searchMode == SearchFilterMode.FUZZY -> "${scope}Close to '$q' ($countText)"
        state.searchMode == SearchFilterMode.SOUNDS_LIKE -> "${scope}Sounds like '$q' ($countText)"
        else -> "${scope}Starts with '$q' ($countText)"
    }
}
