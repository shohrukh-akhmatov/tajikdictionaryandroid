package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.data.user.SavedPracticeAdmission
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.AnswerCheckResult
import com.shohlabs.langlearn.domain.model.ChallengeKind
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import com.shohlabs.langlearn.ui.settings.formatDictionaryStatsSummary
import com.shohlabs.langlearn.ui.settings.parseDictionaryStats
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the repository's own SQL builders and phrase-fallback loop against the bundled
 * `dictionary.sqlite` through JDBC (no device needed).
 */
class BundledDictionarySearchTest {

    companion object {
        private lateinit var conn: Connection

        @BeforeClass
        @JvmStatic
        fun open() {
            val db = listOf(
                "../shared/dist/dictionary.sqlite",
                "shared/dist/dictionary.sqlite",
                "src/main/assets/dictionary.sqlite",
                "app/src/main/assets/dictionary.sqlite",
            ).map(::File).first { it.exists() }
            conn = DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}?open_mode=1")
        }

        @AfterClass
        @JvmStatic
        fun close() = conn.close()
    }

    @Test
    fun learnerSenseRowsAreOrderedAndScopedToTheRequestedEntry() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { fixture ->
            fixture.createStatement().use { statement ->
                statement.executeUpdate(
                    "CREATE TABLE senses (id INTEGER PRIMARY KEY, entry_id INTEGER NOT NULL, " +
                        "order_seq INTEGER NOT NULL, pos TEXT, cefr_level TEXT, def_en TEXT, grammar_pattern TEXT)",
                )
                statement.executeUpdate(
                    "INSERT INTO senses VALUES (10, 1, 3, 'n', 'B1', 'third', 'p3'), " +
                        "(30, 1, 1, 'v', 'A1', 'first', 'p1'), (20, 1, 2, 'adj', 'A2', 'second', 'p2'), " +
                        "(40, 2, 1, 'n', 'C1', 'other entry', 'other')",
                )
            }
            fixture.prepareStatement(LEARNER_SENSE_ROWS_SQL).use { statement ->
                statement.setString(1, "1")
                statement.executeQuery().use { result ->
                    val rows = buildList {
                        while (result.next()) add((1..6).map { result.getString(it) })
                    }
                    assertEquals(
                        listOf(
                            listOf("30", "1", "v", "A1", "first", "p1"),
                            listOf("20", "2", "adj", "A2", "second", "p2"),
                            listOf("10", "3", "n", "B1", "third", "p3"),
                        ),
                        rows,
                    )
                }
            }
        }
    }

    private fun query(sql: String, args: Array<String>): List<SearchResult> =
        conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            SearchResult(
                                id = rs.getLong(1),
                                language = Language.fromCode(rs.getString(2)),
                                headword = rs.getString(3),
                                pos = PartOfSpeech.fromCode(rs.getString(4)),
                                preview = rs.getString(5).orEmpty(),
                            ),
                        )
                    }
                }
            }
        }

    private fun exact(keys: List<String>, languages: Set<Language>, mode: DictionaryMode, limit: Int) = query(
        DictionaryRepository.exactMatchesSql(keys.size, languages.size, limit),
        DictionaryRepository.exactMatchesArgs(keys, languages, mode),
    )

    private fun prefix(key: String, languages: Set<Language>, mode: DictionaryMode, limit: Int) = query(
        DictionaryRepository.prefixSearchSql(languages.size, limit),
        DictionaryRepository.prefixSearchArgs(key, languages, mode),
    )

    private fun wordByWord(raw: String, language: Language, mode: DictionaryMode): List<String> {
        val langs = setOf(language)
        return DictionaryRepository.wordByWord(
            TextNormalizer.searchKey(raw), langs, limit = 50,
            exact = { keys, n -> exact(keys, langs, mode, n) },
            prefix = { word, n -> prefix(word, langs, mode, n) },
        ).map { it.headword.lowercase() }
    }

    @Test
    fun previewCollapsesDuplicateTranslations() {
        val hits = exact(listOf(TextNormalizer.searchKey("спасибо")), setOf(Language.RUSSIAN), DictionaryMode.TJ_RU, 3)
        val spasibo = hits.first { it.headword.lowercase() == "спасибо" }
        assertEquals("ташаккур, раҳмат, қуллуқ", spasibo.preview)
    }

    @Test
    fun previewsNeverRepeatAHeadword() {
        val sql = """
            SELECT e.headword, ${DictionaryRepository.previewColumn("e", 4)}
            FROM entries e WHERE e.lang = 'ru' ORDER BY e.frequency DESC LIMIT 2000
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, "ru")
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    val parts = rs.getString(2)?.split(", ") ?: continue
                    assertEquals("duplicate in preview of ${rs.getString(1)}: $parts", parts.size, parts.toSet().size)
                }
            }
        }
    }

    @Test
    fun russianPhraseFallsBackToEachWord() {
        val words = wordByWord("добрый день", Language.RUSSIAN, DictionaryMode.TJ_RU)
        assertTrue("got $words", words.indexOf("добрый") >= 0)
        assertTrue("got $words", words.indexOf("день") > words.indexOf("добрый"))
    }

    @Test
    fun englishPhraseFallsBackToEachWord() {
        val words = wordByWord("good morning", Language.ENGLISH, DictionaryMode.TJ_EN)
        assertTrue("got $words", words.indexOf("good") >= 0)
        assertTrue("got $words", words.indexOf("morning") > words.indexOf("good"))
    }

    @Test
    fun singleWordGetsNoPhraseFallback() {
        assertTrue(wordByWord("день", Language.RUSSIAN, DictionaryMode.TJ_RU).isEmpty())
    }

    @Test
    fun bundledDatabaseHasZeroSovietTajikCharactersAndFixesKnownDefects() {
        // 1. Zero pre-1998 Soviet Tajik letters (ц, щ, ы, ь) in Tajik headwords
        conn.prepareStatement("SELECT headword FROM entries WHERE lang = 'tg'").use { st ->
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    val hw = rs.getString(1)
                    assertFalse(
                        "Soviet character found in Tajik headword: $hw",
                        DictionaryRepository.containsSovietTajikChars(hw),
                    )
                }
            }
        }

        // 2. Common school translations rank first (e.g. 'water' -> 'об', 'to conclude' -> 'бастан', 'happy' -> 'хушбахт')
        val water = exact(listOf(TextNormalizer.searchKey("water")), setOf(Language.ENGLISH), DictionaryMode.TJ_EN, 3)
        assertTrue(water.first { it.headword.lowercase() == "water" }.preview.startsWith("об"))

        val conclude = exact(listOf(TextNormalizer.searchKey("to conclude")), setOf(Language.ENGLISH), DictionaryMode.TJ_EN, 3)
        assertTrue(conclude.first { it.headword.lowercase() == "to conclude" }.preview.startsWith("бастан"))

        val happy = exact(listOf(TextNormalizer.searchKey("happy")), setOf(Language.ENGLISH), DictionaryMode.TJ_EN, 3)
        val happyHit = happy.first { it.headword.lowercase() == "happy" }
        assertEquals(PartOfSpeech.ADJECTIVE, happyHit.pos)
        assertTrue(happyHit.preview.startsWith("хушбахт"))
    }

    @Test
    fun sovietTajikModernizerAndUserDataMergeHelpersWork() {
        assertEquals("бисёр", DictionaryRepository.modernizeSovietTajik("бисьёр"))
        assertEquals("тағйир", DictionaryRepository.modernizeSovietTajik("тағьир"))
        assertEquals("коллексия", DictionaryRepository.modernizeSovietTajik("коллекция"))
        assertEquals("револютсия", DictionaryRepository.modernizeSovietTajik("революция"))
        assertEquals("литсей", DictionaryRepository.modernizeSovietTajik("лицей"))
        assertEquals("январ", DictionaryRepository.modernizeSovietTajik("январь"))

        // Verify modernized headwords exist in the bundled database
        for (modern in listOf("бисёр", "тағйир", "коллексия", "револютсия", "литсей", "январ")) {
            val hits = exact(listOf(TextNormalizer.searchKey(modern)), setOf(Language.TAJIK), DictionaryMode.TJ_RU, 3)
            assertTrue("Missing modernized entry '$modern' in bundled DB", hits.any { it.headword.lowercase() == modern })
        }

        // Verify collision merging keeps earliest favorite, latest history, and highest flashcard progress
        val fav1 = FavoriteEntity(10L, "tg", "бисёр", "много", addedAt = 1000L)
        val fav2 = FavoriteEntity(10L, "tg", "бисёр", "много", addedAt = 2000L)
        assertEquals(1000L, UserDataRepository.mergeFavorites(fav2, fav1).addedAt)

        val hist1 = HistoryEntity(10L, "tg", "бисёр", "много", viewedAt = 1000L)
        val hist2 = HistoryEntity(10L, "tg", "бисёр", "много", viewedAt = 3000L)
        assertEquals(3000L, UserDataRepository.mergeHistory(hist1, hist2).viewedAt)

        val cardLow = FlashcardEntity(10L, "tg", "бисёр", "много", repetitions = 1, intervalDays = 1, easeFactor = 2.5, nextReviewAt = 100L, masteryStage = 1, stabilityDays = 1.0)
        val cardHigh = FlashcardEntity(10L, "tg", "бисёр", "много", repetitions = 4, intervalDays = 14, easeFactor = 2.6, nextReviewAt = 500L, masteryStage = 3, stabilityDays = 14.0)
        val mergedCard = UserDataRepository.mergeFlashcards(cardLow, cardHigh)
        assertEquals(3, mergedCard.masteryStage)
        assertEquals(4, mergedCard.repetitions)
        assertEquals(14.0, mergedCard.stabilityDays, 0.001)
    }

    @Test
    fun learningCandidatesForIdsResolvesRussianEntriesToEnglishWhenStudyModeIsEnglish() {
        // Find a Russian entry ("дом") and verify learningCandidatesForEntryIdsSql returns its Tajik headword ("хона")
        // paired with English translations when studyMode == TJ_EN (never Russian!).
        val domHits = exact(listOf(TextNormalizer.searchKey("дом")), setOf(Language.RUSSIAN), DictionaryMode.TJ_RU, 3)
        val domId = domHits.first { it.headword.lowercase() == "дом" }.id

        val sql = DictionaryRepository.learningCandidatesForEntryIdsSql(1, DictionaryMode.TJ_EN)
        val args = DictionaryRepository.learningCandidatesForEntryIdsArgs(listOf(domId), DictionaryMode.TJ_EN)
        conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                assertTrue(rs.next())
                assertEquals(domId, rs.getLong(1))
                assertEquals("tg", rs.getString(2))
                assertEquals("хона", rs.getString(3))
                val preview = rs.getString(7).orEmpty()
                assertTrue("Expected English preview for 'дом' in TJ_EN mode, got: $preview", preview.contains("house"))
                assertTrue(rs.getObject(10) != null)
            }
        }
    }

    private fun queryCurriculum(
        mode: DictionaryMode,
        topic: String? = null,
        maxFrequency: Int = 100,
        preferCloze: Boolean = false,
    ): List<CurriculumMeta> {
        val sql = DictionaryRepository.curriculumCandidatesSql(topic, maxFrequency, mode, preferCloze)
        val args = DictionaryRepository.curriculumCandidatesArgs(topic, maxFrequency)
        return conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        val rank = rs.getInt(2)
                        add(
                            CurriculumMeta(
                                id = rs.getLong(1),
                                partnerRank = rank,
                                isPrimaryConcept = true,
                                curriculumRank = rank,
                                hasCloze = rs.getInt(3) != 0,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun fetchCandidateDetails(meta: List<CurriculumMeta>, mode: DictionaryMode): List<WordCardCandidate> {
        if (meta.isEmpty()) return emptyList()
        val sql = DictionaryRepository.learningCandidatesDetailsSql(meta.size, mode)
        val args = DictionaryRepository.learningCandidatesDetailsArgs(meta.map { it.id }, mode)
        val byId = HashMap<Long, WordCardCandidate>(meta.size)
        conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    val cand = WordCardCandidate(
                        entryId = rs.getLong(1),
                        language = Language.fromCode(rs.getString(2)),
                        headword = rs.getString(3),
                        preview = rs.getString(7).orEmpty(),
                        pos = PartOfSpeech.fromCode(rs.getString(4)),
                        frequency = rs.getInt(5),
                        topic = rs.getString(6),
                        exampleTg = rs.getString(8),
                        examplePartner = rs.getString(9),
                        previewRu = rs.getString(10),
                        clozeEn = rs.getString(11),
                        clozeRu = rs.getString(12),
                        clozeTgSentence = rs.getString(13),
                        clozeHintEn = rs.getString(14),
                        clozeHintRu = rs.getString(15),
                        clozeAcceptedEn = rs.getString(16)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                        clozeAcceptedRu = rs.getString(17)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                        clozeDifficulty = rs.getObject(18)?.let { (it as Number).toInt() },
                    )
                    byId[cand.entryId] = cand
                }
            }
        }
        return meta.mapNotNull { m ->
            val row = byId[m.id] ?: return@mapNotNull null
            if (row.preview.isBlank()) return@mapNotNull null
            row.copy(
                partnerRank = m.partnerRank,
                isPrimaryConcept = m.isPrimaryConcept,
                curriculumRank = m.curriculumRank,
            )
        }
    }

    @Test
    fun frequencyWordListOrderingAndDeduplication() {
        val rareOrArchaic = setOf("инҷониб", "валек", "валекин", "ҳу", "бадон", "эдар", "ҳува", "маа")
        for (mode in listOf(DictionaryMode.TJ_EN, DictionaryMode.TJ_RU)) {
            val ordered = queryCurriculum(mode)
            val topMeta = DictionaryRepository.selectCurriculum(ordered, emptySet(), 0, 40)
            val top = fetchCandidateDetails(topMeta, mode)
            assertEquals(40, top.size)
            for (item in top) {
                assertFalse("Unexpected rare/archaic word ${item.headword} in top 40 for $mode", item.headword in rareOrArchaic)
                assertTrue(item.isPrimaryConcept)
                assertTrue(item.frequency >= 70)
            }
            val ranks = top.mapNotNull { it.partnerRank }
            assertEquals(40, ranks.size)
            assertEquals("Duplicate partnerRank in top 40 for $mode", 40, ranks.toSet().size)
            assertEquals("Non-monotonic partnerRank in top 40 for $mode", ranks.sorted(), ranks)
        }
    }

    @Test
    fun learningCandidatesExcludingIdsAndStartOffset() {
        val ordered = queryCurriculum(DictionaryMode.TJ_EN)
        val first500 = DictionaryRepository.selectCurriculum(ordered, emptySet(), 0, 500)
        assertEquals(500, first500.size)
        val excluded = first500.map { it.id }.toSet()

        val nextBatch = DictionaryRepository.selectCurriculum(ordered, excluded, 0, 20)
        assertEquals(20, nextBatch.size)
        assertTrue(nextBatch.all { it.id !in excluded })
        assertEquals(501, nextBatch.first().curriculumRank)

        val offsetMeta = DictionaryRepository.selectCurriculum(ordered, emptySet(), 150, 15)
        val offsetDetails = fetchCandidateDetails(offsetMeta, DictionaryMode.TJ_EN)
        assertEquals(15, offsetDetails.size)
        assertEquals(151, offsetDetails.first().curriculumRank)
        assertFalse(offsetDetails.any { it.headword == "инҷониб" })
    }

    @Test
    fun learningCandidatesForEntryIdsCanonicalizesAndDeduplicates() {
        val waterEn = exact(listOf(TextNormalizer.searchKey("water")), setOf(Language.ENGLISH), DictionaryMode.TJ_EN, 3)
            .first { it.headword == "water" }
        val waterRu = exact(listOf(TextNormalizer.searchKey("вода")), setOf(Language.RUSSIAN), DictionaryMode.TJ_RU, 3)
            .first { it.headword == "вода" }
        val obTg = exact(listOf(TextNormalizer.searchKey("об")), setOf(Language.TAJIK), DictionaryMode.TJ_EN, 3)
            .first { it.headword == "об" && it.language == Language.TAJIK }

        val resolved = queryCanonicalSavedCandidates(listOf(waterEn.id, waterRu.id, obTg.id), DictionaryMode.TJ_EN)
        assertEquals(1, resolved.size)
        assertEquals(obTg.id, resolved.first().entryId)
        assertEquals("об", resolved.first().headword)
        assertTrue(resolved.first().partnerRank != null)
    }

    @Test
    fun witnessedSavedPracticeChecksCanonicalProgressRatherThanSourceReceipt() {
        val mode = DictionaryMode.TJ_EN
        val source = exact(listOf(TextNormalizer.searchKey("water")), setOf(Language.ENGLISH), mode, 3)
            .first { it.headword == "water" }
        val target = exact(listOf(TextNormalizer.searchKey("об")), setOf(Language.TAJIK), mode, 3)
            .first { it.headword == "об" && it.language == Language.TAJIK }
        assertTrue(source.id != target.id)
        val mapped = conn.prepareStatement(DictionaryRepository.learningCandidatesForEntryIdsSql(1, mode)).use { stmt ->
            DictionaryRepository.learningCandidatesForEntryIdsArgs(listOf(source.id), mode)
                .forEachIndexed { index, arg -> stmt.setString(index + 1, arg) }
            stmt.executeQuery().use { rs ->
                assertTrue(rs.next())
                assertEquals(source.id, rs.getLong(1))
                val id = rs.getLong(11)
                assertFalse(rs.next())
                id
            }
        }
        assertEquals(target.id, mapped)
        val sha = "a".repeat(64)
        val fresh = FavoriteEntity(
            source.id, "en", source.headword, source.preview, 9,
            savedSourceReceipt = "dictionary-entry:v1:$sha:${source.id}",
        )
        val old = FlashcardEntity(mapped, "tg", target.headword, target.preview, 4, 7, 2.5, 123)
        assertTrue(SavedPracticeAdmission.provesSource(sha, fresh))
        assertFalse(SavedPracticeAdmission.provesSource("b".repeat(64), fresh))
        assertFalse(SavedPracticeAdmission.provesSource(sha, fresh.copy(savedSourceReceipt = null)))
        assertTrue(SavedPracticeAdmission.permitsTarget(sha, mapped, null))
        assertFalse(SavedPracticeAdmission.permitsTarget(sha, mapped, old))
        assertFalse(SavedPracticeAdmission.permitsTarget(
            sha, mapped, old.copy(canonicalReviewReceipt = SavedPracticeAdmission.targetReceipt(sha, source.id)),
        ))
        assertTrue(SavedPracticeAdmission.permitsTarget(
            sha, mapped, old.copy(canonicalReviewReceipt = SavedPracticeAdmission.targetReceipt(sha, mapped)),
        ))
        assertEquals(null, old.canonicalReviewReceipt)
        assertEquals(4, old.repetitions)
    }

    @Test
    fun freshBundledSaveYieldsPracticeWithLocalTajikEnglishSettings() = runBlocking<Unit> {
        val settings = SettingsRepository(InMemoryPreferences())
        assertTrue(settings.syncCode.first().isEmpty())
        assertTrue(settings.linkedBuddyCode.first().isEmpty())
        val mode = DictionaryMode.TJ_EN
        settings.setMode(mode)
        assertEquals(mode, settings.mode.first())
        settings.setStudyMode(mode)
        val hit = exact(listOf(TextNormalizer.searchKey("об")), setOf(Language.TAJIK), mode, 3)
            .first { it.language == Language.TAJIK && it.headword == "об" }
        val saved = FavoriteEntity(hit.id, hit.language.code, hit.headword, hit.preview, addedAt = 1_000L)
        val deck = queryCanonicalSavedCandidates(listOf(saved.entryId), settings.studyMode.first())
        val selected = WordGameEngine.buildRoundQueue(
            candidates = deck, progressById = emptyMap(), nowMs = 2_000L, roundSize = 1,
        )
        val item = WordGameEngine.makeRoundItems(
            selected = selected,
            allPool = deck,
            fallbackDistractors = listOf("pencil", "school", "book"),
            progressById = emptyMap(),
            studyMode = settings.studyMode.first(),
        ).single()
        assertEquals(saved.entryId, item.card.entryId)
        assertEquals(saved.headword, item.card.headword)
        assertEquals(AnswerCheckResult.Exact, WordGameEngine.checkTypedAnswer("water", item.targetAnswer, item.acceptedAnswers))
        assertEquals(AnswerCheckResult.Wrong, WordGameEngine.checkTypedAnswer("pencil", item.targetAnswer, item.acceptedAnswers))
        assertTrue(settings.syncCode.first().isEmpty())
    }

    private fun queryCanonicalSavedCandidates(ids: List<Long>, mode: DictionaryMode): List<WordCardCandidate> {
        val sql = DictionaryRepository.learningCandidatesForEntryIdsSql(ids.size, mode)
        val args = DictionaryRepository.learningCandidatesForEntryIdsArgs(ids, mode)
        val seen = HashSet<Long>()
        val resolved = ArrayList<WordCardCandidate>()
        conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    val canonicalId = rs.getLong(11)
                    val preview = rs.getString(7).orEmpty()
                    if (preview.isBlank() || !seen.add(canonicalId)) continue
                    resolved += WordCardCandidate(
                        entryId = canonicalId,
                        language = Language.fromCode(rs.getString(2)),
                        headword = rs.getString(3),
                        preview = preview,
                        pos = PartOfSpeech.fromCode(rs.getString(4)),
                        frequency = rs.getInt(5),
                        topic = rs.getString(6),
                        exampleTg = rs.getString(8),
                        examplePartner = rs.getString(9),
                        partnerRank = rs.getObject(10)?.let { (it as Number).toInt() },
                    )
                }
            }
        }
        return resolved
    }

    @Test
    fun placementPoolUsesCurriculumRanks() {
        val bands = listOf(1 to 250, 251 to 1000, 1001 to 3000, 3001 to 20000)
        val sql = DictionaryRepository.placementPoolSql(DictionaryMode.TJ_EN)
        val pool = ArrayList<WordCardCandidate>(100)
        for ((lo, hi) in bands) {
            conn.prepareStatement(sql).use { st ->
                st.setString(1, DictionaryMode.TJ_EN.partner.code)
                st.setString(2, Language.RUSSIAN.code)
                st.setInt(3, lo)
                st.setInt(4, hi)
                st.executeQuery().use { rs ->
                    while (rs.next()) {
                        val rank = rs.getObject(8)?.let { (it as Number).toInt() }
                        pool += WordCardCandidate(
                            entryId = rs.getLong(1),
                            language = Language.fromCode(rs.getString(2)),
                            headword = rs.getString(3),
                            preview = rs.getString(7).orEmpty(),
                            pos = PartOfSpeech.fromCode(rs.getString(4)),
                            frequency = rs.getInt(5),
                            topic = rs.getString(6),
                            exampleTg = null,
                            examplePartner = null,
                            partnerRank = rank,
                            isPrimaryConcept = true,
                            curriculumRank = rank,
                        )
                    }
                }
            }
        }
        assertTrue(pool.isNotEmpty())
        assertTrue(pool.all { it.curriculumRank != null })
        val questions = WordGameEngine.buildPlacementQuestions(pool)
        assertEquals(12, questions.size)
        assertEquals(setOf(1, 2, 3, 4), questions.map { it.tier }.toSet())
    }

    @Test
    fun curriculumMatchesSharedGoldenOrderAndCollocationGating() {
        for ((mode, rel) in listOf(
            DictionaryMode.TJ_EN to "shared/spec/learn_order_en.txt",
            DictionaryMode.TJ_RU to "shared/spec/learn_order_ru.txt",
        )) {
            val file = listOf("../$rel", rel).map(::File).first { it.exists() }
            val expectedIds = file.readLines().filter { it.isNotBlank() }.map { it.substringBefore('\t').toLong() }
            assertEquals(500, expectedIds.size)
            val actualIds = queryCurriculum(mode).take(500).map { it.id }
            assertEquals("Curriculum mismatch for $mode", expectedIds, actualIds)
        }

        val top1000EnMeta = queryCurriculum(DictionaryMode.TJ_EN).take(1000)
        val top1000En = buildList {
            for (chunk in top1000EnMeta.chunked(400)) addAll(fetchCandidateDetails(chunk, DictionaryMode.TJ_EN))
        }
        assertTrue(top1000En.all { it.frequency >= 40 })
        val top150Targets = top1000En.take(150).map { WordGameEngine.primaryTargetWord(it.preview).lowercase() }.toSet()
        for (core in listOf("i", "you", "what", "no", "good", "house", "school", "water")) {
            assertTrue("Expected '$core' in top 150 EN curriculum", core in top150Targets)
        }

        // Verify collocation gating in DB: secondary school strictly after both school and secondary
        val allEn = queryCurriculum(DictionaryMode.TJ_EN)
        val rankById = allEn.associate { it.id to it.curriculumRank }
        fun tgIdForHeadword(tg: String): Long =
            exact(listOf(TextNormalizer.searchKey(tg)), setOf(Language.TAJIK), DictionaryMode.TJ_EN, 5)
                .first { it.headword == tg }.id
        val rSchool = rankById.getValue(tgIdForHeadword("мактаб"))
        val rSecondary = rankById.getValue(tgIdForHeadword("пайрав"))
        val rSecSchool = rankById.getValue(tgIdForHeadword("мактаби миёна"))
        assertTrue("Expected secondary school ($rSecSchool) after school ($rSchool)", rSecSchool > rSchool)
        assertTrue("Expected secondary school ($rSecSchool) after secondary ($rSecondary)", rSecSchool > rSecondary)

        // Runtime collocation gating in WordGameEngine.buildRoundQueue
        val school = WordCardCandidate(1L, Language.TAJIK, "мактаб", "school", PartOfSpeech.NOUN, 98, "education", null, null, curriculumRank = 130)
        val secondary = WordCardCandidate(2L, Language.TAJIK, "пайрав", "secondary", PartOfSpeech.ADJECTIVE, 75, null, null, null, curriculumRank = 1478)
        val secSchool = WordCardCandidate(3L, Language.TAJIK, "мактаби миёна", "secondary school", PartOfSpeech.NOUN, 85, "education", null, null, curriculumRank = 200)
        val book = WordCardCandidate(4L, Language.TAJIK, "китоб", "book", PartOfSpeech.NOUN, 95, "education", null, null, curriculumRank = 250)

        val gatedRound = WordGameEngine.buildRoundQueue(
            candidates = listOf(school, secSchool, book, secondary),
            progressById = emptyMap(),
            roundSize = 2,
        )
        assertEquals(listOf(1L, 4L), gatedRound.map { it.entryId })

        val now = 1_000_000L
        val studied1 = WordProgressSnapshot(
            entryId = 1L, masteryStage = 2, stabilityDays = 5.0, repetitions = 2,
            lastReviewedAtMs = now, nextReviewAtMs = now + 86_400_000L,
        )
        val studied2 = WordProgressSnapshot(
            entryId = 2L, masteryStage = 2, stabilityDays = 5.0, repetitions = 2,
            lastReviewedAtMs = now, nextReviewAtMs = now + 86_400_000L,
        )
        val ungatedRound = WordGameEngine.buildRoundQueue(
            candidates = listOf(school, secSchool, book, secondary),
            progressById = mapOf(1L to studied1, 2L to studied2),
            nowMs = now,
            roundSize = 2,
        )
        assertEquals(listOf(3L, 4L), ungatedRound.map { it.entryId })
    }

    @Test
    fun lingvistTargetLanguageTrainerGeneratesEnglishChallengesAndAcceptsSynonyms() {
        val candidates = listOf(
            WordCardCandidate(1L, Language.TAJIK, "хона", "house, home, room", PartOfSpeech.NOUN, 95, "home", "Ин хона калон аст.", "This house is big."),
            WordCardCandidate(2L, Language.TAJIK, "рафтан", "to go, to leave", PartOfSpeech.VERB, 96, "verbs", "Ман ба мактаб меравам.", "I go to school."),
            WordCardCandidate(3L, Language.TAJIK, "китоб", "book", PartOfSpeech.NOUN, 94, "education", null, null),
            WordCardCandidate(4L, Language.TAJIK, "об", "water", PartOfSpeech.NOUN, 98, "food", null, null),
            WordCardCandidate(5L, Language.TAJIK, "мактаб", "school", PartOfSpeech.NOUN, 92, "education", null, null),
        )

        val items = WordGameEngine.makeRoundItems(
            selected = candidates.take(2),
            allPool = candidates,
            fallbackDistractors = listOf("салом", "дӯст"), // Cyrillic fallback must be ignored for English target!
            progressById = mapOf(
                2L to WordProgressSnapshot(entryId = 2L, masteryStage = 1, stabilityDays = 1.5, repetitions = 1, lastReviewedAtMs = 1000L, nextReviewAtMs = 2000L),
            ),
        )

        val houseItem = items[0]
        assertEquals(ChallengeKind.TYPING, houseItem.challengeKind)
        assertEquals("house", houseItem.targetAnswer)
        assertEquals("house", houseItem.buildTarget)
        assertTrue(houseItem.choices.contains("house"))
        // None of the synonyms ("home", "room") or Cyrillic words may appear as distractors
        assertFalse(houseItem.choices.contains("home"))
        assertFalse(houseItem.choices.contains("room"))
        assertTrue(houseItem.choices.all { it.all { ch -> ch.code < 0x0400 } })
        assertEquals("This ____ is big.", houseItem.clozeSentence)
        assertEquals("Ин хона калон аст.", houseItem.clozeTranslation)

        val goItem = items[1]
        assertEquals(ChallengeKind.TYPING, goItem.challengeKind)
        assertEquals("to go", goItem.targetAnswer)
        assertEquals("go", goItem.buildTarget)
        assertEquals("I ____ to school.", goItem.clozeSentence)

        // Synonym and bare-infinitive acceptance in checkTypedAnswer
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("house", houseItem.buildTarget, houseItem.acceptedAnswers),
        )
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("home", houseItem.buildTarget, houseItem.acceptedAnswers),
        )
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("go", goItem.buildTarget, goItem.acceptedAnswers),
        )
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("to go", goItem.buildTarget, goItem.acceptedAnswers),
        )
        assertEquals(
            AnswerCheckResult.Exact,
            WordGameEngine.checkTypedAnswer("leave", goItem.buildTarget, goItem.acceptedAnswers),
        )
        // 1-letter typo near-miss on 5+ letter English word
        assertEquals(
            AnswerCheckResult.TajikLetterNearMiss("house"),
            WordGameEngine.checkTypedAnswer("hause", houseItem.buildTarget, houseItem.acceptedAnswers),
        )
    }

    @Test
    fun collocationsIncludeSecondarySchoolAndCleanMaktabkhona() {
        val en = prefix(TextNormalizer.searchKey("secondary school"), setOf(Language.ENGLISH), DictionaryMode.TJ_EN, 10)
        assertEquals(Language.ENGLISH, en.first().language)
        assertEquals("secondary school", en.first().headword)
        assertTrue(en.first().preview.contains("мактаби миёна"))

        val ru = prefix(TextNormalizer.searchKey("средняя школа"), setOf(Language.RUSSIAN), DictionaryMode.TJ_RU, 10)
        assertEquals(Language.RUSSIAN, ru.first().language)
        assertEquals("средняя школа", ru.first().headword)
        assertTrue(ru.first().preview.contains("мактаби миёна"))

        val tg = prefix(TextNormalizer.searchKey("мактаби миёна"), setOf(Language.TAJIK), DictionaryMode.TJ_EN, 10)
        assertEquals(Language.TAJIK, tg.first().language)
        assertTrue(tg.first().preview.contains("secondary school"))

        val maktabkhona = exact(listOf(TextNormalizer.searchKey("мактабхона")), setOf(Language.TAJIK), DictionaryMode.TJ_EN, 3)
        assertEquals("school building", maktabkhona.first().preview)
    }

    @Test
    fun matchesSharedSearchGoldenCases() {
        val file = listOf("../shared/spec/search_golden.json", "shared/spec/search_golden.json")
            .map(::File)
            .first { it.exists() }
        val lines = file.readLines().filter { it.trim().startsWith("{") }
        assertTrue("Expected golden cases in ${file.path}", lines.size >= 10)
        fun field(line: String, key: String): String? =
            Regex(""""$key"\s*:\s*"([^"]+)"""").find(line)?.groupValues?.get(1)
        for (line in lines) {
            val modeStr = field(line, "mode")!!
            val mode = if (modeStr == "tjEn") DictionaryMode.TJ_EN else DictionaryMode.TJ_RU
            val query = field(line, "query")!!
            val expectedFirst = Regex(""""first"\s*:\s*\[\s*"([^"]+)"""").find(line)!!.groupValues[1]
            val expectedPreview = field(line, "previewContains")
            val matchKind = field(line, "matchKind")
            val phrasesContain = field(line, "phrasesContain")
            val key = TextNormalizer.searchKey(query)

            val t0 = System.nanoTime()
            val hits = if (matchKind == "allTokens") {
                val groups = DictionaryRepository.phraseTokenVariants(key, mode.languages)
                query(
                    DictionaryRepository.allTokensPhraseSql(groups.map { it.size }, mode.languages.size, 10),
                    DictionaryRepository.allTokensPhraseArgs(groups, mode.languages, mode),
                )
            } else {
                prefix(key, mode.languages, mode, 10)
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue("Query '$query' took ${elapsedMs}ms (> 50ms)", elapsedMs < 50.0)
            assertTrue("No hits for golden query '$query' ($mode)", hits.isNotEmpty())
            val actualFirst = "${hits.first().language.code}:${hits.first().headword}"
            assertEquals("Golden mismatch for '$query' ($mode)", expectedFirst, actualFirst)
            if (expectedPreview != null) {
                assertTrue(
                    "Golden preview mismatch for '$query' ($mode): got '${hits.first().preview}', expected '$expectedPreview'",
                    hits.first().preview.contains(expectedPreview),
                )
            }
            if (phrasesContain != null) {
                val phrases = query(
                    DictionaryRepository.phrasesContainingSql(mode.languages.size, excludeId = false, limit = 8),
                    DictionaryRepository.phrasesContainingArgs(key, mode.languages, mode, excludingId = null),
                )
                assertTrue(
                    "Expected phrase '$phrasesContain' for '$query', got ${phrases.map { it.headword }}",
                    phrases.any { it.headword == phrasesContain },
                )
            }
        }
    }

    @Test
    fun bundledClozeCardsLoadWithPreferClozeAndStarterSelection() {
        val clozeMeta = queryCurriculum(DictionaryMode.TJ_EN, preferCloze = true).take(60)
        val clozePool = fetchCandidateDetails(clozeMeta, DictionaryMode.TJ_EN)
        assertTrue(clozePool.size >= 40)
        assertTrue(clozePool.take(20).all { it.hasClozeCard })

        val starterRound = WordGameEngine.buildRoundQueue(
            candidates = clozePool,
            progressById = emptyMap(),
            roundSize = 3,
            preferStarterCloze = true,
        )
        assertEquals(3, starterRound.size)
        assertTrue(starterRound.all { it.hasClozeCard && it.clozeDifficulty == 1 })

        // Placement offset rotation keeps cloze cards ahead of non-cloze cards
        for (offset in listOf(500, 2500)) {
            val rotatedMeta = DictionaryRepository.selectCurriculum(
                ordered = queryCurriculum(DictionaryMode.TJ_EN, preferCloze = true),
                excludingIds = emptySet(),
                startOffset = offset,
                limit = 30,
                preferCloze = true,
            )
            val rotatedPool = fetchCandidateDetails(rotatedMeta, DictionaryMode.TJ_EN)
            assertTrue(rotatedPool.take(15).all { it.hasClozeCard })
        }

        // Every bundled cloze card has 1..2 words in each non-null EN/RU/UZ blank
        val blankRe = Regex("\\{\\{([^{}]+)\\}\\}")
        conn.prepareStatement("SELECT en_cloze, ru_cloze, uz_cloze FROM cloze_cards").use { st ->
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    var hasAny = false
                    for (col in 1..3) {
                        val tmpl = rs.getString(col) ?: continue
                        hasAny = true
                        val match = blankRe.find(tmpl)
                        assertTrue("Expected single blank in $tmpl", match != null)
                        val words = match!!.groupValues[1].trim().split(Regex("\\s+"))
                        assertTrue("Expected <=2 words in blank '$tmpl'", words.size in 1..2)
                    }
                    assertTrue("Expected at least one non-null cloze template", hasAny)
                }
            }
        }
    }

    @Test
    fun placementPoolUsesClozeCardsAcrossTiersAndStatsFormatterAvoidsRawJson() {
        val bands = listOf(1 to 250, 251 to 1000, 1001 to 3000, 3001 to 20000)
        for (mode in listOf(DictionaryMode.TJ_EN, DictionaryMode.TJ_RU)) {
            val sql = DictionaryRepository.placementPoolSql(mode)
            val combined = ArrayList<WordCardCandidate>()
            for ((lo, hi) in bands) {
                conn.prepareStatement(sql).use { st ->
                    st.setString(1, mode.partner.code)
                    st.setString(2, Language.RUSSIAN.code)
                    st.setInt(3, lo)
                    st.setInt(4, hi)
                    st.executeQuery().use { rs ->
                        while (rs.next()) {
                            val rank = (rs.getObject(8) as? Number)?.toInt()
                            combined += WordCardCandidate(
                                entryId = rs.getLong(1),
                                language = Language.fromCode(rs.getString(2)),
                                headword = rs.getString(3),
                                preview = rs.getString(7).orEmpty(),
                                pos = PartOfSpeech.fromCode(rs.getString(4)),
                                frequency = rs.getInt(5),
                                topic = rs.getString(6),
                                exampleTg = null,
                                examplePartner = null,
                                partnerRank = rank,
                                isPrimaryConcept = true,
                                curriculumRank = rank,
                                previewRu = rs.getString(9),
                                clozeEn = rs.getString(10),
                                clozeRu = rs.getString(11),
                                clozeTgSentence = rs.getString(12),
                                clozeHintEn = rs.getString(13),
                                clozeHintRu = rs.getString(14),
                                clozeAcceptedEn = rs.getString(15)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                                clozeAcceptedRu = rs.getString(16)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                                clozeDifficulty = (rs.getObject(17) as? Number)?.toInt(),
                            )
                        }
                    }
                }
            }
            assertTrue(combined.size >= 40)
            assertTrue(combined.all { it.hasClozeCard })
            val questions = WordGameEngine.buildPlacementQuestions(combined)
            assertEquals(12, questions.size)
            assertEquals(setOf(1, 2, 3, 4), questions.map { it.tier }.toSet())
            for (q in questions) {
                assertTrue(WordGameEngine.clozePromptAndAnswers(q.candidate, mode) != null)
            }
        }

        val parsed = parseDictionaryStats("""{"tg": 18731, "ru": 24301, "en": 21363, "translations": 209522, "cloze_cards": 638}""")
        val formatted = formatDictionaryStatsSummary(parsed, "Tajik", "Russian", "English", "Translations", "Practice sentences")
        assertTrue(formatted != null && '{' !in formatted && '"' !in formatted)
        assertTrue(formatted!!.contains("18") && formatted.contains("638"))
    }
}
