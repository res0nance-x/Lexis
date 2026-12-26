package r3.lexis.dictionary

import java.text.Normalizer
import java.util.Locale

/**
 * Compact 1-byte Part-of-Speech identifier covering English Wiktionary headings.
 * Ord/code values are persisted in the binary format — only append new entries at the end.
 *
 * Adapted from WikiExtract's zero-dependency dictionary reader.
 */
enum class Pos(val code: Byte, val label: String) {
    NOUN(1, "Noun"),
    PROPER_NOUN(2, "Proper noun"),
    VERB(3, "Verb"),
    ADJECTIVE(4, "Adjective"),
    ADVERB(5, "Adverb"),
    PRONOUN(6, "Pronoun"),
    PREPOSITION(7, "Preposition"),
    CONJUNCTION(8, "Conjunction"),
    INTERJECTION(9, "Interjection"),
    DETERMINER(10, "Determiner"),
    ARTICLE(11, "Article"),
    NUMERAL(12, "Numeral"),
    PARTICLE(13, "Particle"),
    PHRASE(14, "Phrase"),
    PREPOSITIONAL_PHRASE(15, "Prepositional phrase"),
    PROVERB(16, "Proverb"),
    IDIOM(17, "Idiom"),
    CONTRACTION(18, "Contraction"),
    PREFIX(19, "Prefix"),
    SUFFIX(20, "Suffix"),
    INFIX(21, "Infix"),
    INTERFIX(22, "Interfix"),
    CIRCUMFIX(23, "Circumfix"),
    AFFIX(24, "Affix"),
    COMBINING_FORM(25, "Combining form"),
    SYMBOL(26, "Symbol"),
    CHARACTER(27, "Character"),
    PUNCTUATION(28, "Punctuation"),
    POSTPOSITION(29, "Postposition"),
    CIRCUMPOSITION(30, "Circumposition"),
    ABBREVIATION(31, "Abbreviation"),
    INITIALISM(32, "Initialism"),
    ACRONYM(33, "Acronym"),
    ROOT(34, "Root"),
    SYLLABLE(35, "Syllable"),
    PARTICIPLE(36, "Participle"),
    CLASSIFIER(37, "Classifier"),
    OTHER(127, "Other");

    companion object {
        private val byCode = HashMap<Byte, Pos>(Pos.entries.size * 2).apply {
            for (p in Pos.entries) put(p.code, p)
        }

        fun fromCode(code: Byte): Pos = byCode[code] ?: OTHER
    }
}

/**
 * Compact 16-bit sense flags derived from Kaikki/wiktextract `tags`.
 */
object SenseFlags {
    const val OBSOLETE: Int     = 1 shl 0
    const val ARCHAIC: Int      = 1 shl 1
    const val DATED: Int        = 1 shl 2
    const val HISTORICAL: Int   = 1 shl 3
    const val RARE: Int         = 1 shl 4
    const val SLANG: Int        = 1 shl 5
    const val INFORMAL: Int     = 1 shl 6
    const val COLLOQUIAL: Int   = 1 shl 7
    const val FORMAL: Int       = 1 shl 8
    const val VULGAR: Int       = 1 shl 9
    const val OFFENSIVE: Int    = 1 shl 10
    const val DIALECTAL: Int    = 1 shl 11
    const val MISSPELLING: Int  = 1 shl 12
    const val FORM_OF: Int      = 1 shl 13
    const val ALT_OF: Int       = 1 shl 14
    const val ABBREVIATION: Int = 1 shl 15

    const val REFERRAL_MASK: Int = FORM_OF or ALT_OF or MISSPELLING

