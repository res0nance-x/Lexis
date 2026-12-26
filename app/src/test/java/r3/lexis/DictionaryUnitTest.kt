package r3.lexis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import r3.lexis.dictionary.Dictionary
import r3.lexis.dictionary.ScrabbleWordList
import r3.lexis.dictionary.SearchMode
import r3.lexis.dictionary.TextNormalizer
import java.io.File
import java.io.FileInputStream

class DictionaryUnitTest {

    private fun assetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets")
        )
        return candidates.first { it.exists() }
    }

    @Test
    fun textNormalizer_fastPathAndFolding() {
        val plain = "aardvark"
        assertTrue(TextNormalizer.normalizeKey(plain) === plain)
        assertEquals("naive cafe", TextNormalizer.normalizeKey("Naïve café!"))
        assertEquals("rock n roll", TextNormalizer.normalizeKey("rock'n'roll"))
        assertEquals("", TextNormalizer.normalizeKey("   "))
    }

    @Test
    fun scrabbleWordList_scoresAndLookups() {
        assertEquals(22, ScrabbleWordList.tileScore("QUIZ"))
        assertEquals(22, ScrabbleWordList.tileScore("quiz"))
        assertEquals(11, ScrabbleWordList.tileScore("za"))
        assertNull(ScrabbleWordList.tileScore("a-b"))

        val wordsFile = File(assetsDir(), Dictionary.SCRABBLE_WORDS_FILE_NAME)
        val list = FileInputStream(wordsFile).use { ScrabbleWordList.load(it) }
        assertTrue("Expected ~279k Scrabble words, got ${list.size}", list.size > 270_000)
        assertTrue(list.contains("AA"))
        assertTrue(list.contains("qi"))
        assertTrue(list.contains("QUIZ"))
        assertFalse(list.contains("notawordxyz"))

        val wildcard = list.wildcardSearch("q*z", limit = 20)
        assertTrue(wildcard.any { it.word == "quiz" })

        val prefix = list.prefixSearch("qz", limit = 10)
        assertTrue(prefix.isEmpty())

        val sRange = list.prefixRange("s")
        assertTrue("Expected >20k Scrabble 's' words, got ${sRange.count()}", sRange.count() > 20_000)
        assertTrue(list.wordAt(sRange.first).startsWith("s"))
        assertTrue(list.wordAt(sRange.last).startsWith("s"))

        val p1 = list.substringSearchPaged("zz", startIndex = 0, limit = 50)
        assertEquals(50, p1.hits.size)
        assertTrue(p1.hasMore)
        val p2 = list.substringSearchPaged("zz", startIndex = p1.nextIndex, limit = 50)
        assertTrue(p2.hits.isNotEmpty())
        assertTrue(p1.hits.map { it.word }.intersect(p2.hits.map { it.word }.toSet()).isEmpty())
    }

    @Test
    fun searchStore_virtualPrefixAndPagination() {
        val dir = assetsDir()
        val index = r3.lexis.dictionary.SearchStore.Index.load(File(dir, r3.lexis.dictionary.Dictionary.SEARCH_FILE_NAME))
        val setRange = index.prefixRange("set")
        assertTrue("Expected >100 'set' entries, got ${setRange.count()}", setRange.count() > 100)
        assertTrue(TextNormalizer.normalizeKey(index.wordAt(setRange.first)).startsWith("set"))
        assertTrue(TextNormalizer.normalizeKey(index.wordAt(setRange.last)).startsWith("set"))
        if (setRange.last + 1 < index.size) {
            assertFalse(TextNormalizer.normalizeKey(index.wordAt(setRange.last + 1)).startsWith("set"))
        }

        val w1 = index.wildcardSearchPaged("q*z", startIndex = 0, limit = 10)
        assertEquals(10, w1.hits.size)
        assertTrue(w1.hasMore)
        val w2 = index.wildcardSearchPaged("q*z", startIndex = w1.nextIndex, limit = 10)
        assertTrue(w2.hits.isNotEmpty())
        assertTrue(w1.hits.map { it.word }.intersect(w2.hits.map { it.word }.toSet()).isEmpty())
    }

    @Test
    fun dictionary_realAssetsLookupAndSearch() {
        val dir = assetsDir()
        Dictionary.open(dir, includeExtras = true, includeSearch = true).use { dict ->
            assertTrue("Expected >1M headwords", dict.headwordCount > 1_000_000)

            val setResults = dict.lookupResolved("set")
            assertTrue(setResults.isNotEmpty())
            val setSenseCount = setResults.first().core.entries.sumOf { it.senses.size }
            assertTrue("Expected 'set' to have many senses, got $setSenseCount", setSenseCount > 20)

            val polishResults = dict.lookup("polish")
            assertTrue(polishResults.any { it.word == "polish" })
            assertTrue(polishResults.any { it.word == "Polish" })

            val running = dict.lookupResolved("running")
            assertTrue(running.isNotEmpty())
            assertTrue("Expected resolved base for 'running'", running.first().bases.isNotEmpty())

            val extras = dict.getExtras("knight")
            assertTrue(extras.isNotEmpty())
            assertTrue(extras.first().entries.any { !it.etymology.isNullOrBlank() })

            val wildcard = dict.searchLoose("q*z", SearchMode.WILDCARD, limit = 20, scrabbleOnly = true)
            assertTrue(wildcard.any { it.word.equals("quiz", ignoreCase = true) })

            val sounds = dict.soundsLike("colonel", limit = 20)
            assertNotNull(sounds)
            assertTrue(sounds.any { it.word.equals("kernel", ignoreCase = true) })
        }
    }
}
