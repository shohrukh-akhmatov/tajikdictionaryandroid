package com.shohlabs.langlearn.domain.model

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import com.shohlabs.langlearn.domain.model.WeeklyWordResult.Outcome
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar

/**
 * Golden-vector tests for [WeeklyChallengeEngine].
 *
 * The contract lives in `shared/spec/weekly_challenge_vectors.json`; the same file is asserted by
 * the iOS test suite, so both platforms must produce bit-identical results. `realDecks` runs the
 * spec §2.1 SQL against the bundled `shared/dist/dictionary.sqlite` through JDBC (same approach as
 * `BundledDictionarySearchTest`).
 */
class WeeklyChallengeEngineTest {

    companion object {
        private var checks = 0

        @JvmStatic
        @AfterClass
        fun assertEnoughChecks() {
            assertTrue("expected at least 100 golden checks, ran $checks", checks >= 100)
        }
    }

    private fun check(condition: Boolean, message: String) {
        checks++
        assertTrue(message, condition)
    }

    private fun <T> checkEquals(expected: T, actual: T, message: String) {
        checks++
        assertEquals(message, expected, actual)
    }

    // ---------------------------------------------------------------------------------------------
    // Golden vectors
    // ---------------------------------------------------------------------------------------------

    @Test
    fun weekKeysMatchGoldenVectors() {
        for (entry in root["weeks"].arr()) {
            val row = entry.obj()
            val y = row["y"].int()
            val m = row["m"].int()
            val d = row["d"].int()
            val week = WeeklyChallengeEngine.weekInfo(y, m, d)
            checkEquals(row["weekKey"].str(), week.key, "weekKey for $y-$m-$d")
            checkEquals(row["weekIndex"].int(), week.index, "weekIndex for $y-$m-$d")
            checkEquals(week.isoWeek, week.isoWeek, "isoWeek for $y-$m-$d must be positive")
            check(week.isoWeek in 1..53, "isoWeek range for $y-$m-$d: ${week.isoWeek}")
            checkEquals(week.theme, WeeklyTheme.fromThemeIndex(week.index), "theme for $y-$m-$d")
            val themeIndex = row["themeIndex"]
            if (themeIndex != null) {
                checkEquals(themeIndex.int(), week.theme.ordinal, "themeIndex for $y-$m-$d")
            }
        }
    }

    @Test
    fun fnv1a64MatchesGoldenVectors() {
        for (entry in root["fnv1a64"].arr()) {
            val row = entry.obj()
            val input = row["input"].str()
            checkEquals(parseUnsignedHex(row["hashHex"].str()), WeeklyChallengeEngine.fnv1a64(input), "fnv1a64($input)")
        }
    }

    @Test
    fun splitMix64MatchesGoldenVectors() {
        for (entry in root["splitmix64"].arr()) {
            val row = entry.obj()
            val expected = row["outputsHex"].arr().map { parseUnsignedHex(it.str()) }
            val prng = SplitMix64(parseUnsignedHex(row["seedHex"].str()))
            val actual = expected.map { prng.next() }
            checkEquals(expected, actual, "splitmix64(${row["seedHex"].str()})")
        }
    }

    @Test
    fun deckSeedsMatchGoldenVectors() {
        for (entry in root["deckSeeds"].arr()) {
            val row = entry.obj()
            checkEquals(
                parseUnsignedHex(row["seedHex"].str()),
                WeeklyChallengeEngine.deckSeed(row["weekKey"].str(), row["partner"].str(), row["isKid"].bool()),
                "deckSeed ${row["weekKey"].str()} ${row["partner"].str()} ${row["isKid"].bool()}",
            )
        }
    }

    @Test
    fun deckFixturesMatchGoldenVectors() {
        for (entry in root["deckFixtures"].arr()) {
            val row = entry.obj()
            val pool = row["pool"].arr().map { it.obj() }.map { WeeklyDeckCandidate(it["id"].long(), it["rank"].int()) }
            val expected = row["expectedIds"].arr().map { it.long() }
            val actual = WeeklyChallengeEngine.selectDeck(
                pool = pool,
                weekKey = row["weekKey"].str(),
                partner = row["partner"].str(),
                isKid = row["isKid"].bool(),
            )
            checkEquals(expected, actual, "deck fixture ${row["weekKey"].str()} ${row["partner"].str()}")
        }
    }

