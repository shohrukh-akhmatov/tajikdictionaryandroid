package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Pure-Kotlin JSON serializer/parser (v1 favorites-only, v2 full learning backup, and
 * cross-platform multi-user `ProfileBackup v1`) using a schema shared with the iOS app.
 */
object FavoritesBackup {
    const val CURRENT_VERSION = 2
    const val PROFILE_BACKUP_FORMAT = "tajikdictionary.profile-backup"
    const val PROFILE_BACKUP_VERSION = 1
    // Keep this limit shared with the exact JSON checker below.
    private const val MAX_MIGRATION_VALUES = 500_000

    /**
     * Lower bounds for one emitted row in encodeProfiles: an object node and one
     * value node per unconditionally emitted field. Compact JSON bytes assume a
     * single ASCII byte per value, counting only field keys, punctuation and
     * braces. The real pretty-printed output always requires at least these.
     */
    internal enum class ProfileExportRow(val values: Int, val bytes: Int) {
        FAVORITES(6, 59),
        FLASHCARDS(25, 394),
        DAILY_LOGS(8, 117),
        WEEKLY_CHALLENGES(12, 189),
        GRAMMAR_TOPIC_PROGRESS(18, 277),
        GRAMMAR_TEST_ATTEMPTS(10, 125),
        HISTORY(7, 76),
        CHUNK_CARDS(17, 240),
        READER_DOCUMENTS(9, 107),
        GRADED_STORY_PROGRESS(6, 90),
        MEDIA_LESSON_PROGRESS(9, 142),
        ERROR_EVENTS(9, 105),
        COIN_LEDGER(8, 77),
        WEEKLY_HABIT(5, 63),
    }

    /** Cumulative conservative bound, not a substitute for exact byte preflight. */
    internal class ProfileExportBudget {
        private var remainingValues = MAX_MIGRATION_VALUES.toLong()
        private var remainingBytes = QualifiedFavoriteBackup.MAX_BYTES.toLong()

        fun consume(row: ProfileExportRow, count: Long): Boolean {
            // Divide before multiplying: even an impossibly large count cannot overflow.
            if (count < 0 || count > remainingValues / row.values || count > remainingBytes / row.bytes) {
                return false
            }
            remainingValues -= count * row.values
            remainingBytes -= count * row.bytes
            return true
        }
    }

    private val PROFILE_ID_RE = Regex("[A-Za-z0-9_-]{1,64}")

    data class PlacementBackup(
        val cefrLevel: String,
        val ceilingFreq: Int,
        val baselineWords: Int,
    )

    data class DiagnosticBackup(
        val grammarLevel: String?,
        val vocabLevel: String?,
        val listeningLevel: String?,
        val ieltsHigh: Boolean,
        val testedOutGrammarUnitIds: List<String>,
        val weakGrammarUnitIds: List<String>,
        val vocabFloorRank: Int
    )

    data class FullBackupData(
        val favorites: List<FavoriteEntity>,
        val flashcards: List<FlashcardEntity>,
        val dailyLogs: List<DailyStatsEntity>,
        val placement: PlacementBackup?,
        val diagnosticPlacement: DiagnosticBackup? = null,
    )

    data class ProfileSettingsBackup(
        val studyMode: String = DictionaryMode.TJ_EN.name,
        val dailyGoal: Int = 10,
        val placementLevel: String? = null,
        val placementCeilingFreq: Int = 100,
        val placementBaselineWords: Int = 0,
        val diagnosticGrammarLevel: String? = null,
        val diagnosticVocabLevel: String? = null,
        val diagnosticListeningLevel: String? = null,
        val diagnosticIeltsHigh: Boolean = false,
        val diagnosticTestedOutGrammarUnitIds: List<String> = emptyList(),
        val diagnosticWeakGrammarUnitIds: List<String> = emptyList(),
        val diagnosticVocabFloorRank: Int = 0,
    )

    data class ProfileEntryBackup(
        val profile: LearnerProfile,
        val settings: ProfileSettingsBackup,
        val favorites: List<FavoriteEntity>,
        val flashcards: List<FlashcardEntity>,
        val dailyLogs: List<DailyStatsEntity>,
        /** Weekly Challenges v1 state (spec §7); optional in the JSON for backward compatibility. */
        val weeklyChallenges: List<WeeklyChallengeEntity> = emptyList(),
        /** Deletion tombstones for removed favorites so two-device merges do not resurrect deletions. */
        val deletedFavoriteIds: List<Long> = emptyList(),
        /** Track 2A A0-C2 grammar progress & test attempts (additive v3 fields). */
        val grammarTopicProgress: List<GrammarTopicProgressEntity> = emptyList(),
        val grammarTestAttempts: List<GrammarTestAttemptEntity> = emptyList(),
        /** Additional v2 learner tables (additive fields; older backups decode as empty). */
        val history: List<HistoryEntity> = emptyList(),
        val chunkCards: List<ChunkCardEntity> = emptyList(),
        val readerDocuments: List<ReaderDocumentEntity> = emptyList(),
        val gradedStoryProgress: List<GradedStoryProgressEntity> = emptyList(),
        val mediaLessonProgress: List<MediaLessonProgressEntity> = emptyList(),
        val errorEvents: List<ErrorEventEntity> = emptyList(),
        val coinLedger: List<CoinLedgerEntity> = emptyList(),
        val weeklyHabit: List<WeeklyHabitEntity> = emptyList(),
        /** Timestamped deletion tombstones so a newer re-add on another device is not discarded. */
        val deletedFavoriteTombstones: Map<Long, Long> = emptyMap(),
    )

    data class MultiProfileBackupData(
        val format: String = PROFILE_BACKUP_FORMAT,
        val version: Int = PROFILE_BACKUP_VERSION,
        val exportedAtMs: Long,
        val activeProfileId: String,
        val profiles: List<ProfileEntryBackup>,
    )

    /**
     * Read-only migration routing. A legacy envelope is opaque; it is not safe
     * row/deletion/learner authority. The original file remains outside import
     * on any failure. Actual storage mutation requires a separate owner-bound
     * admission and durable acknowledgement; old import callers are unchanged.
     */
    internal sealed interface MigrationPreflight {
        fun originalBytes(): ByteArray

        enum class LegacyKind { FAVORITES_ARRAY, SINGLE_V1_V2, PROFILES_V1 }
        enum class LegacyVersion { BARE_ARRAY, ABSENT, V1, V2 }

        class LegacyOpaque internal constructor(
            val kind: LegacyKind, val version: LegacyVersion, private val original: ByteArray,
        ) : MigrationPreflight {
            override fun originalBytes(): ByteArray = original.copyOf()
        }

        class QualifiedV3 internal constructor(
            val envelope: QualifiedFavoriteBackup.Envelope, private val original: ByteArray,
        ) : MigrationPreflight {
            override fun originalBytes(): ByteArray = original.copyOf()
        }
    }

    private data class MigrationNumber(val token: String)
    private val qualifiedMarkers = setOf("qualifiedFavoriteVersion", "learnerIncarnation", "operations", "legacyUnresolved")
    private val profileRowArrays = setOf(
        "favorites", "flashcards", "progress", "dailyLogs", "weeklyChallenges",
        "grammarTopicProgress", "grammarTestAttempts",
    )
    // Cross-platform known nested arrays above; other historical tables remain
    // opaque inside a profile, but are not valid competing root payloads.
    private val profileRootConflicts = profileRowArrays + setOf(
        "placement", "diagnosticPlacement", "deletedFavoriteIds", "deletedFavoriteTombstones",
        "history", "chunkCards", "readerDocuments", "gradedStoryProgress",
        "mediaLessonProgress", "errorEvents", "coinLedger", "weeklyHabit",
    )

    private fun rejectMigration(): Nothing = throw IllegalArgumentException("Unsupported or malformed migration backup")

    private fun requireObjectArray(value: Any?): List<*> {
        val rows = value as? List<*> ?: rejectMigration()
        if (rows.any { it !is Map<*, *> }) rejectMigration()
        return rows
    }

    private fun validateLegacyProfileShape(value: Any?) {
        for (raw in requireObjectArray(value)) {
            val entry = raw as? Map<*, *> ?: rejectMigration()
            for (name in profileRowArrays) {
                if (entry.containsKey(name)) requireObjectArray(entry[name])
            }
            for (name in listOf("profile", "settings", "deletedFavoriteTombstones")) {
                if (entry.containsKey(name) && entry[name] !is Map<*, *>) rejectMigration()
            }
            if (entry.containsKey("deletedFavoriteIds") && entry["deletedFavoriteIds"] !is List<*>) rejectMigration()
        }
    }

    /**
     * Export exactly the bytes accepted by our bounded file checker. A rejected
     * snapshot is not truncated, and must never reach the selected output URI.
     * This does not confer import/restore authority on a legacy snapshot.
     */
    internal fun validatedProfileExportBytes(json: String): ByteArray? {
        if (json.length > QualifiedFavoriteBackup.MAX_BYTES) return null
        return try {
            val encoded = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(java.nio.CharBuffer.wrap(json))
            if (encoded.remaining() > QualifiedFavoriteBackup.MAX_BYTES) return null
            val bytes = ByteArray(encoded.remaining()).also { encoded.get(it) }
            val result = preflightMigration(bytes)
            if (result is MigrationPreflight.LegacyOpaque &&
                result.kind == MigrationPreflight.LegacyKind.PROFILES_V1 &&
                result.version == MigrationPreflight.LegacyVersion.V1
            ) bytes else null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.nio.charset.CharacterCodingException) {
            null
        }
    }

