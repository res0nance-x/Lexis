package r3.lexis.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import r3.lexis.R
import r3.lexis.data.WordLookupResult
import r3.lexis.data.WordStatus
import r3.lexis.dictionary.DictEntry
import r3.lexis.dictionary.EntryExtras
import r3.lexis.dictionary.ResolvedBase
import r3.lexis.dictionary.ResolvedWordResult
import r3.lexis.dictionary.SenseFlags
import r3.lexis.ui.theme.LexisThemeExtras

private const val SUMMARY_MAX_SENSES = 2

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordDefinitionCard(
    lookup: WordLookupResult,
    selectedVariantIndex: Int,
    expanded: Boolean,
    isBookmarked: Boolean,
    onSelectVariant: (Int) -> Unit,
    onToggleExpand: () -> Unit,
    onToggleBookmark: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onWordClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LexisThemeExtras.colors
    val hasEntries = lookup.entries.isNotEmpty()
    val safeIndex = selectedVariantIndex.coerceIn(0, (lookup.entries.size - 1).coerceAtLeast(0))
    val activeResult: ResolvedWordResult? = lookup.entries.getOrNull(safeIndex)
    val displayWord = activeResult?.core?.word ?: lookup.query

    val borderColor = when (lookup.status) {
        WordStatus.SCRABBLE_VALID -> semantic.scrabbleValid.copy(alpha = 0.45f)
        WordStatus.DICTIONARY_VALID -> MaterialTheme.colorScheme.outlineVariant
        WordStatus.NOT_FOUND -> semantic.wordInvalid.copy(alpha = 0.45f)
        WordStatus.EMPTY -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayWord,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val firstIpa = activeResult?.core?.entries
                            ?.firstOrNull { it.ipas.isNotEmpty() }
                            ?.ipas
                            ?.firstOrNull()
                        if (!firstIpa.isNullOrBlank()) {
                            Text(
                                text = firstIpa,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.SansSerif),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }

                    IconButton(onClick = { onSpeak(displayWord) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_volume_up),
                            contentDescription = "Pronounce $displayWord",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = { onToggleBookmark(displayWord) }) {
                        Icon(
                            painter = painterResource(
                                if (isBookmarked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark_outline
                            ),
                            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark $displayWord",
                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Status pill + optional tile score
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    when (lookup.status) {
                        WordStatus.SCRABBLE_VALID -> {
                            StatusPill(
                                text = if (lookup.tileScore != null) {
                                    "Scrabble valid · ${lookup.tileScore} pts"
                                } else {
                                    "Scrabble valid"
                                },
                                background = semantic.scrabbleValidContainer,
                                contentColor = semantic.scrabbleValid
                            )
                        }
                        WordStatus.DICTIONARY_VALID -> {
                            StatusPill(
                                text = "Dictionary word · Not in Scrabble",
                                background = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> Unit
                    }
                }

                // Case variant selector (e.g. "polish" / "Polish")
                if (lookup.entries.size > 1) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        lookup.entries.forEachIndexed { idx, variant ->
                            val selected = idx == safeIndex
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectVariant(idx) }
                            ) {
                                Text(
                                    text = variant.core.word,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Body
            if (!hasEntries) {
                if (lookup.status == WordStatus.SCRABBLE_VALID) {
                    Text(
                        text = "Valid Scrabble word — no definition available in the dictionary.",
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    )
                }
                return@Column
            }

            val result = activeResult!!
            val totalPosCount = result.core.entries.size
            val totalSenseCount = result.core.entries.sumOf { it.senses.size }
            val hasExtras = result.extras?.entries?.any { it.hasDisplayableContent() } == true
            val canExpand = totalSenseCount > SUMMARY_MAX_SENSES ||
                totalPosCount > 1 ||
                hasExtras ||
                result.bases.size > 1

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (!expanded) {
                SummaryBody(
                    result = result,
                    onWordClick = onWordClick,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            } else {
                ExpandedBody(
                    result = result,
                    onWordClick = onWordClick,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }

            if (canExpand) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleExpand)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val label = if (expanded) {
                        "Show summary"
                    } else {
                        buildString {
                            append("Full entry")
                            val details = ArrayList<String>(3)
                            if (totalPosCount > 1) details.add("$totalPosCount parts of speech")
                            details.add(if (totalSenseCount == 1) "1 sense" else "$totalSenseCount senses")
                            if (hasExtras) details.add("etymology & more")
                            append(" · ")
                            append(details.joinToString(" · "))
                        }
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        painter = painterResource(
                            if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more
                        ),
                        contentDescription = if (expanded) "Collapse definition" else "Expand definition",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryBody(
    result: ResolvedWordResult,
    onWordClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Pick up to 2 concise senses, preferring the first entry that has a non-referral sense.
        var shown = 0
        val sortedEntries = result.core.entries
            .sortedByDescending { e -> e.senses.any { it.flags and SenseFlags.REFERRAL_MASK == 0 } }

        for (entry in sortedEntries) {
            if (shown >= SUMMARY_MAX_SENSES) break
            val nonReferral = entry.senses.filter { it.flags and SenseFlags.REFERRAL_MASK == 0 }
            val candidates = if (nonReferral.isNotEmpty()) nonReferral else entry.senses
            val takeCount = (SUMMARY_MAX_SENSES - shown).coerceAtMost(candidates.size)
            val chosen = candidates.take(takeCount)
            if (chosen.isEmpty()) continue

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = entry.pos.label,
                    style = MaterialTheme.typography.labelMedium.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.primary
                )
                for (sense in chosen) {
                    Text(
                        text = sense.gloss,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            shown += chosen.size
        }

        // If the primary senses are referrals (e.g. "running" -> "present participle of run"),
        // inline the first resolved base word gloss right away so the summary is actually useful.
        val hasDirectSense = result.core.entries.any { e ->
            e.senses.any { it.flags and SenseFlags.REFERRAL_MASK == 0 }
        }
        if (!hasDirectSense && result.bases.isNotEmpty()) {
            BaseWordInline(
                base = result.bases.first(),
                onWordClick = onWordClick
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpandedBody(
    result: ResolvedWordResult,
    onWordClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val primaryIpa = result.core.entries.firstOrNull { it.ipas.isNotEmpty() }?.ipas?.firstOrNull()

        result.core.entries.forEachIndexed { idx, entry ->
            if (idx > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
            EntrySection(
                entry = entry,
                showIpa = entry.ipas.isNotEmpty() && (entry.ipas.size > 1 || entry.ipas.first() != primaryIpa)
            )
        }

        if (result.bases.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Base word definitions",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary
                )
                for (base in result.bases) {
                    BaseWordInline(base = base, onWordClick = onWordClick)
                }
            }
        }

        // Merge extras neatly across entries so the expanded view stays scannable.
        val extraEntries = result.extras?.entries.orEmpty()
        val etymologies = extraEntries.mapNotNull { ee ->
            ee.etymology?.takeIf { it.isNotBlank() }?.let { text ->
                val label = if (ee.etymologyNumber > 0) "${ee.pos.label} #${ee.etymologyNumber}" else ee.pos.label
                label to text
            }
        }.distinctBy { it.second }
        val forms = extraEntries.flatMap { it.forms }.distinct()
        val synonyms = extraEntries.flatMap { it.synonyms }.distinct()
        val antonyms = extraEntries.flatMap { it.antonyms }.distinct()
        val rhymes = extraEntries.flatMap { it.rhymes }.distinct()
        val homophones = extraEntries.flatMap { it.homophones }.distinct()

        val hasAnyExtras = etymologies.isNotEmpty() || forms.isNotEmpty() ||
            synonyms.isNotEmpty() || antonyms.isNotEmpty() ||
            rhymes.isNotEmpty() || homophones.isNotEmpty()

        if (hasAnyExtras) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (etymologies.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Etymology",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        for ((label, text) in etymologies) {
                            if (etymologies.size > 1) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (synonyms.isNotEmpty()) {
                    WordChipSection(title = "Synonyms", words = synonyms, onWordClick = onWordClick)
                }
                if (antonyms.isNotEmpty()) {
                    WordChipSection(title = "Antonyms", words = antonyms, onWordClick = onWordClick)
                }
                if (homophones.isNotEmpty()) {
                    WordChipSection(title = "Homophones", words = homophones, onWordClick = onWordClick)
                }
                if (forms.isNotEmpty()) {
                    WordChipSection(title = "Forms", words = forms, onWordClick = onWordClick)
                }
                if (rhymes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Rhymes",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = rhymes.joinToString("  ·  "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntrySection(
    entry: DictEntry,
    showIpa: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (entry.etymologyNumber > 0) {
                    "${entry.pos.label} · ${entry.etymologyNumber}"
                } else {
                    entry.pos.label
                },
                style = MaterialTheme.typography.titleSmall.copy(fontStyle = FontStyle.Italic),
                color = MaterialTheme.colorScheme.primary
            )
            if (showIpa) {
                Text(
                    text = entry.ipas.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        entry.senses.forEachIndexed { idx, sense ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                if (entry.senses.size > 1) {
                    Text(
                        text = "${idx + 1}.",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .width(24.dp)
                            .padding(top = 2.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sense.gloss,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val labels = SenseFlags.toLabels(sense.flags)
                    if (labels.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            for (lbl in labels) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = lbl,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BaseWordInline(
    base: ResolvedBase,
    onWordClick: (String) -> Unit
) {
    val bestSense = base.matchedEntry.senses.firstOrNull {
        it.flags and SenseFlags.REFERRAL_MASK == 0
    } ?: base.matchedEntry.senses.firstOrNull() ?: return

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onWordClick(base.targetRecord.word) }
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = base.targetRecord.word,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Serif),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "(${base.matchedEntry.pos.label})",
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = bestSense.gloss,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordChipSection(
    title: String,
    words: List<String>,
    onWordClick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (w in words) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onWordClick(w) }
                ) {
                    Text(
                        text = w,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    background: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Box(
        modifier = Modifier
            .background(background, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor
        )
    }
}

private fun EntryExtras.hasDisplayableContent(): Boolean {
    return !etymology.isNullOrBlank() ||
        forms.isNotEmpty() ||
        synonyms.isNotEmpty() ||
        antonyms.isNotEmpty() ||
        rhymes.isNotEmpty() ||
        homophones.isNotEmpty()
}