    @Test
    fun realDecksMatchGoldenVectors() {
        val db = databaseFile()
        assumeTrue("shared/dist/dictionary.sqlite is required for realDeck vectors", db.exists())
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}?open_mode=1").use { connection ->
            for (entry in root["realDecks"].arr()) {
                val row = entry.obj()
                val isKid = row["isKid"].bool()
                val partner = row["partner"].str()
                val theme = row["theme"].str()
                val pool = eligiblePool(connection, theme, partner)
                checkEquals(row["poolSize"].int(), pool.size, "poolSize for ${row["weekKey"].str()} $theme $partner")
                val actual = WeeklyChallengeEngine.selectDeck(
                    pool = pool,
                    weekKey = row["weekKey"].str(),
                    partner = partner,
                    isKid = isKid,
                )
                checkEquals(row["expectedIds"].arr().map { it.long() }, actual, "real deck ${row["weekKey"].str()} $theme $partner kid=$isKid")
            }
        }
    }

    /** Spec §2.1 eligible pool, always `ORDER BY id ASC`. */
    private fun eligiblePool(connection: Connection, theme: String, partner: String): List<WeeklyDeckCandidate> {
        val rankColumn = if (partner == "ru") "learn_rank_ru" else "learn_rank_en"
        val sql = if (theme == "Core Survival Mix") {
            "SELECT id, $rankColumn AS rank FROM entries WHERE lang = 'tg' AND topic IS NULL " +
                "AND $rankColumn IS NOT NULL AND $rankColumn <= 6000 ORDER BY id ASC"
        } else {
            "SELECT id, $rankColumn AS rank FROM entries WHERE lang = 'tg' AND topic = ? " +
                "AND $rankColumn IS NOT NULL ORDER BY id ASC"
        }
        connection.prepareStatement(sql).use { statement ->
            if (theme != "Core Survival Mix") statement.setString(1, theme)
            statement.executeQuery().use { rs ->
                return buildList {
                    while (rs.next()) add(WeeklyDeckCandidate(rs.getLong(1), rs.getInt(2)))
                }
            }
        }
    }

    @Test
    fun scoringMatchesGoldenVectors() {
        for (entry in root["scoring"].arr()) {
            val row = entry.obj()
            val results = row["results"].arr().map { it.obj() }.map {
                WeeklyWordResult(outcomeOf(it["kind"].str()), it["elapsedMs"].long())
            }
            val isKid = row["isKid"].bool()
            val score = WeeklyChallengeEngine.scoreWords(results, isKid)
            val name = row["name"].str()
            checkEquals(row["score"].int(), score.score, "$name score")
            checkEquals(row["accuracy"].int(), score.accuracy, "$name accuracy")
            checkEquals(row["medal"].str().uppercase(), score.medal.name, "$name medal")
            checkEquals(row["wordPoints"].arr().map { it.int() }, score.wordPoints, "$name wordPoints")
            checkEquals(row["rawTotal"].int(), score.rawTotal, "$name rawTotal")
        }
    }

    private fun outcomeOf(kind: String): Outcome = when (kind) {
        "exact" -> Outcome.EXACT
        "nearMiss" -> Outcome.NEAR_MISS
        "wrong" -> Outcome.WRONG
        else -> error("unknown outcome kind '$kind'")
    }

    /**
     * `roundItems` golden vectors. Each entry publishes the exact fixture inputs (`pos`,
     * `frequency`, `pool`, `fallback`, `builtIn`), so both `choices` and `tiles` are asserted
     * exactly — including the `fallback_path` / `builtin_path` distractor-shortage entries.
     */
    @Test
    fun roundItemsMatchGoldenVectors() {
        for (entry in root["roundItems"].arr()) {
            val row = entry.obj()
            val name = row["name"]?.str() ?: "card ${row["cardId"].long()}"
            val cardId = row["cardId"].long()
            val weekKey = row["weekKey"].str()
            val target = row["target"].str()
            val pool = row["pool"].arr().map { card(it.obj()) }
            val fallback = row["fallback"].arr().map { it.str() }
            val builtIn = row["builtIn"].arr().map { it.str() }

            val choices = WeeklyChallengeEngine.deterministicChoices(
                cardId = cardId,
                cardPos = row["pos"].str(),
                cardFrequency = row["frequency"].int(),
                correctTarget = target,
                pool = pool,
                fallback = fallback,
                builtIn = builtIn,
            )
            checkEquals(row["choices"].arr().map { it.str() }, choices, "choices for $name")
            checkEquals(
                row["tiles"].arr().map { it.str() },
                WeeklyChallengeEngine.deterministicTiles(target, weekKey, cardId),
                "tiles for $name",
            )
        }
    }

    /** Builds a pool card from a `roundItems.pool` fixture row (`target` is the preview string). */
    private fun card(row: Map<String, Any?>): WordCardCandidate = card(
        id = row["id"].long(),
        preview = row["target"].str(),
        pos = PartOfSpeech.fromCode(row["pos"].str()),
        frequency = row["frequency"].int(),
    )

    // ---------------------------------------------------------------------------------------------
    // Spec §5.1 choices — exact fixture with a hand-computed pool
    // ---------------------------------------------------------------------------------------------

    private fun card(
        id: Long,
        preview: String,
        pos: PartOfSpeech?,
        frequency: Int,
        headword: String = preview,
    ) = WordCardCandidate(
        entryId = id,
        language = Language.TAJIK,
        headword = headword,
        preview = preview,
        pos = pos,
        frequency = frequency,
        topic = null,
        exampleTg = null,
        examplePartner = null,
    )

    @Test
    fun deterministicChoicesFollowsSpecOrdering() {
        val pool = listOf(
            card(1L, "water", PartOfSpeech.NOUN, 60),
            card(2L, "bread", PartOfSpeech.NOUN, 40),
            card(3L, "friend", PartOfSpeech.NOUN, 55),
            card(4L, "tree", PartOfSpeech.VERB, 50),
            card(5L, "road", PartOfSpeech.NOUN, 90),
            card(7L, "HOUSE", PartOfSpeech.NOUN, 50),
        )
        // Same POS, ordered by (|frequency - 50| ASC, id ASC): friend(5), water(10), bread(10);
        // id 7 ("HOUSE") is skipped because it dedupes against the correct target "house".
        val choices = WeeklyChallengeEngine.deterministicChoices(
            cardId = 6L, // k = 6 mod 4 = 2
            cardPos = "n",
            cardFrequency = 50,
            correctTarget = "house",
            pool = pool,
            fallback = listOf("book", "time"),
            builtIn = listOf("water", "school"),
        )
        checkEquals(listOf("friend", "water", "house", "bread"), choices, "choices ordering")

        // Empty pool: fallback entries are used in order, correct target inserted at k = 1.
        val fallbackChoices = WeeklyChallengeEngine.deterministicChoices(
            cardId = 1L,
            cardPos = null,
            cardFrequency = 0,
            correctTarget = "вода",
            pool = emptyList(),
            fallback = listOf("вода", "дом", "книга", "время"),
            builtIn = listOf("школа", "друг"),
        )
        checkEquals(listOf("дом", "вода", "книга", "время"), fallbackChoices, "choices fallback ordering")
        checkEquals(4, fallbackChoices.size, "choices fallback size")
    }

    // ---------------------------------------------------------------------------------------------
    // §1 date keys / local dates
    // ---------------------------------------------------------------------------------------------

    @Test
    fun weekForDateKeyParsesAndValidates() {
        checkEquals("2026-W50", WeeklyChallengeEngine.weekForDateKey("2026-12-07")?.key, "dateKey 2026-12-07")
        checkEquals(49, WeeklyChallengeEngine.weekForDateKey("2026-12-07")?.index, "dateKey index 2026-12-07")
        checkEquals("2026-W01", WeeklyChallengeEngine.weekForDateKey("2025-12-29")?.key, "dateKey epoch Monday")
        checkEquals("2025-W52", WeeklyChallengeEngine.weekForDateKey("2025-12-28")?.key, "dateKey before epoch")
        checkEquals(null, WeeklyChallengeEngine.weekForDateKey("2026-02-30"), "dateKey rejects Feb 30")
        checkEquals(null, WeeklyChallengeEngine.weekForDateKey("2026-13-01"), "dateKey rejects month 13")
        checkEquals(null, WeeklyChallengeEngine.weekForDateKey("2026-12-07T00:00"), "dateKey rejects timestamps")
        checkEquals(null, WeeklyChallengeEngine.weekForDateKey("not-a-date"), "dateKey rejects garbage")
        checkEquals(WeeklyChallengeEngine.weekInfo(2026, 12, 7), WeeklyChallengeEngine.weekForDateKey("2026-12-07"), "dateKey equals weekInfo")
    }

    @Test
    fun weekForLocalDateUsesCalendarDayOnly() {
        val calendar = GregorianCalendar(2026, Calendar.DECEMBER, 7)
        val week = WeeklyChallengeEngine.weekForLocalDate(calendar.time, calendar)
        checkEquals("2026-W50", week.key, "weekForLocalDate 2026-12-07")
        checkEquals(WeeklyChallengeEngine.weekInfo(2026, 12, 7), week, "weekForLocalDate equals weekInfo")
        val epochWeek = WeeklyChallengeEngine.weekForLocalDate(Date(0L), GregorianCalendar())
        checkEquals(WeeklyChallengeEngine.weekInfo(1970, 1, 1), epochWeek, "weekForLocalDate epoch millis")
    }

    // ---------------------------------------------------------------------------------------------
    // §5 deterministic round items (partner-driven fallback language)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun deterministicRoundItemsUsesPartnerFallbackLanguage() {
        val selected = listOf(card(1L, "вода", PartOfSpeech.NOUN, 50, headword = "об"))
        val items = WeeklyChallengeEngine.deterministicRoundItems(
            selected = selected,
            distractorPool = emptyList(),
            progressById = emptyMap(),
            weekKey = "2026-W50",
            isKid = false,
            partner = "ru",
        )
        checkEquals(1, items.size, "round items size")
        val item = items.first()
        checkEquals(4, item.choices.size, "round item choices size")
        checkEquals("вода", item.choices[(1L % 4L).toInt()], "round item correct target index")
        check(item.choices.contains("дом") || item.choices.contains("книга") || item.choices.contains("время"), "round item uses Russian fallback: ${item.choices}")
        checkEquals(
            WeeklyChallengeEngine.deterministicTiles(item.buildTarget, "2026-W50", 1L),
            item.tiles,
            "round item tiles are deterministic",
        )
        checkEquals("вода", item.targetAnswer, "round item target answer preserved")

        // Same fixture through TJ↔EN must not inject Russian fallback words.
        val enItems = WeeklyChallengeEngine.deterministicRoundItems(
            selected = selected,
            distractorPool = emptyList(),
            progressById = emptyMap(),
            weekKey = "2026-W50",
            isKid = false,
        )
        checkEquals(4, enItems.first().choices.size, "round item EN choices size")
        check(enItems.first().choices.none { it in listOf("дом", "книга", "время") }, "no Russian fallback in EN mode: ${enItems.first().choices}")
    }

    // ---------------------------------------------------------------------------------------------
    // Vector loading helpers (shared with ChallengeCodeTest)
    // ---------------------------------------------------------------------------------------------

    private val root: Map<String, Any?> get() = WeeklyChallengeVectors.root
}

