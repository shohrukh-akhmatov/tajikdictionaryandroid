package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class WordGameEngineTest {
    @Test
    fun prioritizesOverduePeriodicReviewsAndHighFrequencyNewWords() {
        val now = 1_731_000_000_000L
        val candidates = listOf(
            WordCardCandidate(1, Language.TAJIK, "салом", "привет", PartOfSpeech.INTERJECTION, 100, "greetings", "Салом, дӯстам!", "Привет, друг!"),
            WordCardCandidate(2, Language.TAJIK, "хӯрдан", "есть", PartOfSpeech.VERB, 90, "verbs", null, null),
            WordCardCandidate(3, Language.TAJIK, "китоб", "книга", PartOfSpeech.NOUN, 80, "education", null, null),
            WordCardCandidate(4, Language.TAJIK, "об", "вода", PartOfSpeech.NOUN, 95, "food", null, null),
        )
        val overdue = WordProgressSnapshot(
            entryId = 2L,
            masteryStage = 1,
            stabilityDays = 1.0,
            repetitions = 1,
            lapses = 0,
            lastReviewedAtMs = now - 3 * WordGameEngine.DAY_MS,
            nextReviewAtMs = now - 2 * WordGameEngine.DAY_MS,
        )

        val queue = WordGameEngine.buildRoundQueue(
            candidates = candidates,
            progressById = mapOf(2L to overdue),
            nowMs = now,
            roundSize = 3,
        )
        assertEquals(3, queue.size)
        assertTrue(queue.any { it.entryId == 2L })
        assertTrue(queue.any { it.entryId == 1L })
    }

    @Test
    fun evaluatesAnswersRequeueOffsetsAndTajikNearMiss() {
        val now = 1_731_000_000_000L
        val evalGood = WordGameEngine.evaluateAnswer(
            existing = null,
            entryId = 1L,
            isCorrect = true,
            usedHintOrNearMiss = false,
            responseMs = 2_400L,
            wasRetriedInRound = false,
            nowMs = now,
        )
        assertTrue(evalGood.newlyLearned)
        assertEquals(15, evalGood.xpAwarded)
        assertEquals(1, evalGood.updated.masteryStage)
        assertTrue(evalGood.updated.stabilityDays > 1.0)

        val evalMiss = WordGameEngine.evaluateAnswer(
            existing = evalGood.updated,
            entryId = 1L,
            isCorrect = false,
            usedHintOrNearMiss = false,
            responseMs = 6_000L,
            wasRetriedInRound = false,
            nowMs = now,
        )
        assertEquals(0, evalMiss.xpAwarded)
        assertEquals(1, evalMiss.updated.lapses)
        assertTrue(evalMiss.updated.stabilityDays < evalGood.updated.stabilityDays)
        assertEquals(3, WordGameEngine.reinsertIndex(5))
        assertEquals(1, WordGameEngine.reinsertIndex(1))

        assertEquals(AnswerCheckResult.Exact, WordGameEngine.checkTypedAnswer("хӯрдан", "хӯрдан"))
        assertEquals(
            AnswerCheckResult.TajikLetterNearMiss("хӯрдан"),
            WordGameEngine.checkTypedAnswer("хурдан", "хӯрдан"),
        )
        assertEquals(AnswerCheckResult.Wrong, WordGameEngine.checkTypedAnswer("китоб", "хӯрдан"))
        // Latin input and single typos on longer words are near misses, not failures.
        assertEquals(
            AnswerCheckResult.TajikLetterNearMiss("салом"),
            WordGameEngine.checkTypedAnswer("salom", "салом"),
        )
        assertEquals(
            AnswerCheckResult.TajikLetterNearMiss("хӯрдан"),
            WordGameEngine.checkTypedAnswer("хӯрдн", "хӯрдан"),
        )
        assertEquals(
            AnswerCheckResult.TajikLetterNearMiss("китоб"),
            WordGameEngine.checkTypedAnswer("китоп", "китоб"),
        )
        // Two edits, or a typo on a short word, still count as wrong.
        assertEquals(AnswerCheckResult.Wrong, WordGameEngine.checkTypedAnswer("кит", "китоб"))
        assertEquals(AnswerCheckResult.Wrong, WordGameEngine.checkTypedAnswer("дор", "дар"))
    }

    @Test
    fun core07TypedClozeSyntheticAcceptance() {
        // Synthetic CORE-07 fixture blob de21c30af2d5a83608a7c4087b13124bf3b6b452.
        val primary = "mava"
        val alternates = listOf("zeti mu'ra")
        assertEquals(
            "configured-alternate-normalizes",
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("  ZETI   MU’RA  ", primary, alternates),
        )
        assertEquals(
            "unconfigured-alternate-is-not-exact",
            AnswerCheckResult.Wrong,
            WordGameEngine.checkTypedAnswer("zeti mu'ra", primary, emptyList()),
        )
        assertFalse(
            "near-miss-is-not-exact",
            WordGameEngine.checkTypedAnswer("zeti mu'va", primary, alternates) == AnswerCheckResult.Exact,
        )
        assertEquals(
            "blank-is-not-exact",
            AnswerCheckResult.Wrong,
            WordGameEngine.checkTypedAnswer("  ", primary, alternates),
        )
    }

    @Test
    fun senseScopedAlternateAnswersAreIsolatedPerSense() {
        // Polysemous Tajik headword "боз": Sense 1 ("again") vs Sense 2 ("open").
        val sense1Primary = "again"
        val sense1Alternates = listOf("once more", "anew")
        val sense2Primary = "open"
        val sense2Alternates = listOf("unlocked", "uncovered")

        // Sense 1's alternate gloss is accepted when Sense 1's alternates are passed.
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("once more", sense1Primary, sense1Alternates),
        )
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("  ANEW ", sense1Primary, sense1Alternates),
        )

        // Sense 1's alternate gloss ("once more") is rejected when Sense 2 is tested with Sense 2's alternates.
        assertEquals(
            AnswerCheckResult.Wrong,
            WordGameEngine.checkTypedAnswer("once more", sense2Primary, sense2Alternates),
        )
        assertEquals(
            AnswerCheckResult.Wrong,
            WordGameEngine.checkTypedAnswer("again", sense2Primary, sense2Alternates),
        )

        // Conversely, Sense 2's own alternate gloss is accepted for Sense 2 and rejected for Sense 1.
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("unlocked", sense2Primary, sense2Alternates),
        )
        assertEquals(
            AnswerCheckResult.Wrong,
            WordGameEngine.checkTypedAnswer("unlocked", sense1Primary, sense1Alternates),
        )
    }

    @Test
    fun buildsClozeAndComputesStreaksAndBadges() {
        assertEquals("____, дӯстам!", WordGameEngine.makeClozeSentence("Салом, дӯстам!", "салом"))

        val today = LocalDate.of(2026, 11, 15)
        val yesterday = today.minusDays(1)
        val nowMs = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + 3_600_000L
        val logs = listOf(
            DailyStudySnapshot(yesterday.toString(), 10, 4, 110, 1),
            DailyStudySnapshot(today.toString(), 5, 2, 60, 0),
        )
        val progress = listOf(
            WordProgressSnapshot(
                entryId = 1L,
                masteryStage = 4,
                stabilityDays = 14.0,
                lastReviewedAtMs = nowMs,
                nextReviewAtMs = nowMs + 14 * WordGameEngine.DAY_MS,
            ),
        )
        val summary = requireNotNull(WordGameEngine.computeSummary(
            progress = progress,
            logs = logs,
            dailyGoal = 10,
            nowMs = nowMs,
            zoneId = ZoneOffset.UTC,
        ))
        assertEquals(2, summary.currentStreakDays)
        assertEquals(170, summary.totalXp)
        assertEquals(2, summary.level)
        assertEquals(1, summary.masteredCount)
        assertTrue(summary.badges.first { it.id == "first_word" }.unlocked)
    }

    @Test
    fun zipfTextCoveragePlacementAndStudyAnalytics() {
        assertEquals(0.0, WordGameEngine.textRecognitionPercent(0.0), 0.001)
        val p100 = WordGameEngine.textRecognitionPercent(100.0)
        val p1500 = WordGameEngine.textRecognitionPercent(1500.0)
        assertTrue(p100 > 25.0 && p100 < 50.0)
        assertTrue(p1500 > p100 && p1500 < 99.0)

        assertEquals("45s", WordGameEngine.formatStudyDuration(45))
        assertEquals("12m", WordGameEngine.formatStudyDuration(720))
        assertEquals("2h 5m", WordGameEngine.formatStudyDuration(7500))

        val pool = (listOf(96, 94, 91, 88, 84, 81, 78, 74, 71, 65, 55, 45).flatMapIndexed { idx, freq ->
            listOf(
                WordCardCandidate(
                    entryId = (idx + 1).toLong(),
                    language = Language.TAJIK,
                    headword = "tg_$idx",
                    preview = "meaning_$idx",
                    pos = PartOfSpeech.NOUN,
                    frequency = freq,
                    topic = null,
                    exampleTg = null,
                    examplePartner = null,
                ),
            )
        })
        val questions = WordGameEngine.buildPlacementQuestions(pool)
        assertEquals(12, questions.size)

        val a2Answers = questions.map { q ->
            PlacementAnswer(question = q, isCorrect = q.tier <= 2)
        }
        val a2Result = WordGameEngine.evaluatePlacement(a2Answers)
        assertEquals(CefrLevel.A2, a2Result.cefrLevel)
        assertEquals(6, a2Result.knownEntryIds.size)
        assertEquals(6, a2Result.focusEntryIds.size)

        val frontierQueue = WordGameEngine.buildRoundQueue(
            candidates = pool,
            progressById = emptyMap(),
            roundSize = 4,
            targetMaxFrequency = CefrLevel.A2.recommendedCeilingFrequency,
        )
        assertTrue(frontierQueue.isNotEmpty())
        assertTrue(frontierQueue.first().frequency <= CefrLevel.A2.recommendedCeilingFrequency)

        val today = LocalDate.of(2026, 11, 15)
        val nowMs = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + 3_600_000L
        val logs = listOf(
            DailyStudySnapshot(today.toString(), 10, 4, 120, 1, studySeconds = 300, correctReviews = 8),
            DailyStudySnapshot(today.minusDays(1).toString(), 6, 2, 70, 0, studySeconds = 180, correctReviews = 4),
        )
        val summary = requireNotNull(WordGameEngine.computeSummary(
            progress = emptyList(),
            logs = logs,
            dailyGoal = 10,
            placementLevel = CefrLevel.A2,
            placementBaselineWords = CefrLevel.A2.baselineKnownWords,
            nowMs = nowMs,
            zoneId = ZoneOffset.UTC,
            locale = Locale.US,
        ))
        assertEquals(480, summary.totalStudySeconds)
        assertEquals(2, summary.activeDaysCount)
        assertEquals(75, summary.overallAccuracyPercent)
        assertEquals(CefrLevel.A2, summary.cefrLevel)
        assertEquals(7, summary.recent7Days.size)
        assertTrue(summary.recent7Days.last().metGoal)
    }

    @Test
    fun makeClozeRespectsWordBoundariesAndDoesNotCorruptSubstrings() {
        val sentence = WordGameEngine.makeClozeSentence("Дар китобхона он мехонад.", "он")
        assertTrue(sentence != null)
        assertTrue(sentence!!.contains("китобхона"))
        assertFalse(sentence.contains("китобх____"))
        assertEquals("Дар китобхона ____ мехонад.", sentence)
    }

    @Test
    fun dueAndWeakQueuesPrioritizeCorrectSubsets() {
        val now = 1_731_000_000_000L
        val pool = listOf(
            WordCardCandidate(1, Language.TAJIK, "як", "один", PartOfSpeech.NUMERAL, 100, null, null, null),
            WordCardCandidate(2, Language.TAJIK, "ду", "два", PartOfSpeech.NUMERAL, 95, null, null, null),
            WordCardCandidate(3, Language.TAJIK, "се", "три", PartOfSpeech.NUMERAL, 90, null, null, null),
        )
        val progress = mapOf(
            1L to WordProgressSnapshot(1L, masteryStage = 1, stabilityDays = 0.5, repetitions = 1, lapses = 3, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = now - 1000L),
            2L to WordProgressSnapshot(2L, masteryStage = 4, stabilityDays = 180.0, repetitions = 5, lapses = 0, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = now + 180 * WordGameEngine.DAY_MS, isKnownSkipped = true),
            3L to WordProgressSnapshot(3L, masteryStage = 2, stabilityDays = 4.0, repetitions = 2, lapses = 0, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = now + WordGameEngine.DAY_MS),
        )
        val due = WordGameEngine.buildDueRoundQueue(pool, progress, nowMs = now, roundSize = 5)
        assertEquals(listOf(1L, 3L), due.map { it.entryId })

        val weak = WordGameEngine.buildWeakRoundQueue(pool, progress, roundSize = 5)
        assertEquals(listOf(1L), weak.map { it.entryId })
    }

    @Test
    fun dueQueueKeepsSameSentenceDueCardsBeforeStudyAhead() {
        val now = 1_731_000_000_000L
        val dueFirst = dueQueueCandidate(1L, "We {{read}} daily.", frequency = 90)
        val dueSecond = dueQueueCandidate(2L, "we read {{daily}}.", frequency = 80)
        val futureFirst = dueQueueCandidate(3L, "Open the {{door}}.")
        val futureSecond = dueQueueCandidate(4L, "Take the {{bus}}.")
        val progress = mapOf(
            1L to dueQueueProgress(1L, now, now - 1),
            2L to dueQueueProgress(2L, now, now),
            3L to dueQueueProgress(3L, now, now + 1),
            4L to dueQueueProgress(4L, now, now + 2),
        )

        val pool = listOf(futureSecond, dueSecond, futureFirst, dueFirst)
        val expected = listOf(1L, 2L, 3L)
        assertEquals(expected, WordGameEngine.buildDueRoundQueue(pool, progress, now, 3).map { it.entryId })
        assertEquals(expected, WordGameEngine.buildDueRoundQueue(pool.reversed(), progress, now, 3).map { it.entryId })
        assertEquals(listOf(1L, 2L), WordGameEngine.buildDueRoundQueue(pool, progress, now, 2).map { it.entryId })
        assertTrue(WordGameEngine.buildDueRoundQueue(pool, progress, now, 0).isEmpty())
    }

    @Test
    fun dueQueueUsesUniqueIdsAndPreservesSentencePreferenceWhenFilling() {
        val now = 1_731_000_000_000L
        val due = dueQueueCandidate(1L, "We {{read}} daily.")
        val dueAlso = dueQueueCandidate(2L, "We read {{daily}}.", frequency = 80)
        val futureDuplicateSentence = dueQueueCandidate(3L, "we read {{daily}}.")
        val futureDistinct = dueQueueCandidate(4L, "Take the {{bus}}.")
        val progress = mapOf(
            1L to dueQueueProgress(1L, now, now - 1),
            2L to dueQueueProgress(2L, now, now),
            3L to dueQueueProgress(3L, now, now + 1),
            4L to dueQueueProgress(4L, now, now + 2),
        )
        val pool = listOf(due, futureDuplicateSentence, dueAlso, due, futureDistinct, futureDistinct)
        assertEquals(
            listOf(1L, 2L, 4L),
            WordGameEngine.buildDueRoundQueue(pool, progress, now, 3).map { it.entryId },
        )
        assertEquals(
            listOf(1L, 2L, 3L),
            WordGameEngine.buildDueRoundQueue(pool.filter { it.entryId != 4L }, progress, now, 3).map { it.entryId },
        )
    }

    @Test
    fun dueQueueWithoutDueCardsKeepsStudyAheadOrderAndEligibility() {
        val now = 1_731_000_000_000L
        val pool = listOf(
            dueQueueCandidate(1L, "Open the {{door}}.", frequency = 90),
            dueQueueCandidate(2L, "Take the {{bus}}.", frequency = 99),
            dueQueueCandidate(3L, "Read a {{book}}.", frequency = 95),
            dueQueueCandidate(4L, "See the {{lake}}."),
            dueQueueCandidate(5L, "Walk to {{school}}."),
            dueQueueCandidate(6L, "Buy some {{milk}}."),
            dueQueueCandidate(7L, "Share some {{food}}."),
        )
        val progress = mapOf(
            1L to dueQueueProgress(1L, now, now + 1),
            2L to dueQueueProgress(2L, now, now + 2),
            3L to dueQueueProgress(3L, now, now + 1),
            4L to dueQueueProgress(4L, now, now - 200).copy(isSuspended = true),
            5L to dueQueueProgress(5L, now, now - 400).copy(isKnownSkipped = true),
            6L to dueQueueProgress(6L, now, now - 700).copy(lastReviewedAtMs = null),
        )
        assertEquals(listOf(3L, 1L, 2L), WordGameEngine.buildDueRoundQueue(pool, progress, now, 5).map { it.entryId })
    }

    private fun dueQueueCandidate(id: Long, cloze: String, frequency: Int = 90) =
        WordCardCandidate(id, Language.TAJIK, "калима $id", "meaning $id", null, frequency, null, null, null, clozeEn = cloze)

    private fun dueQueueProgress(id: Long, now: Long, nextReview: Long) =
        WordProgressSnapshot(id, stabilityDays = 1.0, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = nextReview)

    @Test
    fun placementSingleItemTierCanPassAndClassicFlashcardUpdatesMastery() {
        val q1 = PlacementQuestion(
            candidate = WordCardCandidate(10, Language.TAJIK, "салом", "привет", PartOfSpeech.INTERJECTION, 100, null, null, null),
            tier = 1,
            choices = listOf("привет", "вода", "дом", "книга"),
        )
        val singleTierResult = WordGameEngine.evaluatePlacement(listOf(PlacementAnswer(q1, true)))
        assertEquals(CefrLevel.A1, singleTierResult.cefrLevel)

        val now = 1_731_000_000_000L
        val (evalGood, learned) = WordGameEngine.evaluateClassicFlashcard(
            existing = null,
            entryId = 10L,
            rating = ReviewRating.GOOD,
            intervalDays = 1,
            nextDueMs = now + WordGameEngine.DAY_MS,
            nowMs = now,
        )
        assertTrue(learned)
        assertEquals(1, evalGood.updated.masteryStage)
        assertTrue(evalGood.xpAwarded > 0)
    }

    @Test
    fun lingvistClozeParsingBilingualPromptsHintsAndStarterRamp() {
        assertEquals(3, WordGameEngine.recommendedRoundSize(0, ProfileKind.ADULT))
        assertEquals(5, WordGameEngine.recommendedRoundSize(1, ProfileKind.ADULT))
        assertEquals(7, WordGameEngine.recommendedRoundSize(2, ProfileKind.ADULT))
        assertEquals(10, WordGameEngine.recommendedRoundSize(3, ProfileKind.ADULT))
        assertEquals(15, WordGameEngine.recommendedRoundSize(5, ProfileKind.ADULT, preferredSize = 15))
        assertEquals(3, WordGameEngine.recommendedRoundSize(0, ProfileKind.CHILD))
        assertEquals(4, WordGameEngine.recommendedRoundSize(1, ProfileKind.CHILD))
        assertEquals(6, WordGameEngine.recommendedRoundSize(2, ProfileKind.CHILD))
        assertTrue(WordGameEngine.isStarterWarmUp(0))
        assertTrue(WordGameEngine.isStarterWarmUp(2))
        assertFalse(WordGameEngine.isStarterWarmUp(3))

        val parsed = WordGameEngine.parseClozeTemplate("My son studies at {{secondary school}}.")
        assertEquals(Triple("My son studies at ", "secondary school", "."), parsed)
        val stripped = WordGameEngine.stripClozeMarkers("Мой сын учится в {{средней школе}}.")
        assertEquals("Мой сын учится в средней школе." to "средней школе", stripped)

        val collocationCard = WordCardCandidate(
            entryId = 9001L,
            language = Language.TAJIK,
            headword = "мактаби миёна",
            preview = "secondary school",
            pos = PartOfSpeech.NOUN,
            frequency = 85,
            topic = "education",
            exampleTg = null,
            examplePartner = null,
            previewRu = "средняя школа",
            clozeEn = "My son studies at {{secondary school}}.",
            clozeRu = "Мой сын учится в {{средней школе}}.",
            clozeTgSentence = "Писарам дар мактаби миёна мехонад.",
            clozeHintEn = null,
            clozeHintRu = "предл. п.",
            clozeAcceptedEn = listOf("high school"),
            clozeAcceptedRu = listOf("средняя школа"),
            clozeDifficulty = 1,
        )

        val enItems = WordGameEngine.makeRoundItems(
            selected = listOf(collocationCard),
            allPool = listOf(collocationCard),
            fallbackDistractors = emptyList(),
            progressById = emptyMap(),
            studyMode = DictionaryMode.TJ_EN,
        )
        assertEquals(ChallengeKind.TYPING, enItems[0].challengeKind)
        assertTrue(enItems[0].isCollocation)
        assertEquals("secondary school", enItems[0].targetAnswer)
        assertEquals("Писарам дар мактаби миёна мехонад.", enItems[0].clozePrompt?.translationTg)
        assertEquals("Мой сын учится в средней школе.", enItems[0].clozePrompt?.translationRu)
        assertEquals("средней школе", enItems[0].clozePrompt?.translationRuHighlight)
        assertEquals("средняя школа", enItems[0].previewRu)

        val ruItems = WordGameEngine.makeRoundItems(
            selected = listOf(collocationCard),
            allPool = listOf(collocationCard),
            fallbackDistractors = emptyList(),
            progressById = emptyMap(),
            studyMode = DictionaryMode.TJ_RU,
        )
        assertEquals("средней школе", ruItems[0].targetAnswer)
        assertEquals("предл. п.", ruItems[0].clozePrompt?.hintTag)
        assertEquals("Писарам дар мактаби миёна мехонад.", ruItems[0].clozePrompt?.translationTg)
        assertEquals(null, ruItems[0].clozePrompt?.translationRu)
        assertEquals(null, ruItems[0].previewRu)

        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("high school", enItems[0].buildTarget, enItems[0].acceptedAnswers),
        )
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("зеленый чай", "зелёный чай"),
        )
        assertEquals(0, WordGameEngine.maxHintCount("go"))
        assertFalse(WordGameEngine.canUseHint("", "go", hintsUsed = 0))
        assertEquals("", WordGameEngine.nextHintText("", "go", hintsUsed = 0))

        // Repeated hint taps on "water" cap at maxHintCount = 2 ("wa") and never spoil the full word
        assertEquals(2, WordGameEngine.maxHintCount("water"))
        var waterHint = ""
        for (used in 0 until 4) {
            waterHint = WordGameEngine.nextHintText(waterHint, "water", hintsUsed = used)
        }
        assertEquals("wa", waterHint)
        assertFalse(WordGameEngine.canUseHint(waterHint, "water", hintsUsed = 2))

        // Repeated hint taps on "green tea" cap at maxHintCount = 3 ("gre"), and never reveal the last 2 chars
        var teaHint = ""
        for (used in 0 until 5) {
            teaHint = WordGameEngine.nextHintText(teaHint, "green tea", hintsUsed = used)
        }
        assertEquals("gre", teaHint)
        assertEquals("green t", WordGameEngine.nextHintText("green", "green tea", hintsUsed = 0))
        assertFalse(WordGameEngine.canUseHint("green t", "green tea", hintsUsed = 1))
        val diff = WordGameEngine.diffCharacters("boka", "book")
        assertEquals(listOf(true, true, false, false), diff.map { it.isMatch })

        // preferClozeCards ignores unpracticed non-cloze placement seeds when cloze cards exist
        val nowMs = 1_731_000_000_000L
        val nonClozeSeed = WordCardCandidate(
            entryId = 99001L,
            language = Language.TAJIK,
            headword = "намуна",
            preview = "sample",
            pos = PartOfSpeech.NOUN,
            frequency = 60,
            topic = null,
            exampleTg = null,
            examplePartner = null,
        )
        val clozeCard2 = collocationCard.copy(entryId = 9002L, clozeEn = "Drink {{tea}}.", clozeRu = "Пейте {{чай}}.")
        val mixedQueue = WordGameEngine.buildRoundQueue(
            candidates = listOf(nonClozeSeed, collocationCard, clozeCard2),
            progressById = mapOf(
                99001L to WordProgressSnapshot(
                    entryId = 99001L,
                    masteryStage = 0,
                    stabilityDays = 0.25,
                    repetitions = 0,
                    lapses = 1,
                    lastReviewedAtMs = nowMs,
                    nextReviewAtMs = nowMs,
                ),
            ),
            nowMs = nowMs,
            roundSize = 2,
            preferClozeCards = true,
        )
        assertEquals(listOf(9001L, 9002L), mixedQueue.map { it.entryId })
    }

    @Test
    fun reusedSentenceDeduplicationAndUzbekClozePrompts() {
        val sharedA = WordCardCandidate(
            entryId = 101L,
            language = Language.UZBEK,
            headword = "qoʻshni",
            preview = "neighbor",
            pos = PartOfSpeech.NOUN,
            frequency = 85,
            topic = "home",
            exampleTg = null,
            examplePartner = null,
            previewRu = "сосед",
            clozeEn = "Our {{neighbor}} fixed the broken window before the winter rain.",
            clozeRu = "Наш {{сосед}} починил сломанное окно до зимнего дождя.",
            clozeTgSentence = "Ҳамсояи мо пеш аз борони зимистон тирезаи шикастаро таъмир кард.",
            clozeUz = "Bizning {{qoʻshnimiz}} qishki yomgʻirdan oldin singan derazani tuzatdi.",
            clozeDifficulty = 1,
        )
        val sharedB = WordCardCandidate(
            entryId = 102L,
            language = Language.UZBEK,
            headword = "deraza",
            preview = "window",
            pos = PartOfSpeech.NOUN,
            frequency = 85,
            topic = "home",
            exampleTg = null,
            examplePartner = null,
            previewRu = "окно",
            clozeEn = "Our neighbor fixed the broken {{window}} before the winter rain.",
            clozeRu = "Наш сосед починил сломанное {{окно}} до зимнего дождя.",
            clozeTgSentence = "Ҳамсояи мо пеш аз борони зимистон тирезаи шикастаро таъмир кард.",
            clozeUz = "Bizning qoʻshnimiz qishki yomgʻirdan oldin singan {{derazani}} tuzatdi.",
            clozeDifficulty = 1,
        )
        val distinctC = WordCardCandidate(
            entryId = 103L,
            language = Language.UZBEK,
            headword = "yomgʻir",
            preview = "rain",
            pos = PartOfSpeech.NOUN,
            frequency = 80,
            topic = "weather",
            exampleTg = null,
            examplePartner = null,
            previewRu = "дождь",
            clozeEn = "Sudden cold {{rain}} flooded the narrow mountain road.",
            clozeRu = "Внезапный холодный {{дождь}} затопил узкую горную дорогу.",
            clozeTgSentence = "Борони сарди ногаҳонӣ роҳи танги кӯҳиро пур аз об кард.",
            clozeUz = "Kutilmagan sovuq {{yomgʻir}} tor togʻ yoʻlini suvga toʻldirdi.",
            clozeDifficulty = 1,
        )

        val picked = WordGameEngine.buildRoundQueue(
            candidates = listOf(sharedA, sharedB, distinctC),
            progressById = emptyMap(),
            roundSize = 2,
            preferClozeCards = true,
        )
        // Must pick sharedA + distinctC rather than showing the exact same sentence twice in one round
        assertEquals(listOf(101L, 103L), picked.map { it.entryId })

        val uzEnItem = WordGameEngine.makeRoundItems(
            selected = listOf(sharedA),
            allPool = listOf(sharedA, distinctC),
            fallbackDistractors = emptyList(),
            progressById = emptyMap(),
            studyMode = DictionaryMode.UZ_EN,
        ).first()
        assertEquals("neighbor", uzEnItem.targetAnswer)
        assertEquals("Bizning qoʻshnimiz qishki yomgʻirdan oldin singan derazani tuzatdi.", uzEnItem.clozePrompt?.translationUz)
        assertEquals("Наш сосед починил сломанное окно до зимнего дождя.", uzEnItem.clozePrompt?.translationRu)
        assertEquals(null, uzEnItem.clozePrompt?.translationRuHighlight)

        val uzRuItem = WordGameEngine.makeRoundItems(
            selected = listOf(sharedA),
            allPool = listOf(sharedA, distinctC),
            fallbackDistractors = emptyList(),
            progressById = emptyMap(),
            studyMode = DictionaryMode.UZ_RU,
        ).first()
        assertEquals("сосед", uzRuItem.targetAnswer)
        assertEquals("Bizning qoʻshnimiz qishki yomgʻirdan oldin singan derazani tuzatdi.", uzRuItem.clozePrompt?.translationUz)
        assertEquals(null, uzRuItem.clozePrompt?.translationRu)
        assertEquals(null, uzRuItem.previewRu)
    }
}
