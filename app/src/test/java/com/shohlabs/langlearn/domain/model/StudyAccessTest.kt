package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.data.reader.ReadingAssistance
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.shohlabs.langlearn.billing.PlusProduct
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
    fun paidChecksPreserveFreeBalanceAndAdFreeDoesNotGrantPlus() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.AD_FREE, false)
        assertTrue(settings.adsRemovedEffective.first())
        assertFalse(settings.plusActive.first())
        assertTrue(settings.consumeAllowance(StudyAllowance.SENTENCES, count = 3))
        assertFalse(settings.consumeAllowance(StudyAllowance.SENTENCES))
        for (tier in listOf(StudyPlan.PLUS, StudyPlan.PRO)) {
            settings.updatePurchases(tier, null)
            assertTrue(settings.consumeAllowance(StudyAllowance.SENTENCES, count = 100))
            assertTrue(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, count = 100))
        }
        settings.updatePurchases(StudyPlan.FREE, true)
        assertFalse(settings.consumeAllowance(StudyAllowance.SENTENCES))
        assertTrue(settings.adsRemovedEffective.first())
        assertFalse(settings.plusActive.first())
    }

    @Test
    fun proAllowsThreeProfilesAndDowngradeKeepsData() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.activeProfile.first()
        for (tier in listOf(StudyPlan.FREE, StudyPlan.AD_FREE, StudyPlan.PLUS)) {
            settings.updatePurchases(tier, false)
            assertNull(settings.addProfile("Learner", "", ""))
        }
        settings.updatePurchases(StudyPlan.PRO, null)
        settings.addProfile("Second", "", "")!!
        val third = settings.addProfile("Third", "", "")!!
        assertNull(settings.addProfile("Fourth", "", ""))
        settings.updatePurchases(StudyPlan.PLUS, null)
        settings.switchProfile(first.id)
        assertEquals(third.id, settings.activeProfile.first().id)
        assertEquals(3, settings.profiles.first().size)
        settings.updatePurchases(StudyPlan.PRO, null)
        settings.switchProfile(first.id)
        assertEquals(first.id, settings.activeProfile.first().id)
    }

    @Test
    fun subscriptionRankingAndLegacyProducts() {
        assertEquals(StudyPlan.PRO, PlusProduct.highestPlan(listOf("zabonomuz_plus_family")))
        assertEquals(StudyPlan.FREE, PlusProduct.highestPlan(listOf("zabonomuz_remove_ads")))
        assertEquals(StudyPlan.AD_FREE, PlusProduct.highestPlan(listOf("jahon_adfree_monthly")))
        assertEquals(StudyPlan.PLUS, PlusProduct.highestPlan(listOf("zabonomuz_plus_yearly", "jahon_adfree_yearly")))
        assertEquals(StudyPlan.PRO, PlusProduct.highestPlan(listOf("jahon_pro_monthly", "zabonomuz_plus_yearly")))
    }

    @Test
    fun readerTranslationQuota20AndDailyReset() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val day1 = 20_020L
        val day2 = 20_021L
        repeat(20) {
            assertTrue(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, count = 1, todayEpoch = day1))
        }
        assertFalse(settings.consumeAllowance(StudyAllowance.TRANSLATIONS, count = 1, todayEpoch = day1))
        assertEquals(0, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day1))
        assertEquals(3, settings.remainingAllowance(StudyAllowance.SENTENCES, todayEpoch = day1))
        assertEquals(20, settings.remainingAllowance(StudyAllowance.TRANSLATIONS, todayEpoch = day2))
    }

    @Test
    fun studyAccessRulesKeepUnitLevelAndPlacementTestsFree() {
        for (scope in listOf("unit_test", "level_test", "placement")) {
            assertFalse(StudyAccessRules.requiresGate(scope = scope, hasWriting = false))
            assertFalse(StudyAccessRules.requiresGate(scope = scope, hasWriting = true))
        }
        for (scope in listOf("practice", "topic_test", "unit_review", "fsrs_review")) {
            assertFalse(StudyAccessRules.requiresGate(scope = scope, hasWriting = false))
            assertTrue(StudyAccessRules.requiresGate(scope = scope, hasWriting = true))
        }
    }

    @Test
    fun offlineWrittenFeedbackUsesHarper() = runBlocking {
        for (action in listOf("grammar_write_coach", "roleplay")) {
            val result = com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.offlineStudyFeedback(
                action = action, headword = "house", targetLang = "en", baseLang = "tg",
                pos = null, translations = emptyList(), example = null, learnerLevel = "A2", learnerGoal = "everyday",
                userInput = "She has a beautifull house.",
            )
            assertTrue(result.text, result.text.contains("→ beautiful"))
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
        assertTrue(SentenceCheck.issues("Does she go to school?").isEmpty())
        assertTrue(SentenceCheck.issues("I went to school yesterday.").isEmpty())
        assertTrue(SentenceCheck.issues("Does she go to school").any { it.id == "final_punctuation" })
        assertTrue(SentenceCheck.issues("I went to school yesterday").any { it.id == "final_punctuation" })
    }

    @Test
    fun terminalPunctuationDoesNotSuppressIndependentHarperFindings() {
        val terminal = WritingIssue("beautifull house", "Add end punctuation", "", "", "final_punctuation")
        val overlap = WritingIssue("beautifull", "beautiful", "", "", "harper_spelling", "Spelling")
        for (kind in listOf("Spelling", "Grammar", null, "FutureUnknownKind")) {
            val h = overlap.copy(harperKind = kind)
            val issues = mutableListOf(terminal)
            WritingAnalyzer.mergeHarperIssues(issues, listOf(h))
            assertEquals(listOf(terminal, h), issues)
        }
        val punctuation = overlap.copy(id = "harper_punctuation", harperKind = "Punctuation")
        val punctuationIssues = mutableListOf(terminal)
        WritingAnalyzer.mergeHarperIssues(punctuationIssues, listOf(punctuation))
        assertEquals(listOf(terminal), punctuationIssues)
        val existingRule = overlap.copy(id = "local_spelling", harperKind = null)
        val deduped = mutableListOf(existingRule)
        WritingAnalyzer.mergeHarperIssues(deduped, listOf(overlap))
        assertEquals(listOf(existingRule), deduped)
        assertTrue(SentenceCheck.issues("Does she go to school").any { it.id == "final_punctuation" })
    }

    @Test
    fun harperCatchesGeneralGrammarSpellingAndJahonRules() {
        assertTrue("Expected native harper_bridge library to load", HarperGrammarBridge.isNativeLoaded)
        assertTrue(SentenceCheck.issues("This is an test").any { it.suggestion.lowercase().contains("a") })
        assertTrue(SentenceCheck.issues("I went to the the park").isNotEmpty())
        val unpunctuated = SentenceCheck.issues("She has a beautifull house")
        assertTrue(unpunctuated.any { it.id == "final_punctuation" })
        assertTrue(unpunctuated.any { it.suggestion.lowercase().contains("beautiful") })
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