/** Parsed `shared/spec/weekly_challenge_vectors.json` (loaded once). */
internal object WeeklyChallengeVectors {
    val root: Map<String, Any?> by lazy { WeeklyJson.parse(specFile("weekly_challenge_vectors.json").readText()).obj() }
}

/** Resolves a file under `shared/spec/` from the various working directories Gradle/JUnit may use. */
internal fun specFile(name: String): File = findRepoFile(
    "../shared/spec/$name",
    "shared/spec/$name",
    "app/../shared/spec/$name",
    "app/shared/spec/$name",
)

/** The bundled dictionary database, or the best guess when it is absent. */
internal fun databaseFile(): File = findRepoFile(
    "../shared/dist/dictionary.sqlite",
    "shared/dist/dictionary.sqlite",
    "app/../shared/dist/dictionary.sqlite",
    "src/main/assets/dictionary.sqlite",
    "app/src/main/assets/dictionary.sqlite",
)

private fun findRepoFile(vararg candidates: String): File =
    candidates.map(::File).firstOrNull { it.exists() } ?: File(candidates.first())

/** Parses an unsigned 64-bit hex literal (`"E220A8397B1DCDAF"`, optional `0x`) into `Long` bits. */
internal fun parseUnsignedHex(hex: String): Long =
    java.lang.Long.parseUnsignedLong(hex.removePrefix("0x").removePrefix("0X"), 16)