    fun toLabels(mask: Int): List<String> {
        if (mask == 0) return emptyList()
        val out = ArrayList<String>(4)
        if (mask and OBSOLETE != 0) out.add("obsolete")
        if (mask and ARCHAIC != 0) out.add("archaic")
        if (mask and DATED != 0) out.add("dated")
        if (mask and HISTORICAL != 0) out.add("historical")
        if (mask and RARE != 0) out.add("rare")
        if (mask and SLANG != 0) out.add("slang")
        if (mask and INFORMAL != 0) out.add("informal")
        if (mask and COLLOQUIAL != 0) out.add("colloquial")
        if (mask and FORMAL != 0) out.add("formal")
        if (mask and VULGAR != 0) out.add("vulgar")
        if (mask and OFFENSIVE != 0) out.add("offensive")
        if (mask and DIALECTAL != 0) out.add("dialectal")
        if (mask and MISSPELLING != 0) out.add("misspelling")
        if (mask and FORM_OF != 0) out.add("form of")
        if (mask and ALT_OF != 0) out.add("alt of")
        if (mask and ABBREVIATION != 0) out.add("abbr.")
        return out
    }
}

data class DictSense(
    val gloss: String,
    val flags: Int = 0
)

data class DictEntry(
    val pos: Pos,
    val etymologyNumber: Int = 0,
    val ipas: List<String> = emptyList(),
    val senses: List<DictSense> = emptyList()
)

data class WordRecord(
    val word: String,
    val isScrabble: Boolean,
    val entries: List<DictEntry>
)

data class EntryExtras(
    val pos: Pos,
    val etymologyNumber: Int = 0,
    val etymology: String? = null,
    val forms: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
    val rhymes: List<String> = emptyList(),
    val homophones: List<String> = emptyList(),
    val relatedForms: List<String> = emptyList()
)

data class WordExtras(
    val word: String,
    val entries: List<EntryExtras>
)

data class FullWordResult(
    val core: WordRecord,
    val extras: WordExtras?
)

data class ResolvedBase(
    val referringPos: Pos,
    val targetRecord: WordRecord,
    val matchedEntry: DictEntry
)

data class ResolvedWordResult(
    val core: WordRecord,
    val extras: WordExtras?,
    val bases: List<ResolvedBase>
)

enum class SearchMode {
    EXACT_NORMALIZED,
    PREFIX,
    WILDCARD,
    SUBSTRING,
    FUZZY
}

data class SearchHit(
    val word: String,
    val isScrabble: Boolean,
    val score: Int,
    val matchKind: String
)

object TextNormalizer {
    private val combiningMarks = Regex("\\p{InCombiningDiacriticalMarks}+")

    /**
     * Loose lookup key: NFD-strips diacritics, lowercases, replaces apostrophes/hyphens/underscores
     * with spaces (preserving letters/digits), collapses whitespace.
     * Fast-paths already-normalized ASCII strings with zero allocations.
     */
    fun normalizeKey(input: String): String {
        if (input.isEmpty()) return ""
        if (isAlreadyNormalized(input)) return input

        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        if (isAlreadyNormalized(trimmed)) return trimmed

        val decomposed = if (needsUnicodeFold(trimmed)) {
            combiningMarks.replace(Normalizer.normalize(trimmed, Normalizer.Form.NFD), "")
        } else {
            trimmed
        }
        val sb = StringBuilder(decomposed.length)
        var lastWasSpace = true
        for (ch in decomposed) {
            val lower = ch.lowercaseChar()
            if (lower.isLetterOrDigit()) {
                sb.append(lower)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        }
        val result = sb.toString().trim()
        return result.ifEmpty { trimmed.lowercase(Locale.ROOT) }
    }

    private fun isAlreadyNormalized(s: String): Boolean {
        val len = s.length
        if (len == 0) return true
        if (s[0] == ' ' || s[len - 1] == ' ') return false
        var prevSpace = false
        for (i in 0 until len) {
            val c = s[i]
            when {
                c in 'a'..'z' || c in '0'..'9' -> prevSpace = false
                c == ' ' -> {
                    if (prevSpace) return false
                    prevSpace = true
                }
                else -> return false
            }
        }
        return true
    }

    private fun needsUnicodeFold(s: String): Boolean {
        for (ch in s) {
            if (ch.code > 127) return true
        }
        return false
    }
}
