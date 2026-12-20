package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.data.reader.ReadingAssistance
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyAccessTest {

    @Test
    fun sentenceQuotaIsAtomicAndPersistsUntilLocalMidnight() = runBlocking {
        val prefs = InMemoryPreferences()
        val first = SettingsRepository(prefs)
        val day1 = 20_000L
        val day2 = 20_001L
        assertFalse(first.consumeAllowance(StudyAllowance.SENTENCES, count = 0, todayEpoch = day1))
        assertTrue(first.consumeAllowance(StudyAllowance.SENTENCES, count = 2, todayEpoch = day1))
        assertFalse(first.consumeAllowance(StudyAllowance.SENTENCES, count = 2, todayEpoch = day1))
        val second = SettingsRepository(prefs)
        assertEquals(1, second.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day1))
        assertTrue(second.consumeAllowance(StudyAllowance.SENTENCES, count = 1, todayEpoch = day1))
        assertFalse(second.consumeAllowance(StudyAllowance.SENTENCES, count = 1, todayEpoch = day1))
        assertEquals(3, second.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day2))
    }

    @Test
    fun bonusAllowanceGrantsAdditionalBatchAndResetsNextDay() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val day1 = 20_010L
        val day2 = 20_011L
        assertTrue(settings.consumeAllowance(StudyAllowance.SENTENCES, count = 3, todayEpoch = day1))
        assertEquals(0, settings.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day1))
        settings.grantBonusAllowance(StudyAllowance.SENTENCES, todayEpoch = day1)
        assertEquals(3, settings.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day1))
        assertTrue(settings.consumeAllowance(StudyAllowance.SENTENCES, count = 3, todayEpoch = day1))
        assertFalse(settings.consumeAllowance(StudyAllowance.SENTENCES, count = 1, todayEpoch = day1))
        assertEquals(3, settings.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day2))
    }

    @Test
    fun readerTranslationQuota20AndBonus20() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val day1 = 20_020L
        val day2 = 20_021L
        repeat(20) {
            assertTrue(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, count = 1, todayEpoch = day1))
        }
        assertFalse(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, count = 1, todayEpoch = day1))
        assertEquals(0, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day1))
        assertEquals(3, settings.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day1))
        settings.grantBonusAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day1)
        assertEquals(20, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day1))
        assertTrue(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, count = 1, todayEpoch = day1))
        assertEquals(19, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day1))
        assertEquals(20, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day2))
    }

    @Test
    fun studyAccessRulesGateOnlyWritingAndAdvancedTests() {
        for (scope in listOf("unit_test", "level_test")) {
            assertTrue(StudyAccessRules.requiresGate(scope = scope, hasWriting = false))
            assertTrue(StudyAccessRules.requiresGate(scope = scope, hasWriting = true))
        }
        for (scope in listOf("practice", "topic_test", "unit_review", "fsrs_review")) {
            assertFalse(StudyAccessRules.requiresGate(scope = scope, hasWriting = false))
            assertTrue(StudyAccessRules.requiresGate(scope = scope, hasWriting = true))
        }
    }

    @Test
    fun sentenceBoundariesAndRules() {
        assertEquals(emptyList<String>(), SentenceCheck.sentences("  ... ?! 123\n"))
        assertEquals(3, SentenceCheck.sentences("Dr. Smith paid 4.50! Is he here??\nYes").size)
        assertEquals(4, SentenceCheck.sentences("I go. He goes. She goes. We go!").size)
        assertTrue(SentenceCheck.issues("Yesterday I go to school").any { it.id == "yesterday_go" })
        assertTrue(SentenceCheck.issues("Did she went home").any { it.id == "double_past_did" })
        assertTrue(SentenceCheck.issues("He can goes").any { it.id == "modal_base" })
        assertTrue(SentenceCheck.issues("They is happy").any { it.id == "be_agreement" })
        assertTrue(SentenceCheck.issues("Does she go to school").isEmpty())
        assertTrue(SentenceCheck.issues("I went to school yesterday").isEmpty())
    }

    @Test
    fun harperCatchesGeneralGrammarSpellingAndJahonRules() {
        assertTrue("Expected native harper_bridge library to load", HarperGrammarBridge.isNativeLoaded)
        assertTrue(SentenceCheck.issues("This is an test").any { it.suggestion.lowercase().contains("a") })
        assertTrue(SentenceCheck.issues("I went to the the park").isNotEmpty())
        assertTrue(SentenceCheck.issues("She has a beautifull house").any { it.suggestion.lowercase().contains("beautiful") })
        assertTrue(SentenceCheck.issues("Yesterday I eat bread").any { it.suggestion.lowercase().contains("ate") })
        assertTrue(SentenceCheck.issues("He play football").any { it.suggestion.lowercase().contains("plays") })
        assertTrue(SentenceCheck.issues("I have went home").any { it.suggestion.lowercase().contains("gone") })
    }

    @Test
    fun asyncGrammarChecksRunOnDedicatedBackgroundThread() = runBlocking {
        val mainThreadName = Thread.currentThread().name
        val workerThreadName = kotlinx.coroutines.withContext(HarperGrammarBridge.grammarDispatcher) {
            Thread.currentThread().name
        }
        assertTrue(
            "Expected worker thread jahon-harper-grammar, got $workerThreadName",
            workerThreadName.startsWith("jahon-harper-grammar"),
        )
        assertTrue(workerThreadName != mainThreadName)
        assertTrue(SentenceCheck.issuesAsync("This is an test").any { it.suggestion.lowercase().contains("a") })
        val writingResult = WritingAnalyzer.analyzeAsync(text = "Yesterday I eat bread.", minWords = 3)
        assertTrue(writingResult.issues.any { it.suggestion.lowercase().contains("ate") })
    }

    @Test
    fun readingHitIgnoresPrefixAndFuzzySuggestions() {
        val hit = SearchResult(id = 1L, language = Language.ENGLISH, headword = "books", pos = null, preview = "китобҳо")
        fun result(query: String, type: SearchMatchType): SearchResult? =
            ReadingAssistance.readingHit(
                SearchOutcome(
                    query = query,
                    results = listOf(hit),
                    searchedLanguages = setOf(Language.ENGLISH),
                    suggestedMode = null,
                    matchType = type,
                ),
            )
        assertNull(result("boo", SearchMatchType.DIRECT))
        assertNull(result("boox", SearchMatchType.FUZZY))
        assertEquals(hit, result("Books", SearchMatchType.DIRECT))
        assertEquals(hit, result("book", SearchMatchType.STEM))
    }
}