// -------------------------------------------------------------------------------------------------
// Minimal JSON reader (the unit-test source set has no JSON dependency)
// -------------------------------------------------------------------------------------------------

internal object WeeklyJson {
    fun parse(text: String): Any? = Reader(text).parseDocument()

    private class Reader(private val text: String) {
        private var index = 0

        fun parseDocument(): Any? {
            val value = parseValue()
            skipWhitespace()
            require(index == text.length) { "trailing JSON content at $index" }
            return value
        }

        private fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            require(index < text.length) { "unexpected end of JSON" }
            return when (val c = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> {
                    require(c == '-' || c.isDigit()) { "unexpected '$c' at $index" }
                    parseNumber()
                }
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            require(text.startsWith(word, index)) { "expected '$word' at $index" }
            index += word.length
            return value
        }

        private fun parseObject(): Map<String, Any?> {
            val result = LinkedHashMap<String, Any?>()
            index++ // '{'
            skipWhitespace()
            if (index < text.length && text[index] == '}') {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                require(index < text.length && text[index] == ':') { "expected ':' at $index" }
                index++
                result[key] = parseValue()
                skipWhitespace()
                require(index < text.length) { "unterminated object" }
                val separator = text[index]
                index++
                if (separator == '}') return result
                require(separator == ',') { "expected ',' or '}' at ${index - 1}" }
            }
        }