    /** Bounded byte read. Do not decode with replacement characters or route to a legacy merge. */
    internal fun inspectStream(input: java.io.InputStream): Boolean {
        val limit = QualifiedFavoriteBackup.MAX_BYTES
        val buffer = ByteArray(65536)
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() <= limit) {
            val n = input.read(buffer, 0, minOf(buffer.size, limit + 1 - bytes.size()))
            if (n == -1) {
                return try {
                    preflightMigration(bytes.toByteArray())
                    true
                } catch (_: IllegalArgumentException) { false }
            }
            if (n <= 0) return false
            bytes.write(buffer, 0, n)
        }
        return false
    }

    internal fun preflightMigration(bytes: ByteArray): MigrationPreflight {
        if (bytes.isEmpty() || bytes.size > QualifiedFavoriteBackup.MAX_BYTES) rejectMigration()
        val original = bytes.copyOf()
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(original)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) { rejectMigration() }
        val root = JsonReader(text, strictMigration = true).parseDocument()
        fun legacy(kind: MigrationPreflight.LegacyKind, version: MigrationPreflight.LegacyVersion) =
            MigrationPreflight.LegacyOpaque(kind, version, original)
        if (root is List<*>) {
            requireObjectArray(root)
            return legacy(MigrationPreflight.LegacyKind.FAVORITES_ARRAY, MigrationPreflight.LegacyVersion.BARE_ARRAY)
        }
        val obj = root as? Map<*, *> ?: rejectMigration()
        val version = if (obj.containsKey("version")) {
            (obj["version"] as? MigrationNumber)?.token ?: rejectMigration()
        } else null
        val format = if (obj.containsKey("format")) obj["format"] as? String ?: rejectMigration() else null
        val reservedQualified = version == "3" || format == QualifiedFavoriteBackup.FORMAT ||
            qualifiedMarkers.any(obj::containsKey)
        if (reservedQualified) {
            if (version != "3" || format != QualifiedFavoriteBackup.FORMAT) rejectMigration()
            // No fallback: a v3-shaped malformed/hybrid document must be refused.
            return MigrationPreflight.QualifiedV3(QualifiedFavoriteBackup.decode(original), original)
        }

        if (obj.containsKey("profiles")) {
            if ((format != null && format != PROFILE_BACKUP_FORMAT) || (version != null && version != "1") ||
                profileRootConflicts.any(obj::containsKey)) rejectMigration()
            if (obj["activeProfileId"] != null && obj["activeProfileId"] !is String) rejectMigration()
            if (obj["app"] != null && obj["app"] !is Map<*, *>) rejectMigration()
            validateLegacyProfileShape(obj["profiles"])
            return legacy(MigrationPreflight.LegacyKind.PROFILES_V1,
                if (version == null) MigrationPreflight.LegacyVersion.ABSENT else MigrationPreflight.LegacyVersion.V1)
        }
        if (format != null || (version != null && version != "1" && version != "2") ||
            obj.containsKey("activeProfileId") || obj.containsKey("app")) rejectMigration()
        requireObjectArray(obj["favorites"])
        for (name in listOf("flashcards", "dailyLogs")) {
            if (obj[name] != null) requireObjectArray(obj[name])
        }
        for (name in listOf("placement", "diagnosticPlacement")) {
            if (obj[name] != null && obj[name] !is Map<*, *>) rejectMigration()
        }
        return legacy(MigrationPreflight.LegacyKind.SINGLE_V1_V2, when (version) {
            null -> MigrationPreflight.LegacyVersion.ABSENT
            "1" -> MigrationPreflight.LegacyVersion.V1
            "2" -> MigrationPreflight.LegacyVersion.V2
            else -> rejectMigration()
        })
    }

    fun encode(favorites: List<FavoriteEntity>, exportedAtMs: Long = System.currentTimeMillis()): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"version\": 1,\n")
        sb.append("  \"exportedAt\": ").append(exportedAtMs).append(",\n")
        appendFavoritesArray(sb, favorites)
        sb.append("\n}\n")
        return sb.toString()
    }

    fun encodeFull(
        favorites: List<FavoriteEntity>,
        flashcards: List<FlashcardEntity>,
        dailyLogs: List<DailyStatsEntity>,
        placement: PlacementBackup?,
        diagnosticPlacement: DiagnosticBackup? = null,
        exportedAtMs: Long = System.currentTimeMillis(),
    ): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"version\": ").append(CURRENT_VERSION).append(",\n")
        sb.append("  \"exportedAt\": ").append(exportedAtMs).append(",\n")
        appendFavoritesArray(sb, favorites)
        sb.append(",\n  \"flashcards\": [")
        if (flashcards.isNotEmpty()) sb.append('\n')
        flashcards.forEachIndexed { idx, c ->
            sb.append("    {\n")
            sb.append("      \"entryId\": ").append(c.entryId).append(",\n")
            sb.append("      \"lang\": \"").append(escapeJson(c.lang)).append("\",\n")
            sb.append("      \"headword\": \"").append(escapeJson(c.headword)).append("\",\n")
            sb.append("      \"preview\": \"").append(escapeJson(c.preview)).append("\",\n")
            sb.append("      \"repetitions\": ").append(c.repetitions).append(",\n")
            sb.append("      \"intervalDays\": ").append(c.intervalDays).append(",\n")
            sb.append("      \"easeFactor\": ").append(c.easeFactor).append(",\n")
            sb.append("      \"nextReviewAt\": ").append(c.nextReviewAt).append(",\n")
            sb.append("      \"masteryStage\": ").append(c.masteryStage).append(",\n")
            sb.append("      \"stabilityDays\": ").append(c.stabilityDays).append(",\n")
            sb.append("      \"lapses\": ").append(c.lapses).append(",\n")
            sb.append("      \"lastReviewedAt\": ").append(c.lastReviewedAt ?: "null").append(",\n")
            sb.append("      \"isKnownSkipped\": ").append(c.isKnownSkipped).append(",\n")
            sb.append("      \"difficulty\": ").append(c.difficulty).append(",\n")
            sb.append("      \"vocabState\": \"").append(escapeJson(c.vocabState)).append("\",\n")
            sb.append("      \"recognitionReps\": ").append(c.recognitionReps).append(",\n")
            sb.append("      \"productionReps\": ").append(c.productionReps).append(",\n")
            sb.append("      \"contextReps\": ").append(c.contextReps).append(",\n")
            sb.append("      \"listeningReps\": ").append(c.listeningReps).append(",\n")
            sb.append("      \"isSuspended\": ").append(c.isSuspended).append(",\n")
            sb.append("      \"formReps\": ").append(c.formReps).append(",\n")
            sb.append("      \"collocationReps\": ").append(c.collocationReps).append(",\n")
            sb.append("      \"calibratedGuesses\": ").append(c.calibratedGuesses).append(",\n")
            sb.append("      \"overconfidentErrors\": ").append(c.overconfidentErrors).append("\n")
            sb.append("    }")
            if (idx + 1 < flashcards.size) sb.append(',')
            sb.append('\n')
        }
        sb.append(if (flashcards.isNotEmpty()) "  ],\n" else "],\n")
        sb.append("  \"dailyLogs\": [")
        if (dailyLogs.isNotEmpty()) sb.append('\n')
        dailyLogs.forEachIndexed { idx, l ->
            sb.append("    {\n")
            sb.append("      \"dateKey\": \"").append(escapeJson(l.dateKey)).append("\",\n")
            sb.append("      \"wordsReviewed\": ").append(l.wordsReviewed).append(",\n")
            sb.append("      \"wordsLearned\": ").append(l.wordsLearned).append(",\n")
            sb.append("      \"xpEarned\": ").append(l.xpEarned).append(",\n")
            sb.append("      \"roundsCompleted\": ").append(l.roundsCompleted).append(",\n")
            sb.append("      \"studySeconds\": ").append(l.studySeconds).append(",\n")
            sb.append("      \"correctReviews\": ").append(l.correctReviews).append("\n")
            sb.append("    }")
            if (idx + 1 < dailyLogs.size) sb.append(',')
            sb.append('\n')
        }
        sb.append(if (dailyLogs.isNotEmpty()) "  ]" else "]")
        if (placement != null) {
            sb.append(",\n  \"placement\": {\n")
            sb.append("    \"cefrLevel\": \"").append(escapeJson(placement.cefrLevel)).append("\",\n")
            sb.append("    \"ceilingFreq\": ").append(placement.ceilingFreq).append(",\n")
            sb.append("    \"baselineWords\": ").append(placement.baselineWords).append("\n")
            sb.append("  }")
        }
        if (diagnosticPlacement != null) {
            sb.append(",\n  \"diagnosticPlacement\": {\n")
            sb.append("    \"grammarLevel\": ").append(diagnosticPlacement.grammarLevel?.let { "\"${escapeJson(it)}\"" } ?: "null").append(",\n")
            sb.append("    \"vocabLevel\": ").append(diagnosticPlacement.vocabLevel?.let { "\"${escapeJson(it)}\"" } ?: "null").append(",\n")
            sb.append("    \"listeningLevel\": ").append(diagnosticPlacement.listeningLevel?.let { "\"${escapeJson(it)}\"" } ?: "null").append(",\n")
            sb.append("    \"ieltsHigh\": ").append(diagnosticPlacement.ieltsHigh).append(",\n")
            sb.append("    \"testedOutGrammarUnitIds\": [").append(diagnosticPlacement.testedOutGrammarUnitIds.joinToString(",") { "\"${escapeJson(it)}\"" }).append("],\n")
            sb.append("    \"weakGrammarUnitIds\": [").append(diagnosticPlacement.weakGrammarUnitIds.joinToString(",") { "\"${escapeJson(it)}\"" }).append("],\n")
            sb.append("    \"vocabFloorRank\": ").append(diagnosticPlacement.vocabFloorRank).append("\n")
            sb.append("  }")
        }
        sb.append("\n}\n")
        return sb.toString()
    }

    private fun appendFavoritesArray(sb: StringBuilder, favorites: List<FavoriteEntity>) {
        sb.append("  \"favorites\": [")
        if (favorites.isNotEmpty()) sb.append('\n')
        favorites.forEachIndexed { idx, item ->
            sb.append("    {\n")
            sb.append("      \"entryId\": ").append(item.entryId).append(",\n")
            sb.append("      \"lang\": \"").append(escapeJson(item.lang)).append("\",\n")
            sb.append("      \"headword\": \"").append(escapeJson(item.headword)).append("\",\n")
            sb.append("      \"preview\": \"").append(escapeJson(item.preview)).append("\",\n")
            sb.append("      \"addedAt\": ").append(item.addedAt).append("\n")
            sb.append("    }")
            if (idx + 1 < favorites.size) sb.append(',')
            sb.append('\n')
        }
        sb.append(if (favorites.isNotEmpty()) "  ]" else "]")
    }

    /**
     * Profile export only: admit UTF-8 bytes before retaining JSON output.
     * Keep the existing ProfileBackup v1 wire representation exactly, but
     * never allocate an arbitrarily large escaped field or joined array.
     * On any error this sink is irrevocably failed; no partial string can
     * be returned. The independent strict file checker still owns final
     * node/depth/envelope admission. This bounds encoding output, not the
     * already-materialized database snapshot or JVM implementation buffers.
     */
    internal class ProfileBackupJson(byteLimit: Int = QualifiedFavoriteBackup.MAX_BYTES) {
        private val output = StringBuilder()
        private var remaining = byteLimit
        private var failed = false

        init {
            require(byteLimit in 0..QualifiedFavoriteBackup.MAX_BYTES)
        }

        private fun reject(): Nothing {
            failed = true
            throw IllegalArgumentException("Profile backup encoding exceeds limits or contains malformed Unicode")
        }

        private fun checkMinimum(bytes: Int) {
            if (failed || bytes < 0 || bytes > remaining) reject()
        }

        private fun reserve(bytes: Int) {
            checkMinimum(bytes)
            remaining -= bytes
        }

        // Append a well-formed UTF-8 scalar from the existing String, with no
        // byte-array conversion or replacement of a malformed surrogate.
        private fun appendRawScalar(value: String, index: Int): Int {
            val unit = value[index]
            val code = unit.code
            if (code in 0xd800..0xdbff) {
                if (index + 1 >= value.length) reject()
                val next = value[index + 1]
                if (next.code !in 0xdc00..0xdfff) reject()
                reserve(4)
                output.append(unit).append(next)
                return index + 2
            }
            if (code in 0xdc00..0xdfff) reject()
            reserve(if (code <= 0x7f) 1 else if (code <= 0x7ff) 2 else 3)
            output.append(unit)
            return index + 1
        }

        fun append(value: String): ProfileBackupJson {
            // Every well-formed UTF-8 string requires at least as many bytes
            // as UTF-16 units. Reject obvious giant values without scanning.
            checkMinimum(value.length)
            var index = 0
            while (index < value.length) index = appendRawScalar(value, index)
            return this
        }

        fun append(value: Char): ProfileBackupJson = append(value.toString())

        // The existing encoder appends only strings, primitive literals and
        // nullable primitives. Do not stringify arbitrary objects.
        fun append(value: Any?): ProfileBackupJson = when (value) {
            null -> append("null")
            is String -> append(value)
            is Char -> append(value)
            is Boolean, is Byte, is Short, is Int, is Long, is Float, is Double -> append(value.toString())
            else -> reject()
        }

        fun appendEscaped(value: String): ProfileBackupJson {
            checkMinimum(value.length)
            var index = 0
            while (index < value.length) {
                val unit = value[index]
                when (unit) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    else -> {
                        if (unit.code < 0x20) {
                            // Same lowercase four-digit escape as the previous
                            // "%04x" formatter, but no per-character buffer.
                            reserve(6)
                            val hex = "0123456789abcdef"
                            output.append("\\u00")
                                .append(hex[unit.code shr 4]).append(hex[unit.code and 15])
                        } else {
                            index = appendRawScalar(value, index)
                            continue
                        }
                    }
                }
                index++
            }
            return this
        }

        fun appendNullableEscaped(value: String?): ProfileBackupJson =
            if (value == null) append("null") else append('"').appendEscaped(value).append('"')

        fun appendQuotedStrings(values: Iterable<String>): ProfileBackupJson {
            checkMinimum(0)
            var first = true
            for (value in values) {
                if (!first) append(',')
                append('"').appendEscaped(value).append('"')
                first = false
            }
            return this
        }

        override fun toString(): String {
            checkMinimum(0)
            return output.toString()
        }
    }

    fun encodeProfiles(
        profiles: List<ProfileEntryBackup>,
        activeProfileId: String,
        platform: String = "android",
        appVersion: String = "1.0",
        exportedAtMs: Long = System.currentTimeMillis(),
    ): String {
        val sb = ProfileBackupJson()
        sb.append("{\n")
        sb.append("  \"format\": \"").append(PROFILE_BACKUP_FORMAT).append("\",\n")
        sb.append("  \"version\": ").append(PROFILE_BACKUP_VERSION).append(",\n")
        sb.append("  \"exportedAt\": ").append(exportedAtMs).append(",\n")
        sb.append("  \"activeProfileId\": \"").appendEscaped(activeProfileId).append("\",\n")
        sb.append("  \"app\": { \"platform\": \"").appendEscaped(platform)
            .append("\", \"version\": \"").appendEscaped(appVersion).append("\" },\n")
        sb.append("  \"profiles\": [")
        if (profiles.isNotEmpty()) sb.append('\n')
        profiles.forEachIndexed { pIdx, entry ->
            val p = entry.profile
            val s = entry.settings
            sb.append("    {\n")
            sb.append("      \"profile\": {\n")
            sb.append("        \"id\": \"").appendEscaped(p.id).append("\",\n")
            sb.append("        \"name\": \"").appendEscaped(p.name).append("\",\n")
            sb.append("        \"avatar\": \"").appendEscaped(p.avatar).append("\",\n")
            sb.append("        \"color\": \"").appendEscaped(p.colorHex).append("\",\n")
            sb.append("        \"kind\": \"").appendEscaped(p.kind.code).append("\",\n")
            sb.append("        \"createdAt\": ").append(p.createdAtMs).append("\n")
            sb.append("      },\n")
            sb.append("      \"settings\": {\n")
            sb.append("        \"studyMode\": \"").appendEscaped(s.studyMode).append("\",\n")
            sb.append("        \"dailyGoal\": ").append(s.dailyGoal).append(",\n")
            sb.append("        \"placementLevel\": ").appendNullableEscaped(s.placementLevel).append(",\n")
            sb.append("        \"placementCeilingFreq\": ").append(s.placementCeilingFreq).append(",\n")
            sb.append("        \"placementBaselineWords\": ").append(s.placementBaselineWords).append(",\n")
            sb.append("        \"diagnosticGrammarLevel\": ").appendNullableEscaped(s.diagnosticGrammarLevel).append(",\n")
            sb.append("        \"diagnosticVocabLevel\": ").appendNullableEscaped(s.diagnosticVocabLevel).append(",\n")
            sb.append("        \"diagnosticListeningLevel\": ").appendNullableEscaped(s.diagnosticListeningLevel).append(",\n")
            sb.append("        \"diagnosticIeltsHigh\": ").append(s.diagnosticIeltsHigh).append(",\n")
            sb.append("        \"diagnosticTestedOutGrammarUnitIds\": [").appendQuotedStrings(s.diagnosticTestedOutGrammarUnitIds).append("],\n")
            sb.append("        \"diagnosticWeakGrammarUnitIds\": [").appendQuotedStrings(s.diagnosticWeakGrammarUnitIds).append("],\n")
            sb.append("        \"diagnosticVocabFloorRank\": ").append(s.diagnosticVocabFloorRank).append("\n")
            sb.append("      },\n")
            sb.append("      \"favorites\": [")
            if (entry.favorites.isNotEmpty()) sb.append('\n')
            entry.favorites.forEachIndexed { idx, item ->
                sb.append("        {\n")
                sb.append("          \"entryId\": ").append(item.entryId).append(",\n")
                sb.append("          \"lang\": \"").appendEscaped(item.lang).append("\",\n")
                sb.append("          \"headword\": \"").appendEscaped(item.headword).append("\",\n")
                sb.append("          \"preview\": \"").appendEscaped(item.preview).append("\",\n")
                sb.append("          \"addedAt\": ").append(item.addedAt).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.favorites.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.favorites.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"progress\": [")
            if (entry.flashcards.isNotEmpty()) sb.append('\n')
            entry.flashcards.forEachIndexed { idx, c ->
                sb.append("        {\n")
                sb.append("          \"entryId\": ").append(c.entryId).append(",\n")
                sb.append("          \"lang\": \"").appendEscaped(c.lang).append("\",\n")
                sb.append("          \"headword\": \"").appendEscaped(c.headword).append("\",\n")
                sb.append("          \"preview\": \"").appendEscaped(c.preview).append("\",\n")
                sb.append("          \"repetitions\": ").append(c.repetitions).append(",\n")
                sb.append("          \"intervalDays\": ").append(c.intervalDays).append(",\n")
                sb.append("          \"easeFactor\": ").append(c.easeFactor).append(",\n")
                sb.append("          \"nextReviewAt\": ").append(c.nextReviewAt).append(",\n")
                sb.append("          \"masteryStage\": ").append(c.masteryStage).append(",\n")
                sb.append("          \"stabilityDays\": ").append(c.stabilityDays).append(",\n")
                sb.append("          \"lapses\": ").append(c.lapses).append(",\n")
                sb.append("          \"lastReviewedAt\": ").append(c.lastReviewedAt ?: "null").append(",\n")
                sb.append("          \"isKnownSkipped\": ").append(c.isKnownSkipped).append(",\n")
                sb.append("          \"difficulty\": ").append(c.difficulty).append(",\n")
                sb.append("          \"vocabState\": \"").appendEscaped(c.vocabState).append("\",\n")
                sb.append("          \"recognitionReps\": ").append(c.recognitionReps).append(",\n")
                sb.append("          \"productionReps\": ").append(c.productionReps).append(",\n")
                sb.append("          \"contextReps\": ").append(c.contextReps).append(",\n")
                sb.append("          \"listeningReps\": ").append(c.listeningReps).append(",\n")
                sb.append("          \"isSuspended\": ").append(c.isSuspended).append(",\n")
                sb.append("          \"formReps\": ").append(c.formReps).append(",\n")
                sb.append("          \"collocationReps\": ").append(c.collocationReps).append(",\n")
                sb.append("          \"calibratedGuesses\": ").append(c.calibratedGuesses).append(",\n")
                sb.append("          \"overconfidentErrors\": ").append(c.overconfidentErrors).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.flashcards.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.flashcards.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"dailyLogs\": [")
            if (entry.dailyLogs.isNotEmpty()) sb.append('\n')
            entry.dailyLogs.forEachIndexed { idx, l ->
                sb.append("        {\n")
                sb.append("          \"dateKey\": \"").appendEscaped(l.dateKey).append("\",\n")
                sb.append("          \"wordsReviewed\": ").append(l.wordsReviewed).append(",\n")
                sb.append("          \"wordsLearned\": ").append(l.wordsLearned).append(",\n")
                sb.append("          \"xpEarned\": ").append(l.xpEarned).append(",\n")
                sb.append("          \"roundsCompleted\": ").append(l.roundsCompleted).append(",\n")
                sb.append("          \"studySeconds\": ").append(l.studySeconds).append(",\n")
                sb.append("          \"correctReviews\": ").append(l.correctReviews).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.dailyLogs.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.dailyLogs.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"weeklyChallenges\": [")
            if (entry.weeklyChallenges.isNotEmpty()) sb.append('\n')
            entry.weeklyChallenges.forEachIndexed { idx, w ->
                sb.append("        {\n")
                sb.append("          \"weekKey\": \"").appendEscaped(w.weekKey).append("\",\n")
                sb.append("          \"bestScore\": ").append(w.bestScore).append(",\n")
                sb.append("          \"bestAccuracy\": ").append(w.bestAccuracy).append(",\n")
                sb.append("          \"attempts\": ").append(w.attempts).append(",\n")
                sb.append("          \"bestStreakDays\": ").append(w.bestStreakDays).append(",\n")
                sb.append("          \"bestWeeklyXp\": ").append(w.bestWeeklyXp).append(",\n")
                sb.append("          \"lastPlayedAt\": ").append(w.lastPlayedAtMs).append(",\n")
                sb.append("          \"sprintXpClaimed\": ").append(w.sprintXpClaimed).append(",\n")
                sb.append("          \"explorerXpClaimed\": ").append(w.explorerXpClaimed).append(",\n")
                sb.append("          \"habitXpClaimed\": ").append(w.habitXpClaimed).append(",\n")
                sb.append("          \"shieldGranted\": ").append(w.shieldGranted).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.weeklyChallenges.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.weeklyChallenges.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"deletedFavoriteIds\": [")
            entry.deletedFavoriteIds.forEachIndexed { idx, id ->
                if (idx > 0) sb.append(", ")
                sb.append(id)
            }
            sb.append("],\n")
            sb.append("      \"grammarTopicProgress\": [")
            if (entry.grammarTopicProgress.isNotEmpty()) sb.append('\n')
            entry.grammarTopicProgress.forEachIndexed { idx, g ->
                sb.append("        {\n")
                sb.append("          \"topicId\": \"").appendEscaped(g.topicId).append("\",\n")
                sb.append("          \"unitId\": \"").appendEscaped(g.unitId).append("\",\n")
                sb.append("          \"levelId\": \"").appendEscaped(g.levelId).append("\",\n")
                sb.append("          \"lessonStageMask\": ").append(g.lessonStageMask).append(",\n")
                sb.append("          \"bestScorePct\": ").append(g.bestScorePct).append(",\n")
                sb.append("          \"passed\": ").append(g.passed).append(",\n")
                sb.append("          \"testedOut\": ").append(g.testedOut).append(",\n")
                sb.append("          \"receptiveMastery\": ").append(g.receptiveMastery).append(",\n")
                sb.append("          \"productiveMastery\": ").append(g.productiveMastery).append(",\n")
                sb.append("          \"stabilityDays\": ").append(g.stabilityDays).append(",\n")
                sb.append("          \"difficulty\": ").append(g.difficulty).append(",\n")
                sb.append("          \"repetitions\": ").append(g.repetitions).append(",\n")
                sb.append("          \"lapses\": ").append(g.lapses).append(",\n")
                sb.append("          \"lastReviewedAtMs\": ").append(g.lastReviewedAtMs ?: "null").append(",\n")
                sb.append("          \"nextReviewAtMs\": ").append(g.nextReviewAtMs).append(",\n")
                sb.append("          \"weakTargetsJson\": \"").appendEscaped(g.weakTargetsJson).append("\",\n")
                sb.append("          \"updatedAtMs\": ").append(g.updatedAtMs).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.grammarTopicProgress.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.grammarTopicProgress.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"grammarTestAttempts\": [")
            if (entry.grammarTestAttempts.isNotEmpty()) sb.append('\n')
            entry.grammarTestAttempts.forEachIndexed { idx, a ->
                sb.append("        {\n")
                sb.append("          \"id\": \"").appendEscaped(a.id).append("\",\n")
                sb.append("          \"scope\": \"").appendEscaped(a.scope).append("\",\n")
                sb.append("          \"targetId\": \"").appendEscaped(a.targetId).append("\",\n")
                sb.append("          \"scorePct\": ").append(a.scorePct).append(",\n")
                sb.append("          \"correctCount\": ").append(a.correctCount).append(",\n")
                sb.append("          \"totalCount\": ").append(a.totalCount).append(",\n")
                sb.append("          \"passed\": ").append(a.passed).append(",\n")
                sb.append("          \"missedTargetsJson\": \"").appendEscaped(a.missedTargetsJson).append("\",\n")
                sb.append("          \"createdAtMs\": ").append(a.createdAtMs).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.grammarTestAttempts.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.grammarTestAttempts.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"history\": [")
            if (entry.history.isNotEmpty()) sb.append('\n')
            entry.history.forEachIndexed { idx, h ->
                sb.append("        {\n")
                sb.append("          \"entryId\": ").append(h.entryId).append(",\n")
                sb.append("          \"lang\": \"").appendEscaped(h.lang).append("\",\n")
                sb.append("          \"headword\": \"").appendEscaped(h.headword).append("\",\n")
                sb.append("          \"preview\": \"").appendEscaped(h.preview).append("\",\n")
                sb.append("          \"viewedAt\": ").append(h.viewedAt).append(",\n")
                sb.append("          \"lookupCount\": ").append(h.lookupCount).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.history.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.history.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"chunkCards\": [")
            if (entry.chunkCards.isNotEmpty()) sb.append('\n')
            entry.chunkCards.forEachIndexed { idx, c ->
                sb.append("        {\n")
                sb.append("          \"id\": \"").appendEscaped(c.id).append("\",\n")
                sb.append("          \"phrase\": \"").appendEscaped(c.phrase).append("\",\n")
                sb.append("          \"normalizedKey\": \"").appendEscaped(c.normalizedKey).append("\",\n")
                sb.append("          \"baseEntryId\": ").append(c.baseEntryId ?: "null").append(",\n")
                sb.append("          \"contextSentence\": \"").appendEscaped(c.contextSentence).append("\",\n")
                sb.append("          \"translationL1\": \"").appendEscaped(c.translationL1).append("\",\n")
                sb.append("          \"sourceType\": \"").appendEscaped(c.sourceType).append("\",\n")
                sb.append("          \"sourceId\": \"").appendEscaped(c.sourceId).append("\",\n")
                sb.append("          \"vocabState\": \"").appendEscaped(c.vocabState).append("\",\n")
                sb.append("          \"stabilityDays\": ").append(c.stabilityDays).append(",\n")
                sb.append("          \"difficulty\": ").append(c.difficulty).append(",\n")
                sb.append("          \"dueEpochMs\": ").append(c.dueEpochMs).append(",\n")
                sb.append("          \"reps\": ").append(c.reps).append(",\n")
                sb.append("          \"lapses\": ").append(c.lapses).append(",\n")
                sb.append("          \"lastReviewEpochMs\": ").append(c.lastReviewEpochMs ?: "null").append(",\n")
                sb.append("          \"createdAtMs\": ").append(c.createdAtMs).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.chunkCards.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.chunkCards.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"readerDocuments\": [")
            if (entry.readerDocuments.isNotEmpty()) sb.append('\n')
            entry.readerDocuments.forEachIndexed { idx, d ->
                sb.append("        {\n")
                sb.append("          \"id\": \"").appendEscaped(d.id).append("\",\n")
                sb.append("          \"title\": \"").appendEscaped(d.title).append("\",\n")
                sb.append("          \"format\": \"").appendEscaped(d.format).append("\",\n")
                sb.append("          \"bodyText\": \"").appendEscaped(d.bodyText).append("\",\n")
                sb.append("          \"scrollOffset\": ").append(d.scrollOffset).append(",\n")
                sb.append("          \"totalTokens\": ").append(d.totalTokens).append(",\n")
                sb.append("          \"knownTokens\": ").append(d.knownTokens).append(",\n")
                sb.append("          \"updatedAtMs\": ").append(d.updatedAtMs).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.readerDocuments.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.readerDocuments.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"gradedStoryProgress\": [")
            if (entry.gradedStoryProgress.isNotEmpty()) sb.append('\n')
            entry.gradedStoryProgress.forEachIndexed { idx, g ->
                sb.append("        {\n")
                sb.append("          \"storyId\": \"").appendEscaped(g.storyId).append("\",\n")
                sb.append("          \"completed\": ").append(g.completed).append(",\n")
                sb.append("          \"comprehensionScore\": ").append(g.comprehensionScore).append(",\n")
                sb.append("          \"lastReadEpochMs\": ").append(g.lastReadEpochMs).append(",\n")
                sb.append("          \"audioDownloaded\": ").append(g.audioDownloaded).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.gradedStoryProgress.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.gradedStoryProgress.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"mediaLessonProgress\": [")
            if (entry.mediaLessonProgress.isNotEmpty()) sb.append('\n')
            entry.mediaLessonProgress.forEachIndexed { idx, m ->
                sb.append("        {\n")
                sb.append("          \"lessonId\": \"").appendEscaped(m.lessonId).append("\",\n")
                sb.append("          \"seriesId\": \"").appendEscaped(m.seriesId).append("\",\n")
                sb.append("          \"lastPositionMs\": ").append(m.lastPositionMs).append(",\n")
                sb.append("          \"blindListenDone\": ").append(m.blindListenDone).append(",\n")
                sb.append("          \"comprehensionScorePct\": ").append(m.comprehensionScorePct).append(",\n")
                sb.append("          \"completed\": ").append(m.completed).append(",\n")
                sb.append("          \"downloadedBytes\": ").append(m.downloadedBytes).append(",\n")
                sb.append("          \"updatedAtMs\": ").append(m.updatedAtMs).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.mediaLessonProgress.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.mediaLessonProgress.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"errorEvents\": [")
            if (entry.errorEvents.isNotEmpty()) sb.append('\n')
            entry.errorEvents.forEachIndexed { idx, e ->
                sb.append("        {\n")
                sb.append("          \"id\": \"").appendEscaped(e.id).append("\",\n")
                sb.append("          \"category\": \"").appendEscaped(e.category).append("\",\n")
                sb.append("          \"source\": \"").appendEscaped(e.source).append("\",\n")
                sb.append("          \"itemId\": \"").appendEscaped(e.itemId).append("\",\n")
                sb.append("          \"sessionId\": \"").appendEscaped(e.sessionId).append("\",\n")
                sb.append("          \"expectedText\": \"").appendEscaped(e.expectedText).append("\",\n")
                sb.append("          \"actualText\": \"").appendEscaped(e.actualText).append("\",\n")
                sb.append("          \"createdAtMs\": ").append(e.createdAtMs).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.errorEvents.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.errorEvents.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"coinLedger\": [")
            if (entry.coinLedger.isNotEmpty()) sb.append('\n')
            entry.coinLedger.forEachIndexed { idx, c ->
                sb.append("        {\n")
                sb.append("          \"id\": \"").appendEscaped(c.id).append("\",\n")
                sb.append("          \"amount\": ").append(c.amount).append(",\n")
                sb.append("          \"kind\": \"").appendEscaped(c.kind).append("\",\n")
                sb.append("          \"reason\": \"").appendEscaped(c.reason).append("\",\n")
                sb.append("          \"status\": \"").appendEscaped(c.status).append("\",\n")
                sb.append("          \"createdAtMs\": ").append(c.createdAtMs).append(",\n")
                sb.append("          \"synced\": ").append(c.synced).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.coinLedger.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.coinLedger.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"weeklyHabit\": [")
            if (entry.weeklyHabit.isNotEmpty()) sb.append('\n')
            entry.weeklyHabit.forEachIndexed { idx, w ->
                sb.append("        {\n")
                sb.append("          \"weekKey\": \"").appendEscaped(w.weekKey).append("\",\n")
                sb.append("          \"goalDays\": ").append(w.goalDays).append(",\n")
                sb.append("          \"completedDays\": ").append(w.completedDays).append(",\n")
                sb.append("          \"pausedRestUsed\": ").append(w.pausedRestUsed).append("\n")
                sb.append("        }")
                if (idx + 1 < entry.weeklyHabit.size) sb.append(',')
                sb.append('\n')
            }
            sb.append(if (entry.weeklyHabit.isNotEmpty()) "      ],\n" else "],\n")
            sb.append("      \"deletedFavoriteTombstones\": {")
            entry.deletedFavoriteTombstones.entries.forEachIndexed { idx, (id, ts) ->
                if (idx > 0) sb.append(", ")
                sb.append("\"").append(id).append("\": ").append(ts)
            }
            sb.append("}\n")
            sb.append("    }")
            if (pIdx + 1 < profiles.size) sb.append(',')
            sb.append('\n')
        }
        sb.append(if (profiles.isNotEmpty()) "  ]\n" else "]\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun decodeProfiles(json: String): MultiProfileBackupData {
        val parsed = JsonReader(json).parseValue()
        if (parsed is Map<*, *> && parsed["profiles"] is List<*>) {
            parsed["format"]?.let { rawFormat ->
                if (rawFormat !is String || rawFormat != PROFILE_BACKUP_FORMAT) {
                    throw IllegalArgumentException("Unsupported backup format: $rawFormat")
                }
            }
            parsed["version"]?.let { rawVersion ->
                val version = (rawVersion as? Number)?.toInt()
                    ?: throw IllegalArgumentException("Invalid backup version: $rawVersion")
                if (version !in 1..PROFILE_BACKUP_VERSION) {
                    throw IllegalArgumentException("Unsupported backup version: $version")
                }
            }
            @Suppress("UNCHECKED_CAST")
            val rawProfiles = parsed["profiles"] as List<Any?>
            val exportedAt = (parsed["exportedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            val activeId = parsed["activeProfileId"] as? String
            val entries = rawProfiles.mapNotNull { raw ->
                val obj = raw as? Map<*, *> ?: return@mapNotNull null
                val profMap = obj["profile"] as? Map<*, *> ?: return@mapNotNull null
                val profile = parseLearnerProfile(profMap) ?: return@mapNotNull null
                val settingsMap = obj["settings"] as? Map<*, *>
                val settings = ProfileSettingsBackup(
                    studyMode = parseModeOrNull(settingsMap?.get("studyMode") as? String)?.name ?: DictionaryMode.TJ_EN.name,
                    dailyGoal = ((settingsMap?.get("dailyGoal") as? Number)?.toInt() ?: profile.kind.defaultDailyGoal).coerceIn(1, 500),
                    placementLevel = validCefrOrNull(settingsMap?.get("placementLevel") as? String),
                    placementCeilingFreq = ((settingsMap?.get("placementCeilingFreq") as? Number)?.toInt() ?: 100).coerceIn(40, 100),
                    placementBaselineWords = ((settingsMap?.get("placementBaselineWords") as? Number)?.toInt() ?: 0).coerceAtLeast(0),
                    diagnosticGrammarLevel = validCefrOrNull(settingsMap?.get("diagnosticGrammarLevel") as? String),
                    diagnosticVocabLevel = validCefrOrNull(settingsMap?.get("diagnosticVocabLevel") as? String),
                    diagnosticListeningLevel = validCefrOrNull(settingsMap?.get("diagnosticListeningLevel") as? String),
                    diagnosticIeltsHigh = (settingsMap?.get("diagnosticIeltsHigh") as? Boolean) ?: false,
                    diagnosticTestedOutGrammarUnitIds = (settingsMap?.get("diagnosticTestedOutGrammarUnitIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                    diagnosticWeakGrammarUnitIds = (settingsMap?.get("diagnosticWeakGrammarUnitIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                    diagnosticVocabFloorRank = ((settingsMap?.get("diagnosticVocabFloorRank") as? Number)?.toInt() ?: 0).coerceAtLeast(0),
                )
                @Suppress("UNCHECKED_CAST")
                val favList = (obj["favorites"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val cardList = ((obj["progress"] ?: obj["flashcards"]) as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val logList = (obj["dailyLogs"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val weeklyList = (obj["weeklyChallenges"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val deletedFavs = (obj["deletedFavoriteIds"] as? List<Any?>).orEmpty()
                    .mapNotNull { longOf(it) }
                    .distinct()
                @Suppress("UNCHECKED_CAST")
                val grammarProgList = (obj["grammarTopicProgress"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val grammarAttemptList = (obj["grammarTestAttempts"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val historyList = (obj["history"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val chunkList = (obj["chunkCards"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val readerList = (obj["readerDocuments"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val storyList = (obj["gradedStoryProgress"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val mediaList = (obj["mediaLessonProgress"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val errorList = (obj["errorEvents"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val coinList = (obj["coinLedger"] as? List<Any?>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val habitList = (obj["weeklyHabit"] as? List<Any?>).orEmpty()
                val tombstoneMap = buildMap<Long, Long> {
                    (obj["deletedFavoriteTombstones"] as? Map<*, *>)?.forEach { (k, v) ->
                        val id = longOf(k) ?: return@forEach
                        val ts = longOf(v) ?: 0L
                        put(id, ts)
                    }
                }
                ProfileEntryBackup(
                    profile = profile,
                    settings = settings,
                    favorites = parseFavorites(favList),
                    flashcards = parseFlashcards(cardList),
                    dailyLogs = parseDailyLogs(logList),
                    weeklyChallenges = parseWeeklyChallenges(weeklyList),
                    deletedFavoriteIds = deletedFavs,
                    grammarTopicProgress = parseGrammarTopicProgress(grammarProgList),
                    grammarTestAttempts = parseGrammarTestAttempts(grammarAttemptList),
                    history = parseHistory(historyList),
                    chunkCards = parseChunkCards(chunkList),
                    readerDocuments = parseReaderDocuments(readerList),
                    gradedStoryProgress = parseGradedStoryProgress(storyList),
                    mediaLessonProgress = parseMediaLessonProgress(mediaList),
                    errorEvents = parseErrorEvents(errorList),
                    coinLedger = parseCoinLedger(coinList),
                    weeklyHabit = parseWeeklyHabit(habitList),
                    deletedFavoriteTombstones = tombstoneMap,
                )
            }
            val resolvedActive = activeId?.takeIf { id -> entries.any { it.profile.id == id } }
                ?: entries.firstOrNull()?.profile?.id
                ?: LearnerProfile.DEFAULT_PROFILE_ID
            return MultiProfileBackupData(
                exportedAtMs = exportedAt,
                activeProfileId = resolvedActive,
                profiles = entries,
            )
        }
        // Fallback: legacy single-profile backup (v1 or v2).
        val legacy = decodeFull(json)
        val defProfile = LearnerProfile.defaultProfile()
        val settings = ProfileSettingsBackup(
            studyMode = DictionaryMode.TJ_EN.name,
            dailyGoal = 10,
            placementLevel = legacy.placement?.cefrLevel?.let(::validCefrOrNull),
            placementCeilingFreq = legacy.placement?.ceilingFreq ?: 100,
            placementBaselineWords = legacy.placement?.baselineWords ?: 0,
            diagnosticGrammarLevel = legacy.diagnosticPlacement?.grammarLevel?.let(::validCefrOrNull),
            diagnosticVocabLevel = legacy.diagnosticPlacement?.vocabLevel?.let(::validCefrOrNull),
            diagnosticListeningLevel = legacy.diagnosticPlacement?.listeningLevel?.let(::validCefrOrNull),
            diagnosticIeltsHigh = legacy.diagnosticPlacement?.ieltsHigh ?: false,
            diagnosticTestedOutGrammarUnitIds = legacy.diagnosticPlacement?.testedOutGrammarUnitIds ?: emptyList(),
            diagnosticWeakGrammarUnitIds = legacy.diagnosticPlacement?.weakGrammarUnitIds ?: emptyList(),
            diagnosticVocabFloorRank = legacy.diagnosticPlacement?.vocabFloorRank ?: 0,
        )
        return MultiProfileBackupData(
            exportedAtMs = System.currentTimeMillis(),
            activeProfileId = defProfile.id,
            profiles = listOf(
                ProfileEntryBackup(
                    profile = defProfile,
                    settings = settings,
                    favorites = legacy.favorites,
                    flashcards = legacy.flashcards,
                    dailyLogs = legacy.dailyLogs,
                ),
            ),
        )
    }

    private fun parseModeOrNull(raw: String?): DictionaryMode? =
        raw?.let { runCatching { DictionaryMode.valueOf(it) }.getOrNull() }

    private fun validCefrOrNull(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return CefrLevel.entries.firstOrNull {
            it.code.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true)
        }?.name
    }

    fun encodeProfileList(profiles: List<LearnerProfile>): String {
        val sb = StringBuilder("[")
        profiles.forEachIndexed { idx, p ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":\"").append(escapeJson(p.id)).append("\",")
            sb.append("\"name\":\"").append(escapeJson(p.name)).append("\",")
            sb.append("\"avatar\":\"").append(escapeJson(p.avatar)).append("\",")
            sb.append("\"color\":\"").append(escapeJson(p.colorHex)).append("\",")
            sb.append("\"kind\":\"").append(escapeJson(p.kind.code)).append("\",")
            sb.append("\"createdAt\":").append(p.createdAtMs)
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    fun decodeProfileList(json: String?): List<LearnerProfile> {
        if (json.isNullOrBlank()) return listOf(LearnerProfile.defaultProfile())
        val parsed = runCatching { JsonReader(json).parseValue() as? List<*> }.getOrNull()
            ?: return listOf(LearnerProfile.defaultProfile())
        val list = parsed.mapNotNull { raw -> parseLearnerProfile(raw as? Map<*, *>) }
        return list.ifEmpty { listOf(LearnerProfile.defaultProfile()) }
    }

    fun encodeProfileStats(stats: Map<String, ProfileStatsSnapshot>): String {
        val sb = StringBuilder("[")
        stats.values.forEachIndexed { idx, s ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"profileId\":\"").append(escapeJson(s.profileId)).append("\",")
            sb.append("\"currentStreakDays\":").append(s.currentStreakDays).append(',')
            sb.append("\"longestStreakDays\":").append(s.longestStreakDays).append(',')
            sb.append("\"totalXp\":").append(s.totalXp).append(',')
            sb.append("\"masteredCount\":").append(s.masteredCount).append(',')
            sb.append("\"knownWordsCount\":").append(s.knownWordsCount).append(',')
            sb.append("\"todayReviewed\":").append(s.todayReviewed).append(',')
            sb.append("\"dailyGoal\":").append(s.dailyGoal).append(',')
            sb.append("\"cefrCode\":\"").append(escapeJson(s.cefrCode)).append("\",")
            sb.append("\"lastActiveDateKey\":").append(s.lastActiveDateKey?.let { "\"${escapeJson(it)}\"" } ?: "null").append(',')
            sb.append("\"weeklyWeekKey\":\"").append(escapeJson(s.weeklyWeekKey)).append("\",")
            sb.append("\"weeklyScore\":").append(s.weeklyScore).append(',')
            sb.append("\"weeklyAccuracy\":").append(s.weeklyAccuracy).append(',')
            sb.append("\"weeklyXp\":").append(s.weeklyXp)
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    fun decodeProfileStats(json: String?): Map<String, ProfileStatsSnapshot> {
        if (json.isNullOrBlank()) return emptyMap()
        val parsed = runCatching { JsonReader(json).parseValue() as? List<*> }.getOrNull() ?: return emptyMap()
        return parsed.mapNotNull { raw ->
            val obj = raw as? Map<*, *> ?: return@mapNotNull null
            val profileId = obj["profileId"] as? String ?: return@mapNotNull null
            profileId to ProfileStatsSnapshot(
                profileId = profileId,
                currentStreakDays = (obj["currentStreakDays"] as? Number)?.toInt() ?: 0,
                longestStreakDays = (obj["longestStreakDays"] as? Number)?.toInt() ?: 0,
                totalXp = (obj["totalXp"] as? Number)?.toInt() ?: 0,
                masteredCount = (obj["masteredCount"] as? Number)?.toInt() ?: 0,
                knownWordsCount = (obj["knownWordsCount"] as? Number)?.toInt() ?: 0,
                todayReviewed = (obj["todayReviewed"] as? Number)?.toInt() ?: 0,
                dailyGoal = (obj["dailyGoal"] as? Number)?.toInt() ?: 10,
                cefrCode = (obj["cefrCode"] as? String) ?: "A0",
                lastActiveDateKey = obj["lastActiveDateKey"] as? String,
                weeklyWeekKey = (obj["weeklyWeekKey"] as? String) ?: "",
                weeklyScore = (obj["weeklyScore"] as? Number)?.toInt() ?: 0,
                weeklyAccuracy = (obj["weeklyAccuracy"] as? Number)?.toInt() ?: 0,
                weeklyXp = (obj["weeklyXp"] as? Number)?.toInt() ?: 0,
            )
        }.toMap()
    }

    private fun parseLearnerProfile(obj: Map<*, *>?): LearnerProfile? {
        if (obj == null) return null
        val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!PROFILE_ID_RE.matches(id)) return null
        val name = (obj["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.take(24) ?: LearnerProfile.DEFAULT_NAME
        val avatar = (obj["avatar"] as? String)?.takeIf { it.isNotBlank() } ?: LearnerProfile.DEFAULT_AVATAR
        val color = ((obj["color"] ?: obj["colorHex"]) as? String)?.takeIf { it.isNotBlank() } ?: LearnerProfile.DEFAULT_COLOR
        val kind = ProfileKind.fromCode(obj["kind"] as? String)
        val createdAt = (obj["createdAt"] as? Number)?.toLong() ?: 0L
        return LearnerProfile(
            id = id,
            name = name,
            avatar = avatar,
            colorHex = color,
            kind = kind,
            createdAtMs = createdAt,
        )
    }

    fun decode(json: String): List<FavoriteEntity> = decodeFull(json).favorites

    fun decodeFull(json: String): FullBackupData {
        val parsed = JsonReader(json).parseValue()
        if (parsed is List<*>) {
            return FullBackupData(parseFavorites(parsed), emptyList(), emptyList(), null)
        }
        val obj = parsed as? Map<*, *> ?: throw IllegalArgumentException("Expected JSON object or array")
        obj["version"]?.let { rawVersion ->
            val version = (rawVersion as? Number)?.toInt()
                ?: throw IllegalArgumentException("Invalid backup version: $rawVersion")
            if (version !in 1..CURRENT_VERSION) {
                throw IllegalArgumentException("Unsupported backup version: $version")
            }
        }
        if (obj["profiles"] is List<*>) {
            val multi = decodeProfiles(json)
            val entry = multi.profiles.firstOrNull { it.profile.id == multi.activeProfileId }
                ?: multi.profiles.firstOrNull()
                ?: return FullBackupData(emptyList(), emptyList(), emptyList(), null)
            val placement = entry.settings.placementLevel?.let { lvl ->
                PlacementBackup(lvl, entry.settings.placementCeilingFreq, entry.settings.placementBaselineWords)
            }
            val diagnostic = entry.settings.diagnosticGrammarLevel?.let { grammarLvl ->
                DiagnosticBackup(
                    grammarLevel = grammarLvl,
                    vocabLevel = entry.settings.diagnosticVocabLevel,
                    listeningLevel = entry.settings.diagnosticListeningLevel,
                    ieltsHigh = entry.settings.diagnosticIeltsHigh,
                    testedOutGrammarUnitIds = entry.settings.diagnosticTestedOutGrammarUnitIds,
                    weakGrammarUnitIds = entry.settings.diagnosticWeakGrammarUnitIds,
                    vocabFloorRank = entry.settings.diagnosticVocabFloorRank,
                )
            }
            return FullBackupData(entry.favorites, entry.flashcards, entry.dailyLogs, placement, diagnostic)
        }
        @Suppress("UNCHECKED_CAST")
        val favList = (obj["favorites"] as? List<Any?>)
            ?: throw IllegalArgumentException("Missing 'favorites' array")
        @Suppress("UNCHECKED_CAST")
        val cardList = (obj["flashcards"] as? List<Any?>).orEmpty()
        @Suppress("UNCHECKED_CAST")
        val logList = (obj["dailyLogs"] as? List<Any?>).orEmpty()
        val placementMap = obj["placement"] as? Map<*, *>
        val placement = placementMap?.let { p ->
            val level = p["cefrLevel"] as? String ?: return@let null
            val ceiling = (p["ceilingFreq"] as? Number)?.toInt() ?: 100
            val baseline = (p["baselineWords"] as? Number)?.toInt() ?: 0
            PlacementBackup(level, ceiling, baseline)
        }
        val diagMap = obj["diagnosticPlacement"] as? Map<*, *>
        val diagnosticPlacement = diagMap?.let { p ->
            DiagnosticBackup(
                grammarLevel = p["grammarLevel"] as? String,
                vocabLevel = p["vocabLevel"] as? String,
                listeningLevel = p["listeningLevel"] as? String,
                ieltsHigh = (p["ieltsHigh"] as? Boolean) ?: false,
                testedOutGrammarUnitIds = (p["testedOutGrammarUnitIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                weakGrammarUnitIds = (p["weakGrammarUnitIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                vocabFloorRank = (p["vocabFloorRank"] as? Number)?.toInt() ?: 0
            )
        }
        return FullBackupData(
            favorites = parseFavorites(favList),
            flashcards = parseFlashcards(cardList),
            dailyLogs = parseDailyLogs(logList),
            placement = placement,
            diagnosticPlacement = diagnosticPlacement,
        )
    }

    private fun parseFavorites(array: List<Any?>): List<FavoriteEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val entryId = (obj["entryId"] as? Number)?.toLong() ?: return@mapNotNull null
        val lang = obj["lang"] as? String ?: return@mapNotNull null
        val headword = obj["headword"] as? String ?: return@mapNotNull null
        if (!isValidLanguage(lang) || headword.isBlank()) return@mapNotNull null
        val preview = obj["preview"] as? String ?: ""
        val addedAt = (obj["addedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        FavoriteEntity(entryId, lang, headword, preview, addedAt)
    }

    private fun parseFlashcards(array: List<Any?>): List<FlashcardEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val entryId = (obj["entryId"] as? Number)?.toLong() ?: return@mapNotNull null
        val lang = obj["lang"] as? String ?: return@mapNotNull null
        val headword = obj["headword"] as? String ?: return@mapNotNull null
        if (!isValidLanguage(lang) || headword.isBlank()) return@mapNotNull null
        FlashcardEntity(
            entryId = entryId,
            lang = lang,
            headword = headword,
            preview = obj["preview"] as? String ?: "",
            repetitions = (obj["repetitions"] as? Number)?.toInt() ?: 0,
            intervalDays = (obj["intervalDays"] as? Number)?.toInt() ?: 0,
            easeFactor = (obj["easeFactor"] as? Number)?.toDouble() ?: 2.5,
            nextReviewAt = (obj["nextReviewAt"] as? Number)?.toLong() ?: 0L,
            masteryStage = (obj["masteryStage"] as? Number)?.toInt() ?: 0,
            stabilityDays = (obj["stabilityDays"] as? Number)?.toDouble() ?: 0.0,
            lapses = (obj["lapses"] as? Number)?.toInt() ?: 0,
            lastReviewedAt = (obj["lastReviewedAt"] as? Number)?.toLong(),
            isKnownSkipped = (obj["isKnownSkipped"] as? Boolean) ?: false,
            difficulty = (obj["difficulty"] as? Number)?.toDouble() ?: 5.0,
            vocabState = (obj["vocabState"] as? String)?.takeIf { it.isNotBlank() } ?: "LEARNING",
            recognitionReps = intOf(obj["recognitionReps"]) ?: 0,
            productionReps = intOf(obj["productionReps"]) ?: 0,
            contextReps = intOf(obj["contextReps"]) ?: 0,
            listeningReps = intOf(obj["listeningReps"]) ?: 0,
            isSuspended = intOf(obj["isSuspended"]) ?: 0,
            formReps = intOf(obj["formReps"]) ?: 0,
            collocationReps = intOf(obj["collocationReps"]) ?: 0,
            calibratedGuesses = intOf(obj["calibratedGuesses"]) ?: 0,
            overconfidentErrors = intOf(obj["overconfidentErrors"]) ?: 0,
        )
    }

    private fun isValidLanguage(code: String): Boolean =
        Language.entries.any { it.code == code }

    private fun parseHistory(array: List<Any?>): List<HistoryEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val entryId = longOf(obj["entryId"]) ?: return@mapNotNull null
        val lang = obj["lang"] as? String ?: return@mapNotNull null
        val headword = obj["headword"] as? String ?: return@mapNotNull null
        if (!isValidLanguage(lang) || headword.isBlank()) return@mapNotNull null
        HistoryEntity(
            entryId = entryId,
            lang = lang,
            headword = headword,
            preview = obj["preview"] as? String ?: "",
            viewedAt = longOf(obj["viewedAt"]) ?: 0L,
            lookupCount = intOf(obj["lookupCount"]) ?: 1,
        )
    }

    private fun parseChunkCards(array: List<Any?>): List<ChunkCardEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val phrase = obj["phrase"] as? String ?: return@mapNotNull null
        if (phrase.isBlank()) return@mapNotNull null
        ChunkCardEntity(
            id = id,
            phrase = phrase,
            normalizedKey = (obj["normalizedKey"] as? String) ?: phrase.lowercase(),
            baseEntryId = longOf(obj["baseEntryId"]),
            contextSentence = obj["contextSentence"] as? String ?: "",
            translationL1 = obj["translationL1"] as? String ?: "",
            sourceType = obj["sourceType"] as? String ?: "graded_reader",
            sourceId = obj["sourceId"] as? String ?: "",
            vocabState = obj["vocabState"] as? String ?: "LEARNING",
            stabilityDays = (obj["stabilityDays"] as? Number)?.toDouble() ?: 0.0,
            difficulty = (obj["difficulty"] as? Number)?.toDouble() ?: 5.0,
            dueEpochMs = longOf(obj["dueEpochMs"]) ?: 0L,
            reps = intOf(obj["reps"]) ?: 0,
            lapses = intOf(obj["lapses"]) ?: 0,
            lastReviewEpochMs = longOf(obj["lastReviewEpochMs"]),
            createdAtMs = longOf(obj["createdAtMs"]) ?: 0L,
        )
    }

    private fun parseReaderDocuments(array: List<Any?>): List<ReaderDocumentEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val title = obj["title"] as? String ?: return@mapNotNull null
        val format = obj["format"] as? String ?: return@mapNotNull null
        val body = obj["bodyText"] as? String ?: return@mapNotNull null
        ReaderDocumentEntity(
            id = id,
            title = title,
            format = format,
            bodyText = body,
            scrollOffset = intOf(obj["scrollOffset"]) ?: 0,
            totalTokens = intOf(obj["totalTokens"]) ?: 0,
            knownTokens = intOf(obj["knownTokens"]) ?: 0,
            updatedAtMs = longOf(obj["updatedAtMs"]) ?: 0L,
        )
    }

    private fun parseGradedStoryProgress(array: List<Any?>): List<GradedStoryProgressEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val storyId = (obj["storyId"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        GradedStoryProgressEntity(
            storyId = storyId,
            completed = flagOf(obj["completed"]) ?: false,
            comprehensionScore = intOf(obj["comprehensionScore"]) ?: 0,
            lastReadEpochMs = longOf(obj["lastReadEpochMs"]) ?: 0L,
            audioDownloaded = flagOf(obj["audioDownloaded"]) ?: false,
        )
    }

    private fun parseMediaLessonProgress(array: List<Any?>): List<MediaLessonProgressEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val lessonId = (obj["lessonId"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        MediaLessonProgressEntity(
            lessonId = lessonId,
            seriesId = obj["seriesId"] as? String ?: "",
            lastPositionMs = longOf(obj["lastPositionMs"]) ?: 0L,
            blindListenDone = flagOf(obj["blindListenDone"]) ?: false,
            comprehensionScorePct = intOf(obj["comprehensionScorePct"]) ?: 0,
            completed = flagOf(obj["completed"]) ?: false,
            downloadedBytes = longOf(obj["downloadedBytes"]) ?: 0L,
            updatedAtMs = longOf(obj["updatedAtMs"]) ?: 0L,
        )
    }

    private fun parseErrorEvents(array: List<Any?>): List<ErrorEventEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        ErrorEventEntity(
            id = id,
            category = obj["category"] as? String ?: "",
            source = obj["source"] as? String ?: "",
            itemId = obj["itemId"] as? String ?: "",
            sessionId = obj["sessionId"] as? String ?: "",
            expectedText = obj["expectedText"] as? String ?: "",
            actualText = obj["actualText"] as? String ?: "",
            createdAtMs = longOf(obj["createdAtMs"]) ?: 0L,
        )
    }

    private fun parseCoinLedger(array: List<Any?>): List<CoinLedgerEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        CoinLedgerEntity(
            id = id,
            amount = intOf(obj["amount"]) ?: 0,
            kind = obj["kind"] as? String ?: "",
            reason = obj["reason"] as? String ?: "",
            status = obj["status"] as? String ?: "pending",
            createdAtMs = longOf(obj["createdAtMs"]) ?: 0L,
            synced = intOf(obj["synced"]) ?: 0,
        )
    }

    private fun parseWeeklyHabit(array: List<Any?>): List<WeeklyHabitEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val weekKey = (obj["weekKey"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        WeeklyHabitEntity(
            weekKey = weekKey,
            goalDays = intOf(obj["goalDays"]) ?: 0,
            completedDays = intOf(obj["completedDays"]) ?: 0,
            pausedRestUsed = intOf(obj["pausedRestUsed"]) ?: 0,
        )
    }

    private fun parseDailyLogs(array: List<Any?>): List<DailyStatsEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val dateKey = obj["dateKey"] as? String ?: return@mapNotNull null
        if (dateKey.isBlank()) return@mapNotNull null
        DailyStatsEntity(
            dateKey = dateKey,
            wordsReviewed = (obj["wordsReviewed"] as? Number)?.toInt() ?: 0,
            wordsLearned = (obj["wordsLearned"] as? Number)?.toInt() ?: 0,
            xpEarned = (obj["xpEarned"] as? Number)?.toInt() ?: 0,
            roundsCompleted = (obj["roundsCompleted"] as? Number)?.toInt() ?: 0,
            studySeconds = (obj["studySeconds"] as? Number)?.toInt() ?: 0,
            correctReviews = (obj["correctReviews"] as? Number)?.toInt() ?: 0,
        )
    }

    /**
     * Parses the optional `weeklyChallenges` array (spec §7). Missing fields decode to defaults and
     * malformed rows are skipped, so backups written before Weekly Challenges v1 still load.
     */
    private fun parseWeeklyChallenges(array: List<Any?>): List<WeeklyChallengeEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val weekKey = (obj["weekKey"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        WeeklyChallengeEntity(
            weekKey = weekKey,
            bestScore = intOf(obj["bestScore"]) ?: 0,
            bestAccuracy = intOf(obj["bestAccuracy"]) ?: 0,
            attempts = intOf(obj["attempts"]) ?: 0,
            bestStreakDays = intOf(obj["bestStreakDays"]) ?: 0,
            bestWeeklyXp = intOf(obj["bestWeeklyXp"]) ?: 0,
            // Spec key is `lastPlayedAt`; accept the entity spelling too for lenient round-trips.
            lastPlayedAtMs = longOf(obj["lastPlayedAt"]) ?: longOf(obj["lastPlayedAtMs"]) ?: 0L,
            sprintXpClaimed = flagOf(obj["sprintXpClaimed"]) ?: false,
            explorerXpClaimed = flagOf(obj["explorerXpClaimed"]) ?: false,
            habitXpClaimed = flagOf(obj["habitXpClaimed"]) ?: false,
            shieldGranted = flagOf(obj["shieldGranted"]) ?: false,
        )
    }.distinctBy { it.weekKey }

    private fun parseGrammarTopicProgress(array: List<Any?>): List<GrammarTopicProgressEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val topicId = (obj["topicId"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = (obj["unitId"] as? String) ?: "",
            levelId = (obj["levelId"] as? String) ?: "",
            lessonStageMask = intOf(obj["lessonStageMask"]) ?: 0,
            bestScorePct = intOf(obj["bestScorePct"]) ?: 0,
            passed = flagOf(obj["passed"]) ?: false,
            testedOut = flagOf(obj["testedOut"]) ?: false,
            receptiveMastery = (obj["receptiveMastery"] as? Number)?.toDouble() ?: 0.0,
            productiveMastery = (obj["productiveMastery"] as? Number)?.toDouble() ?: 0.0,
            stabilityDays = (obj["stabilityDays"] as? Number)?.toDouble() ?: 0.0,
            difficulty = (obj["difficulty"] as? Number)?.toDouble() ?: 5.0,
            repetitions = intOf(obj["repetitions"]) ?: 0,
            lapses = intOf(obj["lapses"]) ?: 0,
            lastReviewedAtMs = longOf(obj["lastReviewedAtMs"]),
            nextReviewAtMs = longOf(obj["nextReviewAtMs"]) ?: 0L,
            weakTargetsJson = (obj["weakTargetsJson"] as? String) ?: "[]",
            updatedAtMs = longOf(obj["updatedAtMs"]) ?: 0L,
        )
    }.distinctBy { it.topicId }

    private fun parseGrammarTestAttempts(array: List<Any?>): List<GrammarTestAttemptEntity> = array.mapNotNull { raw ->
        val obj = raw as? Map<*, *> ?: return@mapNotNull null
        val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        GrammarTestAttemptEntity(
            id = id,
            scope = (obj["scope"] as? String) ?: "topic",
            targetId = (obj["targetId"] as? String) ?: "",
            scorePct = intOf(obj["scorePct"]) ?: 0,
            correctCount = intOf(obj["correctCount"]) ?: 0,
            totalCount = intOf(obj["totalCount"]) ?: 0,
            passed = flagOf(obj["passed"]) ?: false,
            missedTargetsJson = (obj["missedTargetsJson"] as? String) ?: "[]",
            createdAtMs = longOf(obj["createdAtMs"]) ?: 0L,
        )
    }.distinctBy { it.id }

    /** Lenient number: accepts JSON numbers and numeric strings. */
    private fun longOf(raw: Any?): Long? = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull()
        else -> null
    }

    private fun intOf(raw: Any?): Int? = longOf(raw)?.toInt()

    /** Lenient boolean: accepts `true`/`false`, `1`/`0` and `"true"`/`"false"`. */
    private fun flagOf(raw: Any?): Boolean? = when (raw) {
        is Boolean -> raw
        is Number -> raw.toInt() != 0
        is String -> when {
            raw.equals("true", ignoreCase = true) || raw == "1" -> true
            raw.equals("false", ignoreCase = true) || raw == "0" -> false
            else -> null
        }
        else -> null
    }

    private fun escapeJson(value: String): String {
        val out = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (ch.code < 0x20) {
                    out.append("\\u%04x".format(ch.code))
                } else {
                    out.append(ch)
                }
            }
        }
        return out.toString()
    }

    private class JsonReader(private val text: String, private val strictMigration: Boolean = false) {
        private var pos = 0
        private var depth = 0
        private var parsedValues = 0

        init {
            if (text.length > MAX_JSON_CHARS) {
                throw IllegalArgumentException("Backup JSON is too large (${text.length} chars)")
            }
        }

        fun parseDocument(): Any? {
            val value = parseValue()
            skipWhitespace()
            if (pos != text.length) throw IllegalArgumentException("Trailing JSON input")
            return value
        }

        fun parseValue(): Any? {
            if (strictMigration && ++parsedValues > MAX_MIGRATION_VALUES) rejectMigration()
            skipWhitespace()
            if (pos >= text.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (text[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '${text[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            if (++depth > MAX_JSON_DEPTH) throw IllegalArgumentException("Backup JSON is too deeply nested")
            try {
                pos++ // '{'
                skipWhitespace()
                val map = linkedMapOf<String, Any?>()
                if (pos < text.length && text[pos] == '}') {
                    pos++
                    return map
                }
                while (true) {
                    skipWhitespace()
                    val key = parseString()
                    skipWhitespace()
                    expect(':')
                    if (strictMigration && map.containsKey(key)) rejectMigration()
                    val value = parseValue()
                    map[key] = value
                    skipWhitespace()
                    if (pos < text.length && text[pos] == ',') {
                        pos++
                    } else {
                        expect('}')
                        break
                    }
                }
                return map
            } finally {
                depth--
            }
        }

        private fun parseArray(): List<Any?> {
            if (++depth > MAX_JSON_DEPTH) throw IllegalArgumentException("Backup JSON is too deeply nested")
            try {
                pos++ // '['
                skipWhitespace()
                val list = mutableListOf<Any?>()
                if (pos < text.length && text[pos] == ']') {
                    pos++
                    return list
                }
                while (true) {
                    list += parseValue()
                    skipWhitespace()
                    if (pos < text.length && text[pos] == ',') {
                        pos++
                    } else {
                        expect(']')
                        break
                    }
                }
                return list
            } finally {
                depth--
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> {
                        val value = out.toString()
                        if (strictMigration) validateMigrationString(value)
                        return value
                    }
                    '\\' -> {
                        if (pos >= text.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = text[pos++]) {
                            '"', '\\', '/' -> out.append(esc)
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("Invalid \\u escape")
                                val hex = text.substring(pos, pos + 4)
                                if (strictMigration && hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
                                    rejectMigration()
                                }
                                out.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> {
                        if (strictMigration && c < '\u0020') rejectMigration()
                        out.append(c)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun validateMigrationString(value: String) {
            var i = 0
            while (i < value.length) {
                val ch = value[i++]
                if (Character.isHighSurrogate(ch)) {
                    if (i >= value.length || !Character.isLowSurrogate(value[i++])) rejectMigration()
                } else if (Character.isLowSurrogate(ch)) rejectMigration()
            }
        }

        private fun parseNumber(): Any {
            val start = pos
            if (text[pos] == '-') pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < text.length && text[pos] == '.') {
                isFloat = true
                pos++
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            val raw = text.substring(start, pos)
            if (strictMigration) {
                if (!MIGRATION_JSON_NUMBER.matches(raw)) rejectMigration()
                return MigrationNumber(raw)
            }
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun <T> parseLiteral(literal: String, value: T): T {
            if (!text.startsWith(literal, pos)) {
                throw IllegalArgumentException("Expected '$literal' at $pos")
            }
            pos += literal.length
            return value
        }

        private fun expect(ch: Char) {
            if (pos >= text.length || text[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at $pos")
            }
            pos++
        }

        private fun skipWhitespace() {
            while (pos < text.length && (if (strictMigration) {
                text[pos] == ' ' || text[pos] == '\t' || text[pos] == '\r' || text[pos] == '\n'
            } else text[pos].isWhitespace())) pos++
        }

        private companion object {
            const val MAX_JSON_CHARS = 5_000_000
            const val MAX_JSON_DEPTH = 64
            val MIGRATION_JSON_NUMBER = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")
        }
    }
}