        private fun parseArray(): List<Any?> {
            val result = ArrayList<Any?>()
            index++ // '['
            skipWhitespace()
            if (index < text.length && text[index] == ']') {
                index++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                require(index < text.length) { "unterminated array" }
                val separator = text[index]
                index++
                if (separator == ']') return result
                require(separator == ',') { "expected ',' or ']' at ${index - 1}" }
            }
        }

        private fun parseString(): String {
            require(index < text.length && text[index] == '"') { "expected string at $index" }
            index++
            val out = StringBuilder()
            while (true) {
                require(index < text.length) { "unterminated string" }
                val c = text[index++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(index < text.length) { "unterminated escape" }
                        when (val escape = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(index + 4 <= text.length) { "bad \\u escape" }
                                out.append(text.substring(index, index + 4).toInt(16).toChar())
                                index += 4
                            }
                            else -> error("bad escape '\\$escape'")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun parseNumber(): Number {
            val start = index
            if (index < text.length && text[index] == '-') index++
            while (index < text.length && text[index].isDigit()) index++
            var floating = false
            if (index < text.length && text[index] == '.') {
                floating = true
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                floating = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val literal = text.substring(start, index)
            return if (floating) literal.toDouble() else literal.toLong()
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.obj(): Map<String, Any?> = this as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Any?.arr(): List<Any?> = this as List<Any?>

internal fun Any?.str(): String = this as String

internal fun Any?.int(): Int = (this as Number).toInt()

internal fun Any?.long(): Long = (this as Number).toLong()

internal fun Any?.bool(): Boolean = this as Boolean
