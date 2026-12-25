package com.shohlabs.langlearn.data.user

import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.QualifiedDictionaryEntryProof
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.ProfileStatsInputs
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.PaidWritingEntitlement
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.WordGameLaunchSettings
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.ChallengeCodeData
import com.shohlabs.langlearn.domain.model.ChallengeCodePlatform
import com.shohlabs.langlearn.domain.model.DailyStudySnapshot
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.FlashcardState
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.FsrsScheduler
import com.shohlabs.langlearn.domain.model.FsrsState
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.ConfidenceLevel
import com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine
import com.shohlabs.langlearn.domain.model.WeeklyQuest
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.io.IOException
import java.util.Calendar
import java.util.Date
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Exact legacy snapshot comparison. A numeric ID is not a cross-package sense identity. */
internal fun matchesLegacyEntrySnapshot(
    storedId: Long, storedLang: String, storedHeadword: String, storedPreview: String,
    entryId: Long, language: Language, headword: String, preview: String,
): Boolean = storedId == entryId && storedLang == language.code &&
    storedHeadword == headword && storedPreview == preview

/** Reject any conflicting historical row at this numeric ID, not only the row being edited. */
internal fun admitsLegacyEntryRows(
    favorite: FavoriteEntity?, card: FlashcardEntity?,
    entryId: Long, language: Language, headword: String, preview: String,
): Boolean =
    entryId > 0L && headword.isNotBlank() && preview.isNotBlank() &&
    (favorite == null || matchesLegacyEntrySnapshot(
        favorite.entryId, favorite.lang, favorite.headword, favorite.preview, entryId, language, headword, preview,
    )) && (card == null || matchesLegacyEntrySnapshot(
        card.entryId, card.lang, card.headword, card.preview, entryId, language, headword, preview,
    ))

internal fun legacyCardAllowsOrdinaryQueue(card: FlashcardEntity): Boolean =
    !card.isKnownSkipped && card.isSuspended == 0 &&
        card.vocabState != VocabState.KNOWN.code && card.vocabState != VocabState.SUSPENDED.code

/** No unchecked scheduler increment or corrupt numeric/state preimage is admitted. */
internal fun isValidClassicStudySchedule(card: FlashcardEntity, nowMs: Long): Boolean =
    nowMs > 0L && card.entryId > 0L && card.nextReviewAt > 0L &&
        (card.lastReviewedAt?.let { it in 1L..nowMs } ?: true) &&
        card.masteryStage in 0..4 && card.intervalDays in 0 until Int.MAX_VALUE &&
        card.easeFactor.isFinite() && card.easeFactor > 0.0 &&
        card.difficulty.isFinite() && card.difficulty in 1.0..10.0 &&
        card.stabilityDays.isFinite() && card.stabilityDays >= 0.0 &&
        card.stabilityDays < Int.MAX_VALUE.toDouble() &&
        VocabState.entries.any { it.code == card.vocabState } &&
        listOf(card.repetitions, card.lapses, card.recognitionReps, card.productionReps,
            card.contextReps, card.listeningReps, card.formReps, card.collocationReps,
            card.calibratedGuesses, card.overconfidentErrors).all { it in 0 until Int.MAX_VALUE }

/** A missing historical timestamp is not proof that an established card is new. */
internal fun classicStudyLearnedDelta(
    newlyLearned: Boolean, isCorrect: Boolean, previous: FlashcardEntity?,
): Int {
    val previouslyUntouched = previous == null || (
        previous.lastReviewedAt == null && previous.masteryStage == 0 && previous.intervalDays == 0 &&
        previous.stabilityDays in 0.0..0.25 &&
        previous.easeFactor == 2.5 && previous.difficulty == 5.0 &&
        previous.vocabState in listOf(VocabState.NEW.code, VocabState.LEARNING.code) &&
        !previous.isKnownSkipped && previous.isSuspended == 0 &&
        listOf(previous.repetitions, previous.lapses, previous.recognitionReps, previous.productionReps,
            previous.contextReps, previous.listeningReps, previous.formReps, previous.collocationReps,
            previous.calibratedGuesses, previous.overconfidentErrors).all { it == 0 }
    )
    return if (newlyLearned && isCorrect && previouslyUntouched) 1 else 0
}

/** A classic review must still name exactly the rows from its rendered round. */
internal fun admitsClassicStudyRows(
    expectedFavorite: FavoriteEntity?, expectedCard: FlashcardEntity?,
    actualFavorite: FavoriteEntity?, actualCard: FlashcardEntity?,
    entryId: Long, language: Language, headword: String, preview: String,
    mode: DictionaryMode,
): Boolean = language == mode.base && expectedFavorite == actualFavorite && expectedCard == actualCard &&
    admitsLegacyEntryRows(actualFavorite, actualCard, entryId, language, headword, preview) &&
    (actualCard == null || legacyCardAllowsOrdinaryQueue(actualCard))

/** Preserve every field of an exact existing card. Never rewrite a different legacy snapshot. */
internal fun queueCardPreservingSchedule(
    existing: FlashcardEntity?,
    entryId: Long,
    language: Language,
    headword: String,
    preview: String,
    nowMs: Long,
): FlashcardEntity = if (existing != null) {
    require(admitsLegacyEntryRows(null, existing, entryId, language, headword, preview))
    existing
} else {
    FlashcardEntity(
        entryId = entryId,
        lang = language.code,
        headword = headword,
        preview = preview,
        repetitions = 0,
        intervalDays = 0,
        easeFactor = 2.5,
        nextReviewAt = nowMs,
        masteryStage = 0,
        stabilityDays = 0.25,
        lapses = 0,
        lastReviewedAt = null,
        isKnownSkipped = false,
        vocabState = VocabState.LEARNING.code,
    )
}

internal data class TodayDueRows(
    val selection: Pair<SavedRowsOrigin, Int>,
    val cards: List<WordProgressSnapshot>,
    val logs: List<DailyStudySnapshot>,
) {
    fun cappedDue(
        expected: Pair<SavedRowsOrigin, Int>?,
        nowMs: Long,
        today: java.time.LocalDate = java.time.LocalDate.now(),
    ): List<WordProgressSnapshot> =
        if (expected != selection) emptyList()
        else ZeroWillpowerEngine.capVisibleDueQueue(cards, logs, selection.second, nowMs, today)
}

/** A mounted activation names a reference identity rather than a Room path or learner ID. */
internal class LearnStoreActivation<Db : Any>(val profileId: String, val database: Db) {
    internal val witness = Any()
}

internal class LearnStoreActivations<Db : Any> {
    // Production mutations remain serialized by UserDataRepository.writeMutex.
    // Publish only opaque activation identity to read-only presentation consumers.
    // StateFlow provides a synchronously visible immutable activation reference.
    private val mounted = MutableStateFlow<LearnStoreActivation<Db>?>(null)
    val witnesses: Flow<Any?> = mounted.map { it?.witness }.distinctUntilChanged()

    fun willSwitch(profileId: String) {
        if (mounted.value?.profileId != profileId) mounted.value = null
    }

    fun didSwitch(profileId: String, database: Db) {
        val current = mounted.value
        if (current == null || current.profileId != profileId || current.database !== database) {
            mounted.value = LearnStoreActivation(profileId, database)
        }
    }

    fun revokeForClear(database: Db) {
        val current = mounted.value
        if (current != null && current.database === database) {
            mounted.value = LearnStoreActivation(current.profileId, database)
        }
    }

    fun current(
        profileId: String,
        database: Db,
        initialized: Boolean,
        registered: Map<String, Db>,
    ): LearnStoreActivation<Db>? = mounted.value?.takeIf {
        initialized && it.profileId == profileId && it.database === database &&
            registered[profileId] === database && registered.values.count { db -> db === database } == 1
    }
}

internal class LearnSettingsAttachment<S : Any>(val settings: S?) {
    // Per-old-receipt revocation signal. It exposes no settings/learner data
    // and never becomes true again when this same object is replaced.
    private val current = MutableStateFlow(true)
    val isCurrent = current.asStateFlow()
    internal fun revoke() { current.value = false }
}

internal class LearnSettingsAttachments<S : Any> {
    private val latest = AtomicReference(LearnSettingsAttachment<S>(null))
    fun current(): LearnSettingsAttachment<S> = latest.get()

    @Synchronized
    fun attach(settings: S) {
        val previous = latest.get()
        if (previous.settings !== settings) {
            previous.revoke()
            latest.set(LearnSettingsAttachment(settings))
        }
    }

    /** Serialize the last attachment check and the synchronous, no-I/O callback. */
    @Synchronized
    fun withCurrent(expected: LearnSettingsAttachment<S>, action: () -> Unit): Boolean {
        if (latest.get() !== expected || !expected.isCurrent.value) return false
        action()
        return true
    }
}

internal class LearnOwnerReceipt(
    internal val settingsAttachment: LearnSettingsAttachment<SettingsRepository>,
    internal val settingsOwner: PracticeOwnership,
    internal val mountedStore: LearnStoreActivation<UserDatabase>,
) {
    val profileId: String get() = settingsOwner.learner.profileId
    val studyMode get() = settingsOwner.mode
}

/** A fresh table-change signal, not an owner receipt or a copy of any user rows. */
internal class WordGameSourceInvalidation internal constructor(internal val storeWitness: Any)
internal class ReaderDocumentInvalidation internal constructor(internal val storeWitness: Any)
internal const val READER_LIBRARY_PAGE_SIZE = 12
/** Null rows distinguish an admitted count with an unreadable page from a genuinely empty page. */
internal data class ReaderDocumentPage(val rows: List<ReaderDocumentEntity>?, val hasNext: Boolean)

internal fun readerDocumentPageResult(offset: Long, count: Long, rows: List<ReaderDocumentEntity>?): ReaderDocumentPage {
    require(count >= 0L && offset >= 0L && offset <= Long.MAX_VALUE - READER_LIBRARY_PAGE_SIZE)
    val expectedCount = (count - offset.coerceAtMost(count))
        .coerceAtMost(READER_LIBRARY_PAGE_SIZE.toLong()).toInt()
    return ReaderDocumentPage(rows?.takeIf { it.size == expectedCount },
        count > offset + READER_LIBRARY_PAGE_SIZE)
}
internal class ProfileStatsInvalidation internal constructor(internal val storeWitness: Any)
internal class GrammarRoadmapInvalidation internal constructor(internal val storeWitness: Any)

internal data class GrammarRoadmapSnapshot(
    val receipt: LearnOwnerReceipt,
    val placementLevel: CefrLevel?,
    val progress: List<GrammarRoadmapTopicProgress>,
    val passedLevels: Set<String>,
)

internal data class WordGameLaunchRows(
    val flashcards: List<FlashcardEntity>,
    val dailyStats: List<DailyStatsEntity>,
    // Null means this source did not request saved rows, not an empty saved list.
    val savedFavorites: List<FavoriteEntity>?,
) {
    val savedEntryIds: List<Long>? get() = savedFavorites?.map { it.entryId }

    /** Comeback IDs must name distinct currently eligible persisted cards. */
    fun admitsPriorityIds(ids: List<Long>): Boolean {
        if (ids.isEmpty() || ids.any { it <= 0L } || ids.distinct().size != ids.size) return false
        val eligible = flashcards.filter { it.isSuspended == 0 && !it.isKnownSkipped }.map { it.entryId }.toSet()
        return ids.all { it in eligible }
    }
}

/** Immutable, process-local data from the exact admitted source; never remint its receipt. */
internal data class WordGameLaunchSnapshot(
    val receipt: LearnOwnerReceipt,
    val settings: WordGameLaunchSettings,
    val rows: WordGameLaunchRows,
)

/**
 * Favorites + history + flashcard & game progress on top of [UserDatabase].
 * Supports switching the active learner's [UserDatabase] at runtime so all observed flows
 * emit the active profile's isolated learning store immediately.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserDataRepository(
    initialDb: UserDatabase,
    private val dbFactory: (String) -> UserDatabase = { initialDb },
) {
    constructor(
        initialDb: UserDatabase,
        initialSettings: SettingsRepository,
        dbFactory: (String) -> UserDatabase = { initialDb },
    ) : this(initialDb, dbFactory) {
        // Install the initial attachment before this repository is published.
        settingsAttachments.attach(initialSettings)
    }

    private val writeMutex = Mutex()
    private val dbsByProfile = linkedMapOf(LearnerProfile.DEFAULT_PROFILE_ID to initialDb)
    private val activeDbFlow = MutableStateFlow(initialDb)
    private val db: UserDatabase get() = activeDbFlow.value
    @Volatile
    private var activeProfileId: String = LearnerProfile.DEFAULT_PROFILE_ID
    private val settingsAttachments = LearnSettingsAttachments<SettingsRepository>()
    private val settingsRef: SettingsRepository? get() = settingsAttachments.current().settings
    private val learnStoreActivations = LearnStoreActivations<UserDatabase>()
    /** No database instance or row is exposed to the UI's observation. */
    internal val mountedLearnStoreWitness: Flow<Any?> = learnStoreActivations.witnesses
    @Volatile
    private var dictionaryRef: DictionaryRepository? = null

    // Replacements cannot cross a suspended owned Room transaction.
    suspend fun attachSettings(settings: SettingsRepository) = writeMutex.withLock {
        settingsAttachments.attach(settings)
    }

    fun attachDictionary(dictionary: DictionaryRepository) {
        dictionaryRef = dictionary
    }

    val favorites: Flow<List<FavoriteEntity>> = activeDbFlow.flatMapLatest { it.favorites().observeAll() }
    val history: Flow<List<HistoryEntity>> = activeDbFlow.flatMapLatest { it.history().observeRecent(HistoryDao.MAX_HISTORY) }
    /** Observe the overflow witness, not just the 200 displayed rows. */
    internal val historyPaneRows: Flow<List<HistoryEntity>> =
        activeDbFlow.flatMapLatest { it.history().observeForAdmission() }.distinctUntilChanged()
    /** Invalidation signal only; the displayed history projection is read with its owner receipt. */
    internal val historyFavorites: Flow<List<FavoriteEntity>> =
        activeDbFlow.flatMapLatest { it.favorites().observeForRecentHistory() }.distinctUntilChanged()
    val flashcards: Flow<List<FlashcardEntity>> = activeDbFlow.flatMapLatest { it.flashcards().observeAll() }

    /**
     * Room's tracker emits even for an update that does not change the row count.
     * Observe only the exact mounted activation (including same-DB replacement), not
     * an entire duplicate copy of the flashcard, daily-log or favorite tables.
     * A signal can only trigger the existing owned snapshot read, never admit it.
     */
    internal fun observeWordGameSourceInvalidations(includeSaved: Boolean): Flow<WordGameSourceInvalidation?> =
        mountedLearnStoreWitness.flatMapLatest { witness ->
            if (witness == null) flowOf<WordGameSourceInvalidation?>(null) else {
                val database = activeDbFlow.value
                val tables = if (includeSaved) arrayOf("flashcards", "daily_stats", "favorites")
                    else arrayOf("flashcards", "daily_stats")
                database.invalidationTracker.createFlow(*tables, emitInitialState = true)
                    .map<Set<String>, WordGameSourceInvalidation?> {
                        val mounted = currentLearnStoreLocked()
                        if (mounted != null && mounted.database === database && mounted.witness === witness) {
                            WordGameSourceInvalidation(witness)
                        } else null
                    }
                    .onStart { emit(null) }
                    .catch { failure ->
                        if (failure is CancellationException || failure !is Exception) throw failure
                        emit(null)
                    }
            }
        }

    /**
     * Trigger an owned summary refresh without hydrating a duplicate ambient
     * set of cards, daily logs and weekly records. A fresh signal is only a
     * mounted-store witness, never authority to read or publish a summary.
     */
    internal fun observeProfileStatsInvalidations(): Flow<ProfileStatsInvalidation?> =
        mountedLearnStoreWitness.flatMapLatest { witness ->
            if (witness == null) flowOf<ProfileStatsInvalidation?>(null) else {
                val database = activeDbFlow.value
                database.invalidationTracker.createFlow(
                    "flashcards", "daily_stats", "weekly_challenges", emitInitialState = true,
                ).map<Set<String>, ProfileStatsInvalidation?> {
                    val mounted = currentLearnStoreLocked()
                    if (mounted != null && mounted.database === database && mounted.witness === witness) {
                        ProfileStatsInvalidation(witness)
                    } else null
                }
                    .onStart { emit(null) }
                    .catch { failure ->
                        if (failure is CancellationException || failure !is Exception) throw failure
                        emit(null)
                    }
            }
        }

    internal fun observeSavedRows(): Flow<SavedRowsBatch?> {
        val settings = settingsRef ?: return flowOf(null)
        return settings.savedRowsOrigin.flatMapLatest { origin ->
            // Bind the origin before subscribing to DAO flows, never from a separate UI observer.
            val originDb = writeMutex.withLock { databaseForProfileLocked(origin.profileId) }
            activeDbFlow.flatMapLatest { activeDb ->
                if (activeDb !== originDb) {
                    flowOf<SavedRowsBatch?>(null)
                } else {
                    combine(
                        originDb.favorites().observeAll(),
                        originDb.flashcards().observeAll(),
                    ) { favorites, flashcards ->
                        val batch: SavedRowsBatch? = SavedRowsBatch(origin, favorites, flashcards)
                        batch
                    }.onStart { emit(null) }
                }
            }
        }.catch { failure ->
            if (failure is IOException) emit(null) else throw failure
        }
    }

    internal fun observeTodayDueRows(): Flow<TodayDueRows?> {
        val settings = settingsRef ?: return flowOf(null)
        return settings.dailyGoalSelection.distinctUntilChanged().flatMapLatest { selection ->
            val origin = selection.first
            val originDb = writeMutex.withLock { databaseForProfileLocked(origin.profileId) }
            activeDbFlow.flatMapLatest { activeDb ->
                if (activeDb !== originDb) {
                    flowOf<TodayDueRows?>(null)
                } else {
                    combine(
                        originDb.flashcards().observeAll(),
                        originDb.dailyStats().observeAll(),
                    ) { flashcards, logs ->
                        val batch = TodayDueRows(selection, flashcards.map { it.toSnapshot() }, logs.map { it.toSnapshot() })
                        var authorized: TodayDueRows? = null
                        settings.withCurrentSavedRows(origin) {
                            if (activeProfileId == origin.profileId && activeDbFlow.value === originDb) {
                                authorized = batch
                            }
                        }
                        authorized
                    }.onStart { emit(null) }
                }
            }.onStart { emit(null) }
        }.catch { failure ->
            if (failure is IOException) emit(null) else throw failure
        }
    }

    internal fun observeSavedRowsOrigin(): Flow<SavedRowsOrigin?> {
        val origins: Flow<SavedRowsOrigin?> = settingsRef?.savedRowsOrigin ?: flowOf(null)
        return origins.catch { failure ->
            if (failure is IOException) emit(null) else throw failure
        }
    }

    /**
     * Read-only origin receipt. The expected Settings owner must come from the rendered
     * screen, not from a newly sampled current learner. Never lazily open or register Room.
     */
    internal suspend fun captureLearnOwnerReceipt(expected: PracticeOwnership): LearnOwnerReceipt? =
        writeMutex.withLock {
            val callerContext = currentCoroutineContext()
            val attachment = settingsAttachments.current()
            val settings = attachment.settings ?: return@withLock null
            val mounted = currentLearnStoreLocked() ?: return@withLock null
            if (expected.learner.profileId != mounted.profileId) return@withLock null

            var receipt: LearnOwnerReceipt? = null
            settings.withCurrentGeneralLearningOwnership(expected) { committed ->
                settingsAttachments.withCurrent(attachment) {
                    synchronized(dbsByProfile) {
                        callerContext.ensureActive()
                        if (currentLearnStoreLocked() === mounted &&
                            committed.learner.profileId == mounted.profileId &&
                            settings.practicePresentation.value.allows(committed)
                        ) {
                            receipt = LearnOwnerReceipt(attachment, committed, mounted)
                        }
                    }
                }
            }
            receipt
        }

    /**
     * Verify the exact frozen Settings and mounted Room activation. The callback is
     * synchronous, must do no I/O or writes, and must not re-enter either lock.
     * This is not authority for a WordGame writer or a later asynchronous operation.
     */
    internal suspend fun withCurrentLearnOwnerReceipt(receipt: LearnOwnerReceipt, action: () -> Unit): Boolean =
        writeMutex.withLock { withCurrentLearnOwnerReceiptLocked(receipt, action = action) }

    /** Dictionary feedback also requires the exact original durable dictionary-mode epoch. */
    internal suspend fun withCurrentLearnOwnerReceipt(
        receipt: LearnOwnerReceipt,
        dictionaryOrigin: DictionaryStudyOrigin,
        action: () -> Unit,
    ): Boolean = writeMutex.withLock {
        withCurrentLearnOwnerReceiptLocked(receipt, dictionaryOrigin, action)
    }

    private suspend fun withCurrentLearnOwnerReceiptLocked(
        receipt: LearnOwnerReceipt,
        dictionaryOrigin: DictionaryStudyOrigin? = null,
        action: () -> Unit,
    ): Boolean {
        val callerContext = currentCoroutineContext()
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return false
        if (attachment !== receipt.settingsAttachment || currentLearnStoreLocked() !== receipt.mountedStore ||
            receipt.profileId != receipt.mountedStore.profileId
        ) return false

        var admitted = false
        val publish: (PracticeOwnership) -> Unit = { committed ->
            settingsAttachments.withCurrent(attachment) {
                synchronized(dbsByProfile) {
                    callerContext.ensureActive()
                    if (currentLearnStoreLocked() === receipt.mountedStore &&
                        committed.learner.profileId == receipt.mountedStore.profileId &&
                        settings.practicePresentation.value.allows(committed)
                    ) {
                        action()
                        admitted = true
                    }
                }
            }
        }
        if (dictionaryOrigin == null) {
            settings.withCurrentGeneralLearningOwnership(receipt.settingsOwner, publish)
        } else {
            if (dictionaryOrigin.owner != receipt.settingsOwner) return false
            settings.withCurrentDictionaryStudyOrigin(dictionaryOrigin) { publish(receipt.settingsOwner) }
        }
        return admitted
    }

    /**
     * Admit a future local WordGame writer against one exact frozen receipt and
     * execute one Room transaction. Only the captured DB's DAOs may be used in
     * the block; never call another repository method, Settings, network, or
     * external storage. Commit/rollback is inside both coroutine mutexes.
     *
     * Null is denied before the transaction. Exceptions/cancellation propagate:
     * no failure is proof of rollback after an ambiguous Room commit. This
     * prerequisite does not authorize any UI action, nonce, grade, or retry.
     */
    internal suspend fun <T : Any> withOwnedWordGameTransaction(
        receipt: LearnOwnerReceipt,
        dictionaryOrigin: DictionaryStudyOrigin? = null,
        transaction: suspend (UserDatabase) -> T,
    ): T? = withOwnedLearningTransaction(receipt, dictionaryOrigin, null, transaction = transaction)

    private suspend fun <T : Any> withOwnedLearningTransaction(
        receipt: LearnOwnerReceipt,
        dictionaryOrigin: DictionaryStudyOrigin?,
        qualifiedFavoriteEntryId: Long?,
        legacyEntryId: Long? = null,
        legacyFavoriteRemoval: Boolean = false,
        legacyDictionaryFavorite: Boolean = false,
        legacyStudyEntryId: Long? = null,
        requireSettledPracticeOwner: Boolean = false,
        transaction: suspend (UserDatabase) -> T,
    ): T? = writeMutex.withLock {
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return@withLock null
        val mounted = currentLearnStoreLocked() ?: return@withLock null
        if (attachment !== receipt.settingsAttachment || mounted !== receipt.mountedStore ||
            receipt.profileId != mounted.profileId
        ) return@withLock null

        // All registration insertions, switch/clear/delete and attachment
        // replacements share writeMutex, so no alias or replacement may become
        // registered during suspension. Settings transitions take only its fence.
        settings.withCurrentWordGameWriterOwnership(receipt.settingsOwner, dictionaryOrigin,
            qualifiedFavoriteEntryId = qualifiedFavoriteEntryId, legacyEntryId = legacyEntryId,
            legacyFavoriteRemoval = legacyFavoriteRemoval,
            legacyDictionaryFavorite = legacyDictionaryFavorite, legacyStudyEntryId = legacyStudyEntryId,
            requireSettledPracticeOwner = requireSettledPracticeOwner) {
            currentCoroutineContext().ensureActive()
            check(settingsAttachments.current() === attachment && currentLearnStoreLocked() === mounted)
            val database = mounted.database
            val committed = database.withTransaction {
                currentCoroutineContext().ensureActive()
                check(settingsAttachments.current() === attachment && currentLearnStoreLocked() === mounted)
                val result = transaction(database)
                // Cancellation during the action must not return a successful ACK.
                currentCoroutineContext().ensureActive()
                check(settingsAttachments.current() === attachment && currentLearnStoreLocked() === mounted)
                result
            }
            // A cancellation here can be a lost ACK; never return success or retry.
            currentCoroutineContext().ensureActive()
            committed
        }
    }

    /**
     * Read only from the exact cached, open Room store in the already rendered receipt.
     * Settings is admitted before and after the DAO read, never held during Room I/O.
     * Null is denied/unknown; an empty confirmed row list is a valid empty learner.
     */
    internal suspend fun readWordGameLaunchSnapshot(
        receipt: LearnOwnerReceipt,
        includeSaved: Boolean,
    ): WordGameLaunchSnapshot? = writeMutex.withLock {
        readWordGameLaunchSnapshotLocked(receipt, includeSaved)
    }

    private suspend fun readWordGameLaunchSnapshotLocked(
        receipt: LearnOwnerReceipt,
        includeSaved: Boolean,
    ): WordGameLaunchSnapshot? {
        if (!withCurrentLearnOwnerReceiptLocked(receipt) {}) return null
        val settings = receipt.settingsAttachment.settings ?: return null
        val before = settings.readWordGameLaunchSettings(receipt.settingsOwner) ?: return null
        if (!withCurrentLearnOwnerReceiptLocked(receipt) {}) return null

        val database = receipt.mountedStore.database
        val rows = try {
            database.withTransaction {
                WordGameLaunchRows(
                    flashcards = database.flashcards().getAll().sortedBy { it.nextReviewAt },
                    dailyStats = database.dailyStats().getAll().toList(),
                    savedFavorites = if (includeSaved) {
                        database.favorites().getAll().sortedByDescending { it.addedAt }
                    } else null,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        val cardIds = rows.flashcards.map { it.entryId }
        val savedIds = rows.savedEntryIds
        if (cardIds.any { it <= 0L } || cardIds.distinct().size != cardIds.size ||
            (savedIds != null && (savedIds.any { it <= 0L } || savedIds.distinct().size != savedIds.size))
        ) return null
        val after = settings.readWordGameLaunchSettings(receipt.settingsOwner) ?: return null
        if (before != after) return null
        currentCoroutineContext().ensureActive()
        var result: WordGameLaunchSnapshot? = null
        withCurrentLearnOwnerReceiptLocked(receipt) {
            result = WordGameLaunchSnapshot(receipt, after, rows)
        }
        return result
    }

    /** Same original registered store + exact committed paid receipt. No nested Settings lock. */
    internal suspend fun withCurrentPaidWritingOwnerReceipt(
        receipt: LearnOwnerReceipt, paid: PaidWritingEntitlement, action: () -> Unit,
    ): Boolean = writeMutex.withLock { withCurrentPaidWritingOwnerReceiptLocked(receipt, paid, null, action) }

    private suspend fun withCurrentPaidWritingOwnerReceiptLocked(
        receipt: LearnOwnerReceipt, paid: PaidWritingEntitlement,
        expectedLearning: WordGameLaunchSettings?, action: () -> Unit,
    ): Boolean {
        val callerContext = currentCoroutineContext()
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return false
        if (receipt.settingsOwner != paid.owner ||
            attachment !== receipt.settingsAttachment || currentLearnStoreLocked() !== receipt.mountedStore ||
            receipt.profileId != receipt.mountedStore.profileId
        ) return false
        var published = false
        settings.withCurrentWritingEntitlement(paid, expectedLearning) {
            settingsAttachments.withCurrent(attachment) {
                synchronized(dbsByProfile) {
                    callerContext.ensureActive()
                    if (currentLearnStoreLocked() === receipt.mountedStore &&
                        settings.practicePresentation.value.allows(receipt.settingsOwner)
                    ) {
                        action()
                        published = true
                    }
                }
            }
        }
        return published
    }

    /** Read actual rows without holding Settings, then admit exact paid and learning inputs together. */
    internal suspend fun withCurrentPaidWritingLaunchSnapshot(
        receipt: LearnOwnerReceipt, paid: PaidWritingEntitlement, action: (WordGameLaunchSnapshot) -> Unit,
    ): Boolean = writeMutex.withLock {
        if (!withCurrentPaidWritingOwnerReceiptLocked(receipt, paid, null) {}) return@withLock false
        val snapshot = readWordGameLaunchSnapshotLocked(receipt, includeSaved = false) ?: return@withLock false
        withCurrentPaidWritingOwnerReceiptLocked(receipt, paid, snapshot.settings) { action(snapshot) }
    }

    /**
     * Final publication/navigation only for the same rendered paid receipt and
     * actual unchanged rows/settings. The Room transaction is finished before
     * the single Settings fence read of both the entitlement and learning inputs.
     */
    internal suspend fun withUnchangedPaidWritingSnapshot(
        expected: WordGameLaunchSnapshot, paid: PaidWritingEntitlement, action: () -> Unit,
    ): Boolean = writeMutex.withLock {
        val receipt = expected.receipt
        if (expected.rows.savedFavorites != null ||
            !withCurrentPaidWritingOwnerReceiptLocked(receipt, paid, null) {}
        ) return@withLock false
        val current = readWordGameLaunchSnapshotLocked(receipt, includeSaved = false) ?: return@withLock false
        if (current != expected) return@withLock false
        withCurrentPaidWritingOwnerReceiptLocked(receipt, paid, expected.settings, action)
    }

    /**
     * Re-read and compare the exact proposed queue input after dictionary I/O, then
     * synchronously publish under the same repository ownership and fresh Settings check.
     * No Room I/O inside the Settings callback. Mounted write authority is separate.
     */
    internal suspend fun withUnchangedWordGameLaunchSnapshot(
        expected: WordGameLaunchSnapshot,
        dictionaryOrigin: DictionaryStudyOrigin?,
        action: () -> Unit,
    ): Boolean = writeMutex.withLock {
        val receipt = expected.receipt
        val current = readWordGameLaunchSnapshotLocked(
            receipt, includeSaved = expected.rows.savedFavorites != null,
        ) ?: return@withLock false
        if (current != expected) return@withLock false

        val callerContext = currentCoroutineContext()
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return@withLock false
        if (attachment !== receipt.settingsAttachment || currentLearnStoreLocked() !== receipt.mountedStore) {
            return@withLock false
        }
        var published = false
        settings.withCurrentWordGameLaunchSettings(expected.settings, dictionaryOrigin) {
            settingsAttachments.withCurrent(attachment) {
                synchronized(dbsByProfile) {
                    callerContext.ensureActive()
                    if (currentLearnStoreLocked() === receipt.mountedStore &&
                        settings.practicePresentation.value.allows(expected.settings.owner)
                    ) {
                        action()
                        published = true
                    }
                }
            }
        }
        published
    }

    private fun currentLearnStoreLocked(): LearnStoreActivation<UserDatabase>? = synchronized(dbsByProfile) {
        val active = activeDbFlow.value
        val opened = try {
            active.isOpen
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        learnStoreActivations.current(activeProfileId, active, opened, dbsByProfile)
    }

    /**
     * Read-only event-time witness for an already captured adult presentation.
     * This checks the actual mounted activation and attachment, not just a
     * learner ID or a cached Settings receipt. No database open, read, or write.
     * It is not transaction authority; owned storage writes still use the
     * original coroutine locks and Settings fence.
     */
    internal fun isCurrentAdMount(
        receipt: LearnOwnerReceipt, frame: PracticePresentation, witness: Any,
    ): Boolean {
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return false
        val owner = receipt.settingsOwner
        if (attachment !== receipt.settingsAttachment || !owner.admitsAdultFeature ||
            receipt.mountedStore.witness !== witness ||
            settings.practicePresentation.value !== frame || !frame.allows(owner)) return false
        // Registry lookup is synchronized; the activation itself is now an
        // atomic StateFlow reference. Repeat after attachment/frame reads to
        // reject an observed crossing, including same-ID clear and A→B→A.
        return currentLearnStoreLocked() === receipt.mountedStore &&
            settingsAttachments.current() === attachment &&
            settings.practicePresentation.value === frame &&
            currentLearnStoreLocked() === receipt.mountedStore
    }

    internal suspend fun withAuthorizedSavedRows(origin: SavedRowsOrigin, action: () -> Unit) {
        writeMutex.withLock {
            if (activeProfileId != origin.profileId) return@withLock
            settingsRef?.withCurrentSavedRows(origin) { action() }
        }
    }

    internal suspend fun removeFavoriteFromSavedRows(origin: SavedRowsOrigin, row: FavoriteEntity) {
        writeMutex.withLock {
            val settings = settingsRef ?: return@withLock
            if (activeProfileId != origin.profileId) return@withLock
            settings.withCurrentSavedRows(origin) {
                val favoritesDao = databaseForProfileLocked(origin.profileId).favorites()
                if (favoritesDao.get(row.entryId) != row) return@withCurrentSavedRows
                favoritesDao.delete(row.entryId)
                settings.recordDeletedFavoriteId(origin.profileId, row.entryId)
            }
        }
    }

    internal suspend fun setSuspendedFromSavedRows(origin: SavedRowsOrigin, row: FlashcardEntity) {
        writeMutex.withLock {
            val settings = settingsRef ?: return@withLock
            if (activeProfileId != origin.profileId) return@withLock
            settings.withCurrentSavedRows(origin) {
                val cards = databaseForProfileLocked(origin.profileId).flashcards()
                if (cards.get(row.entryId) != row) return@withCurrentSavedRows
                writeSuspendedState(cards, row, row.isSuspended == 0)
            }
        }
    }

    val readerDocuments: Flow<List<ReaderDocumentEntity>> = activeDbFlow.flatMapLatest { it.readerDocuments().observeAll() }

    /**
     * An opaque change signal for the exact mounted Reader library. Avoid
     * loading every document body merely to trigger the separately admitted
     * full-row read; table invalidations also detect same-ID edits.
     */
    internal fun observeReaderDocumentInvalidations(): Flow<ReaderDocumentInvalidation?> =
        mountedLearnStoreWitness.flatMapLatest { witness ->
            if (witness == null) flowOf<ReaderDocumentInvalidation?>(null) else {
                val database = activeDbFlow.value
                database.invalidationTracker.createFlow("reader_documents", emitInitialState = true)
                    .map<Set<String>, ReaderDocumentInvalidation?> {
                        val mounted = currentLearnStoreLocked()
                        if (mounted != null && mounted.database === database && mounted.witness === witness) {
                            ReaderDocumentInvalidation(witness)
                        } else null
                    }
                    .onStart { emit(null) }
                    .catch { failure ->
                        if (failure is CancellationException || failure !is Exception) throw failure
                        emit(null)
                    }
            }
        }

    internal suspend fun insertReaderDocument(
        receipt: LearnOwnerReceipt, doc: ReaderDocumentEntity, current: () -> Boolean,
    ): Boolean = withOwnedLearningTransaction(receipt, null, null) { db ->
        val dao = db.readerDocuments()
        if (dao.get(doc.id) != null || !current()) return@withOwnedLearningTransaction false
        dao.insert(doc)
        check(dao.get(doc.id) == doc && current())
        true
    } == true

    /**
     * Current opaque physical activation for read-only presentation guards.
     * The observed Flow is a change signal, not a synchronous StateFlow.
     * This uses the existing synchronized/open/unique registered-store check,
     * works for local adult/child/unregistered learners, and is not write authority.
     */
    internal fun currentLearnStoreWitness(): Any? = currentLearnStoreLocked()?.witness

    /** Read-only display check; compose with the atomic mounted-store witness.
     * Never open a database, infer a profile, or authorize a writer here. */
    internal fun isCurrentReaderLibraryMount(
        receipt: LearnOwnerReceipt, frame: PracticePresentation, witness: Any,
    ): Boolean {
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return false
        return attachment === receipt.settingsAttachment && receipt.mountedStore.witness === witness &&
            settings.practicePresentation.value === frame && frame.allows(receipt.settingsOwner) &&
            currentLearnStoreLocked() === receipt.mountedStore &&
            settingsAttachments.current() === attachment &&
            settings.practicePresentation.value === frame &&
            currentLearnStoreLocked() === receipt.mountedStore
    }

    /** The library may display only rows read from its exact admitted learner store. */
    internal suspend fun readerDocumentsOwned(
        receipt: LearnOwnerReceipt, current: () -> Boolean,
    ): List<ReaderDocumentEntity>? {
        return try {
            val rows = withOwnedLearningTransaction(receipt, null, null) { db ->
                check(current())
                db.readerDocuments().getAll().also { check(current()) }
            } ?: return null
            var admitted = false
            withCurrentLearnOwnerReceipt(receipt) { admitted = current() }
            rows.takeIf { admitted }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Admit a bounded exact-row page and its count in the same physical learner
     * transaction. No metadata-only identity: opening/deleting still requires
     * the rendered full row. A failed body read is not an empty library.
     */
    internal suspend fun readerDocumentPageOwned(
        receipt: LearnOwnerReceipt, offset: Long, current: () -> Boolean,
    ): ReaderDocumentPage? {
        if (offset < 0L || offset % READER_LIBRARY_PAGE_SIZE != 0L ||
            offset > Long.MAX_VALUE - READER_LIBRARY_PAGE_SIZE) return null
        return try {
            val page = withOwnedLearningTransaction(receipt, null, null) { db ->
                check(current())
                val dao = db.readerDocuments()
                val count = dao.countForProfileExport()
                check(count >= 0L && current())
                // COUNT has no body payload. A giant legacy row can make a
                // page unreadable; preserve it and permit explicit navigation
                // to other pages rather than silently omitting/truncating it.
                val rows = try {
                    dao.getPage(READER_LIBRARY_PAGE_SIZE, offset)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                check(current())
                readerDocumentPageResult(offset, count, rows)
            } ?: return null
            var admitted = false
            withCurrentLearnOwnerReceipt(receipt) { admitted = current() }
            page.takeIf { admitted }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /** Opening a stored document is a read, not an implicit recency write. */
    internal suspend fun readerDocumentMatchesOwned(
        receipt: LearnOwnerReceipt, expected: ReaderDocumentEntity, current: () -> Boolean,
    ): Boolean = try {
        withOwnedLearningTransaction(receipt, null, null) { db ->
            current() && db.readerDocuments().get(expected.id) == expected && current()
        } == true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    /** A document ID alone is not a deletion target. Admit the actual rendered row,
     * old mounted database, and current visit, then prove absence after commit. */
    internal suspend fun deleteReaderDocumentOwned(
        receipt: LearnOwnerReceipt, expected: ReaderDocumentEntity, current: () -> Boolean,
    ): EntryDetailMutationOutcome {
        if (expected.id.isBlank() || !current()) return EntryDetailMutationOutcome.Denied
        return try {
            val outcome = withOwnedLearningTransaction(receipt, null, null) { db ->
                val dao = db.readerDocuments()
                if (!current() || dao.get(expected.id) != expected || !current()) {
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                }
                dao.deleteById(expected.id)
                check(dao.get(expected.id) == null && current())
                EntryDetailMutationOutcome.Committed
            } ?: EntryDetailMutationOutcome.Denied
            if (outcome != EntryDetailMutationOutcome.Committed) return outcome
            // A separate read after the Room commit; owner or row uncertainty
            // cannot be reported as success or auto-retried.
            val absent = withOwnedLearningTransaction(receipt, null, null) { db ->
                current() && db.readerDocuments().get(expected.id) == null && current()
            } == true
            var admitted = false
            if (absent) withCurrentLearnOwnerReceipt(receipt) { admitted = current() }
            if (admitted) EntryDetailMutationOutcome.Committed else EntryDetailMutationOutcome.Unknown
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EntryDetailMutationOutcome.Unknown
        }
    }

    suspend fun deleteReaderDocument(id: String) {
        val db = activeDbFlow.first()
        db.readerDocuments().deleteById(id)
    }
    val errorEvents: Flow<List<ErrorEventEntity>> = activeDbFlow.flatMapLatest { it.errorEvents().observeAll() }
    val mediaProgress: Flow<List<MediaLessonProgressEntity>> = activeDbFlow.flatMapLatest { it.mediaLessonProgress().observeAll() }
    val chunkCards: Flow<List<ChunkCardEntity>> = activeDbFlow.flatMapLatest { it.chunkCards().observeAll() }
    val gradedStoryProgress: Flow<List<GradedStoryProgressEntity>> = activeDbFlow.flatMapLatest { it.gradedStoryProgress().observeAll() }

    suspend fun saveMediaLessonProgress(progress: MediaLessonProgressEntity) = writeMutex.withLock {
        db.mediaLessonProgress().upsert(progress)
    }

    suspend fun saveChunkCard(
        phrase: String,
        baseEntryId: Long? = null,
        contextSentence: String = "",
        translationL1: String = "",
        sourceType: String = "graded_reader",
        sourceId: String = "",
    ): ChunkCardEntity = writeMutex.withLock {
        val clean = phrase.trim()
        val key = com.shohlabs.langlearn.core.text.TextNormalizer.searchKey(clean).ifBlank { clean.lowercase() }
        val existing = db.chunkCards().getByKey(key)
        val now = System.currentTimeMillis()
        val card = existing?.copy(
            contextSentence = contextSentence.ifBlank { existing.contextSentence },
            translationL1 = translationL1.ifBlank { existing.translationL1 },
            baseEntryId = baseEntryId ?: existing.baseEntryId,
            sourceType = sourceType.ifBlank { existing.sourceType },
            sourceId = sourceId.ifBlank { existing.sourceId },
        ) ?: ChunkCardEntity(
            id = java.util.UUID.randomUUID().toString(),
            phrase = clean,
            normalizedKey = key,
            baseEntryId = baseEntryId,
            contextSentence = contextSentence,
            translationL1 = translationL1,
            sourceType = sourceType,
            sourceId = sourceId,
            vocabState = VocabState.LEARNING.code,
            stabilityDays = 0.25,
            difficulty = 5.0,
            dueEpochMs = now,
            reps = 0,
            lapses = 0,
            lastReviewEpochMs = null,
            createdAtMs = now,
        )
        db.chunkCards().upsert(card)
        card
    }

    suspend fun saveGradedStoryProgress(
        storyId: String,
        completed: Boolean,
        comprehensionScore: Int,
    ) = writeMutex.withLock {
        val existing = db.gradedStoryProgress().get(storyId)
        val updated = GradedStoryProgressEntity(
            storyId = storyId,
            completed = (existing?.completed ?: false) || completed,
            comprehensionScore = maxOf(existing?.comprehensionScore ?: 0, comprehensionScore),
            lastReadEpochMs = System.currentTimeMillis(),
            audioDownloaded = existing?.audioDownloaded ?: false,
        )
        db.gradedStoryProgress().upsert(updated)
    }

    val strugglingWords: Flow<List<FlashcardEntity>> = flashcards.map { list ->
        list.filter { it.lapses > 4 || it.overconfidentErrors >= 2 }
    }
    val dailyStats: Flow<List<DailyStatsEntity>> = activeDbFlow.flatMapLatest { it.dailyStats().observeAll() }

    val coinBalance: Flow<Int> = activeDbFlow.flatMapLatest { it.coinLedger().observeBalance() }
    val coinTransactions: Flow<List<CoinLedgerEntity>> = activeDbFlow.flatMapLatest { it.coinLedger().observeAll() }

    /** All weekly challenge records of the active profile, newest ISO week first. */
    val weeklyRecords: Flow<List<WeeklyChallengeEntity>> =
        activeDbFlow.flatMapLatest { it.weeklyChallenges().observeAll() }

    /** Imported challenge friends of the active profile, ranked by score (§6.3/§7). */
    val leaderboardPeers: Flow<List<LeaderboardPeerEntity>> =
        activeDbFlow.flatMapLatest { it.leaderboardPeers().observeAll() }

    /** Opaque table-change signal, never a learner receipt or a copy of test payloads. */
    internal fun observeGrammarRoadmapInvalidations(): Flow<GrammarRoadmapInvalidation?> =
        mountedLearnStoreWitness.flatMapLatest { witness ->
            if (witness == null) flowOf<GrammarRoadmapInvalidation?>(null) else {
                val database = activeDbFlow.value
                database.invalidationTracker.createFlow(
                    "grammar_topic_progress", "grammar_test_attempts", emitInitialState = true,
                ).map<Set<String>, GrammarRoadmapInvalidation?> {
                    val mounted = currentLearnStoreLocked()
                    if (mounted != null && mounted.database === database && mounted.witness === witness) {
                        GrammarRoadmapInvalidation(witness)
                    } else null
                }.onStart { emit(null) }
                    .catch { failure ->
                        if (failure is CancellationException || failure !is Exception) throw failure
                        emit(null)
                    }
            }
        }

    /** Exact frozen learner and store, with committed settings checks around Room I/O. */
    internal suspend fun readGrammarRoadmapSnapshot(receipt: LearnOwnerReceipt): GrammarRoadmapSnapshot? =
        writeMutex.withLock {
            if (receipt.studyMode.partner != Language.ENGLISH || !withCurrentLearnOwnerReceiptLocked(receipt) {}) return@withLock null
            val settings = receipt.settingsAttachment.settings ?: return@withLock null
            val before = settings.readWordGameLaunchSettings(receipt.settingsOwner) ?: return@withLock null
            if (!withCurrentLearnOwnerReceiptLocked(receipt) {}) return@withLock null
            val database = receipt.mountedStore.database
            val rows = try {
                database.withTransaction {
                    database.grammarTopicProgress().getRoadmapProgress() to
                        database.grammarTestAttempts().getPassedRoadmapLevels().toSet()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withLock null
            }
            val after = settings.readWordGameLaunchSettings(receipt.settingsOwner) ?: return@withLock null
            if (before != after) return@withLock null
            currentCoroutineContext().ensureActive()
            var result: GrammarRoadmapSnapshot? = null
            withCurrentLearnOwnerReceiptLocked(receipt) {
                result = GrammarRoadmapSnapshot(receipt, after.placementLevel, rows.first, rows.second)
            }
            result
        }

    /** All A0-C2 grammar topic progress rows for the active profile. */
    val grammarProgress: Flow<List<GrammarTopicProgressEntity>> =
        activeDbFlow.flatMapLatest { profileDb ->
            kotlinx.coroutines.flow.combine(
                profileDb.grammarTopicProgress().observeAll(),
                profileDb.grammarTestAttempts().observeAll(),
            ) { progress, attempts ->
                val earned = attempts.asSequence().filter { it.scope == "topic" && it.totalCount > 0 }
                    .groupBy { it.targetId }
                progress.map { row ->
                    if (!row.testedOut) row else {
                        val tests = earned[row.topicId].orEmpty()
                        val passed = tests.any { it.passed }
                        row.copy(
                            testedOut = false,
                            passed = passed,
                            bestScorePct = tests.maxOfOrNull { it.scorePct } ?: 0,
                            nextReviewAtMs = if (!passed && row.repetitions == 0) 0 else row.nextReviewAtMs,
                        )
                    }
                }
            }
        }

    /** All grammar test attempts for the active profile, newest first. */
    val grammarTestAttempts: Flow<List<GrammarTestAttemptEntity>> =
        activeDbFlow.flatMapLatest { it.grammarTestAttempts().observeAll() }

    fun observeWeeklyRecord(weekKey: String): Flow<WeeklyChallengeEntity?> =
        activeDbFlow
            .flatMapLatest { it.weeklyChallenges().observeAll() }
            .map { records -> records.firstOrNull { it.weekKey == weekKey } }
            .distinctUntilChanged()

    suspend fun weeklyRecord(weekKey: String): WeeklyChallengeEntity? = db.weeklyChallenges().get(weekKey)

    fun isFavorite(entryId: Long): Flow<Boolean> = activeDbFlow.flatMapLatest { it.favorites().observeIsFavorite(entryId) }

    fun flashcard(entryId: Long): Flow<FlashcardEntity?> = activeDbFlow.flatMapLatest { it.flashcards().observeOne(entryId) }

    // Every registry insertion needs writeMutex, including the two DAO-flow
    // registration sites. No raw DB is published through the repository API.
    private fun databaseForProfileLocked(profileId: String): UserDatabase = synchronized(dbsByProfile) {
        dbsByProfile.getOrPut(profileId) { dbFactory(profileId) }
    }

    suspend fun switchProfile(profileId: String) = writeMutex.withLock {
        switchProfileLocked(profileId)
    }

    private suspend fun switchProfileLocked(profileId: String) {
        // Revoke before the profile ID changes, even if opening the target later fails.
        learnStoreActivations.willSwitch(profileId)
        activeProfileId = profileId
        val target = databaseForProfileLocked(profileId)
        if (activeDbFlow.value !== target) {
            activeDbFlow.value = target
        }
        learnStoreActivations.didSwitch(profileId, target)
    }

    suspend fun deleteProfileData(context: Context?, profileId: String) = writeMutex.withLock {
        if (profileId == LearnerProfile.DEFAULT_PROFILE_ID) {
            val defaultDb = databaseForProfileLocked(LearnerProfile.DEFAULT_PROFILE_ID)
            // Revoke before clear: a cancelled operation may have already changed Room.
            learnStoreActivations.revokeForClear(defaultDb)
            defaultDb.withTransaction {
                defaultDb.favorites().clearAll()
                defaultDb.history().clear()
                defaultDb.flashcards().clearAll()
                defaultDb.dailyStats().clearAll()
                defaultDb.weeklyChallenges().clearAll()
                defaultDb.leaderboardPeers().clearAll()
                defaultDb.coinLedger().clearAll()
                defaultDb.weeklyHabit().clearAll()
                defaultDb.grammarTopicProgress().clearAll()
                defaultDb.grammarTestAttempts().clearAll()
                defaultDb.errorEvents().clearAll()
                defaultDb.readerDocuments().clearAll()
                defaultDb.mediaLessonProgress().clearAll()
                defaultDb.chunkCards().clearAll()
                defaultDb.gradedStoryProgress().clearAll()
                // Only the existing deliberate profile-clear transaction, not migration/restore.
                defaultDb.qualifiedFavorites().let { qualified ->
                    qualified.clearInboxForExplicitProfileDeletion()
                    qualified.clearStatesForExplicitProfileDeletion()
                    qualified.clearOperationsForExplicitProfileDeletion()
                    qualified.clearRegistrationForExplicitProfileDeletion()
                }
            }
        } else {
            if (activeProfileId == profileId) {
                // Must not close the active DB while it's active. Switch first (to default profile).
                switchProfileLocked(LearnerProfile.DEFAULT_PROFILE_ID)
            }
            val removed = synchronized(dbsByProfile) { dbsByProfile.remove(profileId) }
            removed?.let { learnStoreActivations.revokeForClear(it) }
            removed?.close()
            if (context != null) {
                UserDatabase.deleteForProfile(context, profileId)
            }
        }
    }

    /**
     * Unmounted candidate only. Freeze the actual rendered original owner,
     * matching dictionary direction, authentic immutable package proof, explicit
     * local registration, and expected state. Never re-read an ambient owner.
     */
    internal class QualifiedFavoriteWriteVisit(
        internal val receipt: LearnOwnerReceipt,
        internal val dictionaryOrigin: DictionaryStudyOrigin,
    ) {
        private var revoked = false
        private var queued: Any? = null
        private var started = false
        private var admitted = false
        private var published = false

        @Synchronized
        internal fun begin(token: Any): Boolean {
            if (revoked || started || queued != null || dictionaryOrigin.owner != receipt.settingsOwner) return false
            started = true
            queued = token
            admitted = false
            published = false
            return true
        }

        @Synchronized
        internal fun admit(token: Any): Boolean {
            if (revoked || queued !== token || admitted) return false
            admitted = true
            return true
        }

        @Synchronized
        fun revoke() {
            revoked = true
            queued = null
        }

        @Synchronized
        internal fun canAcknowledge(token: Any): Boolean =
            !revoked && queued === token && admitted && !published

        /** The actual final UI callback is synchronous, not a later Boolean navigation grant. */
        @Synchronized
        internal fun publish(token: Any, action: () -> Unit): Boolean {
            if (!canAcknowledge(token)) return false
            published = true
            action()
            return true
        }

        @Synchronized
        internal fun finish(token: Any) {
            if (queued === token) queued = null
        }
    }

    internal class QualifiedFavoriteWriteRequest(
        internal val visit: QualifiedFavoriteWriteVisit,
        internal val proof: QualifiedDictionaryEntryProof,
        internal val input: QualifiedFavoriteStorageInput,
    ) {
        internal val receipt get() = visit.receipt
        internal val dictionaryOrigin get() = visit.dictionaryOrigin
        private val started = java.util.concurrent.atomic.AtomicBoolean(false)
        internal fun consumeOnce(): Boolean = started.compareAndSet(false, true)
    }

    /**
     * Only publishCommitted can present success to a future mounted route,
     * synchronously under exact owner/store/source + one-use visit admission.
     * Returned outcomes are evidence for the coordinator, not an async UI grant.
     */
    internal suspend fun recordQualifiedFavorite(
        request: QualifiedFavoriteWriteRequest,
        publishCommitted: (QualifiedFavoriteOutcome.Committed) -> Unit = {},
    ): QualifiedFavoriteOutcome {
        val input = request.input
        val visit = request.visit
        fun denied(reason: QualifiedFavoriteDenial) = QualifiedFavoriteOutcome.Denied(reason)
        if (!request.consumeOnce() || !visit.begin(request)) return denied(QualifiedFavoriteDenial.CONFLICT)
        try {
            if (!request.receipt.settingsOwner.registered || request.receipt.settingsOwner.createdAtMs <= 0L)
                return denied(QualifiedFavoriteDenial.OWNER_UNREGISTERED)
            val dictionary = dictionaryRef ?: return denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)
            val proof = request.proof
            val rendered = input.rendered
            val sourceLanguage = Language.entries.firstOrNull { it.code == proof.entry.lang }
                ?: return denied(QualifiedFavoriteDenial.INVALID)
            // The existing writer-origin fence supports exact same-direction
            // dictionary/study actions only. Different direction is held, not remapped.
            if (request.dictionaryOrigin.owner != request.receipt.settingsOwner ||
                request.dictionaryOrigin.dictionaryMode != request.receipt.studyMode ||
                !qualifiedFavoriteDirectionMatches(request.dictionaryOrigin.dictionaryMode, sourceLanguage, proof.previewTarget) ||
                rendered.identity != QualifiedFavoriteBackup.Identity(
                    proof.packageSha256, proof.entry.id, proof.fingerprint,
                ) || rendered.lang != proof.entry.lang || rendered.headword != proof.entry.headword ||
                rendered.previewTarget != proof.previewTarget.code || rendered.preview != proof.preview
            ) return denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)
            val sourceCurrent = try { dictionary.isCurrentQualifiedEntry(proof) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            if (!sourceCurrent || dictionaryRef !== dictionary)
                return denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)

            // No dictionary I/O inside the actual Settings/Room transaction.
            // A visit revoked BEFORE actual admission cannot mutate; after
            // admission, original exact historical data may finish isolated.
            val result = performQualifiedFavoriteStorage(
                request.receipt, request.dictionaryOrigin, input, admit = { visit.admit(request) },
            )
            if (result !is QualifiedFavoriteOutcome.Committed) {
                if (result is QualifiedFavoriteOutcome.Unknown) visit.revoke()
                return result
            }
            val confirmed = try { confirmQualifiedFavorite(request, dictionary, result, publishCommitted) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            if (!confirmed) {
                visit.revoke()
                return QualifiedFavoriteOutcome.Unknown(input.operationId)
            }
            return result
        } catch (cancelled: CancellationException) {
            visit.revoke()
            throw cancelled
        } finally {
            visit.finish(request)
        }
    }

    private suspend fun performQualifiedFavoriteStorage(
        receipt: LearnOwnerReceipt, origin: DictionaryStudyOrigin, input: QualifiedFavoriteStorageInput,
        admit: () -> Boolean,
    ): QualifiedFavoriteOutcome {
        if (!receipt.settingsOwner.registered || receipt.settingsOwner.createdAtMs <= 0L)
            return QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.OWNER_UNREGISTERED)
        if (origin.owner != receipt.settingsOwner || origin.dictionaryMode != receipt.studyMode)
            return QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)
        return try {
            // Same single committed Settings snapshot includes strict raw legacy
            // tombstone absence for THIS numeric ID, exact owner and dictionary
            // epoch; unknown/malformed raw is denied without rewriting it.
            withOwnedLearningTransaction(receipt, origin, input.rendered.identity.entryId) { database ->
                if (!admit()) return@withOwnedLearningTransaction QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)
                QualifiedFavoriteStoreTransaction.apply(database, receipt.profileId,
                    receipt.settingsOwner.createdAtMs, receipt.settingsOwner.registered, input)
            } ?: QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)
        } catch (cancelled: CancellationException) {
            // A cancellation near commit can be a lost acknowledgement.
            // Request UUID is consumed; no blind retry or false success.
            throw cancelled
        } catch (_: Exception) {
            QualifiedFavoriteOutcome.Unknown(input.operationId)
        }
    }

    /**
     * Storage-boundary instrumentation only, using actual synthetic Room,
     * strict legacy Settings fence and captured owner. Production source must
     * go through recordQualifiedFavorite's authentic package/rendered proof.
     */
    @androidx.annotation.VisibleForTesting(otherwise = androidx.annotation.VisibleForTesting.PRIVATE)
    internal suspend fun recordQualifiedFavoriteStorageFixture(
        receipt: LearnOwnerReceipt, origin: DictionaryStudyOrigin, input: QualifiedFavoriteStorageInput,
        visit: QualifiedFavoriteWriteVisit = QualifiedFavoriteWriteVisit(receipt, origin),
    ): QualifiedFavoriteOutcome {
        val token = Any()
        if (visit.receipt !== receipt || visit.dictionaryOrigin != origin || !visit.begin(token))
            return QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.OWNER_OR_SOURCE_STALE)
        return try {
            val result = performQualifiedFavoriteStorage(receipt, origin, input, admit = { visit.admit(token) })
            if (result is QualifiedFavoriteOutcome.Committed && !visit.canAcknowledge(token)) {
                visit.revoke()
                QualifiedFavoriteOutcome.Unknown(input.operationId)
            } else {
                if (result is QualifiedFavoriteOutcome.Unknown) visit.revoke()
                result
            }
        } catch (cancelled: CancellationException) {
            visit.revoke()
            throw cancelled
        } finally { visit.finish(token) }
    }

    /** Exact durable operation + materialized tip read back before returning an ACK. */
    private suspend fun confirmQualifiedFavorite(
        request: QualifiedFavoriteWriteRequest, dictionary: DictionaryRepository,
        committed: QualifiedFavoriteOutcome.Committed,
        publishCommitted: (QualifiedFavoriteOutcome.Committed) -> Unit,
    ): Boolean = writeMutex.withLock {
        val receipt = request.receipt
        val origin = request.dictionaryOrigin
        if (!request.visit.canAcknowledge(request) || dictionaryRef !== dictionary ||
            !withCurrentLearnOwnerReceiptLocked(receipt, origin) {})
            return@withLock false
        val db = receipt.mountedStore.database
        val observed = db.withTransaction {
            QualifiedFavoriteStoreTransaction.matchesCommittedReadback(db, committed)
        }
        if (!observed || dictionaryRef !== dictionary || !dictionary.isCurrentQualifiedEntry(request.proof))
            return@withLock false
        // No Room/dictionary I/O under this final exact owner + legacy marker
        // admission. A stale package/owner/store or unknown exposes no success.
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return@withLock false
        if (attachment !== receipt.settingsAttachment || currentLearnStoreLocked() !== receipt.mountedStore)
            return@withLock false
        settings.withCurrentWordGameWriterOwnership(receipt.settingsOwner, origin,
            qualifiedFavoriteEntryId = committed.operation.entryId) {
            currentCoroutineContext().ensureActive()
            if (settingsAttachments.current() !== attachment || currentLearnStoreLocked() !== receipt.mountedStore ||
                dictionaryRef !== dictionary) false
            else request.visit.publish(request) { publishCommitted(committed) }
        } == true
    }

    /**
     * Read only the explicitly captured, existing learner/store scope. The
     * future mounted caller supplies its immutable frame and current-route
     * predicate; neither this adapter nor the projector remints a registration.
     * No Settings lock spans the Room read, and publication is synchronous
     * under final exact owner/store/route admission (no I/O in the callback).
     */
    internal suspend fun readQualifiedLearningSnapshots(
        receipt: LearnOwnerReceipt,
        origin: DictionaryStudyOrigin,
        expectedFrame: PracticePresentation,
        scope: QualifiedFavoriteReadScope,
        isCurrentRenderedRoute: () -> Boolean,
        publish: (QualifiedFavoriteReadSnapshot) -> Unit,
    ): Boolean = writeMutex.withLock {
        if (!receipt.settingsOwner.registered || receipt.profileId != scope.profileId ||
            receipt.settingsOwner.createdAtMs != scope.profileCreatedAtMs || origin.owner != receipt.settingsOwner
        ) return@withLock false
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return@withLock false
        fun currentFrame(): Boolean =
            settingsAttachments.current() === receipt.settingsAttachment &&
                currentLearnStoreLocked() === receipt.mountedStore &&
                settings.practicePresentation.value === expectedFrame && expectedFrame.allows(receipt.settingsOwner)
        var admitted = false
        withCurrentLearnOwnerReceiptLocked(receipt, origin) {
            admitted = currentFrame() && isCurrentRenderedRoute()
        }
        if (!admitted) return@withLock false
        val snapshot = QualifiedFavoriteStoreReader.read(receipt.mountedStore.database, scope) ?: return@withLock false
        currentCoroutineContext().ensureActive()
        var published = false
        withCurrentLearnOwnerReceiptLocked(receipt, origin) {
            if (currentFrame() && isCurrentRenderedRoute()) {
                publish(snapshot)
                published = true
            }
        }
        published
    }

    /**
     * Final read-only mounted publication gate after a scoped reader and the
     * dictionary package recheck. No Room/dictionary I/O inside the callback;
     * it cannot initiate another operation or claim the newest journal tip.
     */
    internal suspend fun withCurrentQualifiedLookupRead(
        receipt: LearnOwnerReceipt,
        origin: DictionaryStudyOrigin,
        expectedFrame: PracticePresentation,
        scope: QualifiedFavoriteReadScope,
        isCurrentRenderedRoute: () -> Boolean,
        publish: () -> Unit,
    ): Boolean = writeMutex.withLock {
        if (!receipt.settingsOwner.registered || receipt.profileId != scope.profileId ||
            receipt.settingsOwner.createdAtMs != scope.profileCreatedAtMs || origin.owner != receipt.settingsOwner
        ) return@withLock false
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return@withLock false
        var published = false
        withCurrentLearnOwnerReceiptLocked(receipt, origin) {
            if (settingsAttachments.current() === receipt.settingsAttachment &&
                currentLearnStoreLocked() === receipt.mountedStore &&
                settings.practicePresentation.value === expectedFrame && expectedFrame.allows(receipt.settingsOwner) &&
                isCurrentRenderedRoute()
            ) {
                publish()
                published = true
            }
        }
        published
    }

    suspend fun setFavorite(entryId: Long, language: Language, headword: String, preview: String, favorite: Boolean) =
        writeMutex.withLock {
            if (favorite) {
                db.favorites().upsert(FavoriteEntity(entryId, language.code, headword, preview, System.currentTimeMillis()))
                settingsRef?.clearDeletedFavoriteId(activeProfileId, entryId)
            } else {
                db.favorites().delete(entryId)
                settingsRef?.recordDeletedFavoriteId(activeProfileId, entryId)
            }
        }

    suspend fun removeFavorite(entryId: Long) = writeMutex.withLock {
        db.favorites().delete(entryId)
        settingsRef?.recordDeletedFavoriteId(activeProfileId, entryId)
    }

    /** Upserts imported favorites; returns number of records written. */
    suspend fun importFavorites(items: List<FavoriteEntity>): Int = writeMutex.withLock {
        db.withTransaction {
            items.forEach { db.favorites().upsert(it) }
        }
        items.size
    }

    /** Records a viewed entry; re-viewing moves it to the top and increments lookupCount for auto-capture. */
    suspend fun recordView(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        increment: Int = 1,
    ) = writeMutex.withLock {
        db.withTransaction {
            val existing = db.history().get(entryId)
            val count = (existing?.lookupCount ?: 0) + increment.coerceAtLeast(1)
            db.history().upsert(
                HistoryEntity(
                    entryId = entryId,
                    language.code,
                    headword,
                    preview,
                    System.currentTimeMillis(),
                    lookupCount = count,
                ),
            )
            db.history().trim()
        }
    }

    /**
     * Record one opened dictionary entry under the original physical learner
     * and exact current dictionary visit, not the ambient active database.
     * A conflicting historical numeric identity or oversized legacy history
     * is held intact; ordinary history keeps its existing 200-row policy.
     * No displayed success or automatic retry depends on this best-effort write.
     */
    internal suspend fun recordViewOwned(
        receipt: LearnOwnerReceipt,
        origin: DictionaryStudyOrigin,
        frame: PracticePresentation,
        dictionary: DictionaryRepository,
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        admit: () -> Boolean,
    ): Boolean {
        if (origin.owner != receipt.settingsOwner || entryId <= 0L ||
            language !in origin.dictionaryMode.languages || headword.isBlank()
        ) return false
        return try {
            writeMutex.withLock {
                val attachment = settingsAttachments.current()
                val settings = attachment.settings ?: return@withLock false
                val mounted = currentLearnStoreLocked() ?: return@withLock false
                fun current(): Boolean = attachment === receipt.settingsAttachment &&
                    settingsAttachments.current() === attachment &&
                    mounted === receipt.mountedStore && currentLearnStoreLocked() === mounted &&
                    receipt.profileId == mounted.profileId && dictionaryRef === dictionary &&
                    settings.practicePresentation.value === frame && frame.allows(origin.owner) && admit()
                if (!current()) return@withLock false
                settings.withCurrentDictionaryHistoryWriterOwnership(origin, frame) {
                    currentCoroutineContext().ensureActive()
                    if (!current()) return@withCurrentDictionaryHistoryWriterOwnership false
                    mounted.database.withTransaction {
                        currentCoroutineContext().ensureActive()
                        if (!current()) return@withTransaction false
                        val dao = mounted.database.history()
                        // Never turn an already-held oversized import into a silent prune.
                        if (dao.getForAdmission().size > HistoryDao.MAX_HISTORY) return@withTransaction false
                        val existing = dao.get(entryId)
                        if (existing != null && (!matchesLegacyEntrySnapshot(
                                existing.entryId, existing.lang, existing.headword, existing.preview,
                                entryId, language, headword, preview,
                            ) || existing.lookupCount <= 0)
                        ) return@withTransaction false
                        if (!current()) return@withTransaction false
                        val now = System.currentTimeMillis()
                        if (now <= 0L) return@withTransaction false
                        val count = (existing?.lookupCount?.toLong() ?: 0L) + 1L
                        val row = HistoryEntity(entryId, language.code, headword, preview, now,
                            lookupCount = count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                        dao.upsert(row)
                        dao.trim()
                        // A retired route or an unconfirmed row rolls back both writes,
                        // rather than publishing a success for a different visit.
                        check(current() && dao.get(entryId) == row && current())
                        currentCoroutineContext().ensureActive()
                        true
                    }.also { currentCoroutineContext().ensureActive() }
                } == true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unknown write outcome is not a confirmed view. Never retry it here.
            false
        }
    }

    suspend fun removeFromHistory(entryId: Long) = writeMutex.withLock { db.history().delete(entryId) }

    suspend fun clearHistory() = writeMutex.withLock { db.history().clear() }

    suspend fun reviewFlashcard(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        rating: ReviewRating,
        responseMs: Long = 3_000L,
    ) = writeMutex.withLock {
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(entryId)
        val currentFsrs = existing?.toFsrsState() ?: FsrsState()
        val fsrsRating = when (rating) {
            ReviewRating.AGAIN -> FsrsRating.AGAIN
            ReviewRating.GOOD -> FsrsRating.GOOD
            ReviewRating.EASY -> FsrsRating.EASY
        }
        val elapsedDays = existing?.lastReviewedAt?.let {
            max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
        } ?: 0.0
        val fsrsResult = FsrsScheduler.review(
            current = currentFsrs,
            rating = fsrsRating,
            elapsedDays = elapsedDays,
            nowMs = now,
            skill = LearningSkill.RECOGNITION,
            isCollocation = ' ' in headword.trim(),
            isFormPrompt = false,
        )
        val (eval, newlyLearned) = WordGameEngine.evaluateClassicFlashcard(
            existing = existing?.toSnapshot(),
            entryId = entryId,
            rating = rating,
            intervalDays = max(1, fsrsResult.intervalDays),
            nextDueMs = fsrsResult.nextReviewAtMs,
            nowMs = now,
        )
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = entryId,
                lang = language.code,
                headword = headword,
                preview = preview,
                repetitions = fsrsResult.state.reps,
                intervalDays = max(1, fsrsResult.intervalDays),
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = fsrsResult.nextReviewAtMs,
                masteryStage = eval.updated.masteryStage,
                stabilityDays = fsrsResult.state.stabilityDays,
                lapses = fsrsResult.state.lapses,
                lastReviewedAt = now,
                isKnownSkipped = false,
                difficulty = fsrsResult.state.difficulty,
                vocabState = fsrsResult.state.vocabState.code,
                recognitionReps = fsrsResult.state.recognitionReps,
                productionReps = fsrsResult.state.productionReps,
                contextReps = fsrsResult.state.contextReps,
                listeningReps = fsrsResult.state.listeningReps,
                isSuspended = existing?.isSuspended ?: 0,
                formReps = fsrsResult.state.formReps,
                collocationReps = fsrsResult.state.collocationReps,
                calibratedGuesses = fsrsResult.state.calibratedGuesses,
                overconfidentErrors = fsrsResult.state.overconfidentErrors,
            ),
        )
        recordDailyActivityLocked(
            nowMs = now,
            wordsReviewedDelta = 1,
            wordsLearnedDelta = if (newlyLearned) 1 else 0,
            xpDelta = eval.xpAwarded,
            studySecondsDelta = min(60, max(1, ((responseMs + 500L) / 1000L).toInt())),
            correctDelta = if (rating != ReviewRating.AGAIN) 1 else 0,
        )
    }

    /**
     * Grade one exact rendered classic flashcard and the corresponding daily credit
     * in one owned Room transaction. A legacy numeric ID alone never identifies the
     * current meaning, and an existing known/suspended/different row cannot be reset.
     * Unknown means the caller must retire the round, not automatically retry.
     */
    internal suspend fun reviewFlashcardOwned(
        receipt: LearnOwnerReceipt,
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        rating: ReviewRating,
        responseMs: Long,
        proof: QualifiedDictionaryEntryProof,
        expectedFavorite: FavoriteEntity?,
        expectedCard: FlashcardEntity?,
        current: () -> Boolean,
    ): EntryDetailMutationOutcome {
        val dictionary = dictionaryRef ?: return EntryDetailMutationOutcome.Denied
        if (!current() || responseMs < 0L ||
            (expectedCard != null && !isValidClassicStudySchedule(expectedCard, System.currentTimeMillis())) ||
            !admitsClassicStudyRows(expectedFavorite, expectedCard, expectedFavorite, expectedCard,
                entryId, language, headword, preview, receipt.studyMode) ||
            proof.entry.id != entryId || proof.entry.lang != language.code || proof.entry.headword != headword ||
            proof.preview != preview || proof.previewTarget != receipt.studyMode.partner || proof.partnerRelationCount <= 0
        ) return EntryDetailMutationOutcome.Denied
        var committedCard: FlashcardEntity? = null
        var committedStats: DailyStatsEntity? = null
        return try {
            if (!dictionary.isCurrentQualifiedEntry(proof) || dictionaryRef !== dictionary || !current())
                return EntryDetailMutationOutcome.Denied
            val outcome = withOwnedLearningTransaction(receipt, null, null, legacyStudyEntryId = entryId) { database ->
                if (!current() || dictionaryRef !== dictionary)
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val cards = database.flashcards()
                val actualFavorite = database.favorites().get(entryId)
                val existing = cards.get(entryId)
                if (!admitsClassicStudyRows(expectedFavorite, expectedCard, actualFavorite, existing,
                        entryId, language, headword, preview, receipt.studyMode) || !current()
                ) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val now = System.currentTimeMillis()
                if (now <= 0L || (existing != null && !isValidClassicStudySchedule(existing, now)))
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val currentFsrs = existing?.toFsrsState() ?: FsrsState()
                val fsrsRating = when (rating) {
                    ReviewRating.AGAIN -> FsrsRating.AGAIN
                    ReviewRating.GOOD -> FsrsRating.GOOD
                    ReviewRating.EASY -> FsrsRating.EASY
                }
                val elapsedDays = existing?.lastReviewedAt?.let {
                    max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
                } ?: 0.0
                val fsrsResult = FsrsScheduler.review(
                    current = currentFsrs,
                    rating = fsrsRating,
                    elapsedDays = elapsedDays,
                    nowMs = now,
                    skill = LearningSkill.RECOGNITION,
                    isCollocation = ' ' in headword.trim(),
                    isFormPrompt = false,
                )
                val interval = fsrsResult.intervalDays
                if (interval !in 0 until Int.MAX_VALUE)
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val due = Math.addExact(now, if (interval == 0) 10 * 60_000L
                    else Math.multiplyExact(interval.toLong(), FsrsScheduler.DAY_MS))
                if (due <= now || fsrsResult.nextReviewAtMs != due)
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val (eval, isCorrect) = WordGameEngine.evaluateClassicFlashcard(
                    existing = existing?.toSnapshot(),
                    entryId = entryId,
                    rating = rating,
                    intervalDays = max(1, fsrsResult.intervalDays),
                    nextDueMs = fsrsResult.nextReviewAtMs,
                    nowMs = now,
                )
                val updated = FlashcardEntity(
                    entryId = entryId,
                    lang = language.code,
                    headword = headword,
                    preview = preview,
                    repetitions = fsrsResult.state.reps,
                    intervalDays = max(1, fsrsResult.intervalDays),
                    easeFactor = existing?.easeFactor ?: 2.5,
                    nextReviewAt = fsrsResult.nextReviewAtMs,
                    masteryStage = eval.updated.masteryStage,
                    stabilityDays = fsrsResult.state.stabilityDays,
                    lapses = fsrsResult.state.lapses,
                    lastReviewedAt = now,
                    isKnownSkipped = false,
                    difficulty = fsrsResult.state.difficulty,
                    vocabState = fsrsResult.state.vocabState.code,
                    recognitionReps = fsrsResult.state.recognitionReps,
                    productionReps = fsrsResult.state.productionReps,
                    contextReps = fsrsResult.state.contextReps,
                    listeningReps = fsrsResult.state.listeningReps,
                    isSuspended = existing?.isSuspended ?: 0,
                    formReps = fsrsResult.state.formReps,
                    collocationReps = fsrsResult.state.collocationReps,
                    calibratedGuesses = fsrsResult.state.calibratedGuesses,
                    overconfidentErrors = fsrsResult.state.overconfidentErrors,
                )
                if (!isValidClassicStudySchedule(updated, now) ||
                    !eval.updated.stabilityDays.isFinite() ||
                    eval.updated.masteryStage !in 0..4 ||
                    eval.updated.repetitions !in 0 until Int.MAX_VALUE ||
                    eval.updated.lapses !in 0 until Int.MAX_VALUE ||
                    eval.xpAwarded < 0)
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val dateKey = WordGameEngine.dateKey(now)
                val stats = database.dailyStats()
                val today = stats.get(dateKey)
                if (today != null && listOf(today.wordsReviewed, today.wordsLearned, today.xpEarned,
                        today.roundsCompleted, today.studySeconds, today.correctReviews).any { it < 0 })
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val updatedStats = DailyStatsEntity(
                    dateKey = dateKey,
                    wordsReviewed = Math.addExact(today?.wordsReviewed ?: 0, 1),
                    wordsLearned = Math.addExact(today?.wordsLearned ?: 0, classicStudyLearnedDelta(eval.newlyLearned, isCorrect, existing)),
                    xpEarned = Math.addExact(today?.xpEarned ?: 0, eval.xpAwarded),
                    roundsCompleted = today?.roundsCompleted ?: 0,
                    studySeconds = Math.addExact(today?.studySeconds ?: 0,
                        ((responseMs.coerceIn(500L, 60_000L) + 500L) / 1000L).toInt().coerceIn(1, 60)),
                    correctReviews = Math.addExact(today?.correctReviews ?: 0, if (isCorrect) 1 else 0),
                )
                check(current() && dictionaryRef === dictionary)
                cards.upsert(updated)
                stats.upsert(updatedStats)
                check(cards.get(entryId) == updated && stats.get(dateKey) == updatedStats &&
                    database.favorites().get(entryId) == actualFavorite && current() && dictionaryRef === dictionary)
                committedCard = updated
                committedStats = updatedStats
                EntryDetailMutationOutcome.Committed
            } ?: EntryDetailMutationOutcome.Denied
            if (outcome != EntryDetailMutationOutcome.Committed) return outcome
            val saved = committedCard ?: return EntryDetailMutationOutcome.Unknown
            val credit = committedStats ?: return EntryDetailMutationOutcome.Unknown
            if (!current() || !dictionary.isCurrentQualifiedEntry(proof) || dictionaryRef !== dictionary)
                return EntryDetailMutationOutcome.Unknown
            val confirmed = withOwnedLearningTransaction(receipt, null, null, legacyStudyEntryId = entryId) { database ->
                current() && database.flashcards().get(entryId) == saved &&
                    database.favorites().get(entryId) == expectedFavorite &&
                    database.dailyStats().get(credit.dateKey) == credit && current() && dictionaryRef === dictionary
            } == true
            var admitted = false
            if (confirmed) withCurrentLearnOwnerReceipt(receipt) { admitted = current() && dictionaryRef === dictionary }
            if (admitted) EntryDetailMutationOutcome.Committed else EntryDetailMutationOutcome.Unknown
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EntryDetailMutationOutcome.Unknown
        }
    }

    enum class Confidence { CERTAIN, UNSURE, GUESSED }

    suspend fun recordGameReview(
        card: WordCardCandidate,
        isCorrect: Boolean,
        usedHintOrNearMiss: Boolean,
        responseMs: Long,
        wasRetriedInRound: Boolean,
        skill: LearningSkill = LearningSkill.RECOGNITION,
        explicitRatingOverride: FsrsRating? = null,
        assessment: Confidence? = null,
        countDailyActivity: Boolean = true,
    ): Pair<Int, Boolean> = writeMutex.withLock {
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(card.entryId)
        val snapshot = existing?.toSnapshot()
        val eval = WordGameEngine.evaluateAnswer(
            existing = snapshot,
            entryId = card.entryId,
            isCorrect = isCorrect,
            usedHintOrNearMiss = usedHintOrNearMiss,
            responseMs = responseMs,
            wasRetriedInRound = wasRetriedInRound,
            nowMs = now,
        )

        val currentFsrs = existing?.toFsrsState() ?: FsrsState()
        val rating = FsrsScheduler.ratingForGameOutcome(
            isCorrect = isCorrect,
            usedHintOrNearMiss = usedHintOrNearMiss,
            wasRetriedInRound = wasRetriedInRound,
            explicitOverride = explicitRatingOverride,
        )
        val elapsedDays = existing?.lastReviewedAt?.let {
            max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
        } ?: 0.0
        val confidenceLevel = when (assessment) {
            Confidence.CERTAIN -> ConfidenceLevel.CERTAIN
            Confidence.UNSURE -> ConfidenceLevel.UNSURE
            Confidence.GUESSED -> ConfidenceLevel.GUESSED
            null -> null
        }
        val fsrsResult = FsrsScheduler.review(
            current = currentFsrs,
            rating = rating,
            elapsedDays = elapsedDays,
            nowMs = now,
            skill = skill,
            isCollocation = ' ' in card.headword.trim() || !card.clozeEn.isNullOrBlank(),
            isFormPrompt = skill == LearningSkill.PRODUCTION,
            confidence = confidenceLevel,
        )

        // Keep a brand-new card "unlearned" until its first correct answer so the later
        // success still earns newly-learned credit (BUG-50 residual).
        val reviewedAt = if (existing?.lastReviewedAt == null && !isCorrect) null else now
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = card.entryId,
                lang = card.language.code,
                headword = card.headword,
                preview = card.preview,
                repetitions = fsrsResult.state.reps,
                intervalDays = max(1, fsrsResult.intervalDays),
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = fsrsResult.nextReviewAtMs,
                masteryStage = eval.updated.masteryStage,
                stabilityDays = fsrsResult.state.stabilityDays,
                lapses = fsrsResult.state.lapses,
                lastReviewedAt = reviewedAt,
                isKnownSkipped = false,
                difficulty = fsrsResult.state.difficulty,
                vocabState = fsrsResult.state.vocabState.code,
                recognitionReps = fsrsResult.state.recognitionReps,
                productionReps = fsrsResult.state.productionReps,
                contextReps = fsrsResult.state.contextReps,
                listeningReps = fsrsResult.state.listeningReps,
                isSuspended = existing?.isSuspended ?: 0,
                formReps = fsrsResult.state.formReps,
                collocationReps = fsrsResult.state.collocationReps,
                calibratedGuesses = fsrsResult.state.calibratedGuesses,
                overconfidentErrors = fsrsResult.state.overconfidentErrors,
            ),
        )

        if (countDailyActivity) {
            val activeSecs = min(60, max(1, ((responseMs + 500L) / 1000L).toInt()))
            recordDailyActivityLocked(
                nowMs = now,
                wordsReviewedDelta = 1,
                wordsLearnedDelta = if (eval.newlyLearned) 1 else 0,
                xpDelta = eval.xpAwarded,
                studySecondsDelta = activeSecs,
                correctDelta = if (isCorrect) 1 else 0,
            )
        }
        eval.xpAwarded to eval.newlyLearned
    }

    /**
     * Local reveal evidence only. It is neither analytics nor an external report.
     * The future mounted caller must freeze the exact prompt and answer before dispatch.
     */
    internal data class OwnedWordGameError(
        val sessionId: String,
        val expectedText: String,
        val actualText: String,
    )

    /** Fresh local curriculum evidence from this exact mounted snapshot, not
     * a stored legacy ID or synthetic preinsert. The transaction still checks
     * current package, row absence, tombstone and qualified lineage. */
    internal class FreshWordGamePreimage private constructor(
        val snapshot: WordGameLaunchSnapshot,
        val proof: QualifiedDictionaryEntryProof,
    ) {
        fun matches(candidate: WordCardCandidate): Boolean =
            candidate.entryId > 0 && candidate.language == snapshot.settings.owner.mode.base &&
                proof.entry.id == candidate.entryId && proof.entry.lang == candidate.language.code &&
                proof.entry.headword == candidate.headword && proof.preview == candidate.preview &&
                proof.previewTarget == snapshot.settings.owner.mode.partner && proof.partnerRelationCount > 0 &&
                candidate.headword.isNotBlank() && candidate.preview.isNotBlank() &&
                snapshot.rows.flashcards.none { it.entryId == candidate.entryId } &&
                snapshot.rows.savedFavorites?.none { it.entryId == candidate.entryId } == true

        companion object {
            fun capture(snapshot: WordGameLaunchSnapshot, candidate: WordCardCandidate,
                        proof: QualifiedDictionaryEntryProof): FreshWordGamePreimage? =
                FreshWordGamePreimage(snapshot, proof).takeIf { it.matches(candidate) }
        }
    }

    /**
     * One attempted grade of an already-admitted persisted card or a new
     * curriculum candidate with an explicit mounted absence preimage. The row preimage
     * must come from the rendered exercise or the preceding exact committed ACK,
     * and must never be reminted after denial. Candidate scalars are frozen here.
     * A null row is never authority without the exact mounted fresh preimage.
     */
    internal class OwnedWordGameGradeRequest(
        val receipt: LearnOwnerReceipt,
        val dictionaryOrigin: DictionaryStudyOrigin?,
        val expectedCard: FlashcardEntity?,
        candidate: WordCardCandidate,
        val isCorrect: Boolean,
        val usedHintOrNearMiss: Boolean,
        val responseMs: Long,
        val wasRetriedInRound: Boolean,
        val skill: LearningSkill,
        val assessment: Confidence?,
        val explicitRatingOverride: FsrsRating? = null,
        val error: OwnedWordGameError? = null,
        val lastInQueue: Boolean = false,
        val freshPreimage: FreshWordGamePreimage? = null,
    ) {
        val entryId = candidate.entryId
        val language = candidate.language
        val headword = candidate.headword
        val preview = candidate.preview
        val collocation = ' ' in headword.trim() || !candidate.clozeEn.isNullOrBlank()
        val errorCategory = "vocab:${candidate.topic ?: candidate.pos?.code ?: "general"}"
        private val retired = java.util.concurrent.atomic.AtomicBoolean(false)

        // A caller must not re-create this object after denial or uncertain ACK.
        // This process-local guard is not a durable round/exercise nonce ledger.
        fun consume(): Boolean = retired.compareAndSet(false, true)
    }

    internal sealed interface OwnedWordGameGradeOutcome {
        data object Denied : OwnedWordGameGradeOutcome
        data object Unknown : OwnedWordGameGradeOutcome
        data class Committed(
            val savedCard: FlashcardEntity,
            val xp: Int,
            val newlyLearned: Boolean,
            val independentCorrect: Boolean,
            val completedItemDay: DailyStatsEntity? = null,
            val completedDay: DailyStatsEntity? = null,
            val freshDay: DailyStatsEntity? = null,
        ) : OwnedWordGameGradeOutcome
    }

    /**
     * One exact destination visit. A pause/departure permanently retires this
     * ticket; the same visit must never reactivate after an away-and-back event.
     * The monitor only serializes event/state transitions; never held over I/O.
     */
    internal class WordGameGradeVisit(
        val receipt: LearnOwnerReceipt,
        val dictionaryOrigin: DictionaryStudyOrigin?,
        val allowsFreshCards: Boolean = false,
    ) {
        enum class State { AWAITING, ACTIVE, SAVE_UNAVAILABLE, LOCAL_ONLY, REVOKED }
        private val mutableState = MutableStateFlow(State.AWAITING)
        val state: kotlinx.coroutines.flow.StateFlow<State> get() = mutableState
        private var shown: WordGameGradeExercise? = null
        private var queued: WordGameGradeOperation? = null
        private var admittedRound: Any? = null
        private var completedRound: Any? = null

        @Synchronized
        fun advanceRound(expected: Any, next: Any): Boolean {
            if (mutableState.value != State.ACTIVE || completedRound !== expected ||
                admittedRound !== expected || next === expected || queued != null || shown != null
            ) return false
            completedRound = null
            admittedRound = next
            alreadyShownItems.clear()
            return true
        }
        private val alreadyShownItems = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<com.shohlabs.langlearn.domain.model.GameRoundItem, Boolean>(),
        )

        @Synchronized
        fun activate() {
            if (mutableState.value == State.AWAITING) mutableState.value = State.ACTIVE
        }

        @Synchronized
        fun revoke() {
            mutableState.value = State.REVOKED
            shown = null
            queued = null
            alreadyShownItems.clear()
        }

        @Synchronized
        fun show(round: Any, item: com.shohlabs.langlearn.domain.model.GameRoundItem, card: FlashcardEntity): WordGameGradeExercise? {
            if (mutableState.value != State.ACTIVE || shown != null || queued != null ||
                completedRound != null || (admittedRound != null && admittedRound !== round) || alreadyShownItems.contains(item) ||
                card.entryId != item.card.entryId || card.lang != item.card.language.code ||
                card.headword != item.card.headword || card.preview != item.card.preview ||
                card.isSuspended != 0 || card.isKnownSkipped
            ) return null
            admittedRound = round
            alreadyShownItems.add(item)
            return WordGameGradeExercise(this, round, item, card).also { shown = it }
        }

        @Synchronized
        fun showFresh(round: Any, item: com.shohlabs.langlearn.domain.model.GameRoundItem,
                      preimage: FreshWordGamePreimage): WordGameGradeExercise? {
            if (!allowsFreshCards || dictionaryOrigin != null || preimage.snapshot.receipt !== receipt ||
                preimage.snapshot.settings.owner != receipt.settingsOwner || !item.isNewWord || !preimage.matches(item.card) ||
                mutableState.value != State.ACTIVE || shown != null || queued != null || completedRound != null ||
                (admittedRound != null && admittedRound !== round) || alreadyShownItems.contains(item)) return null
            admittedRound = round
            alreadyShownItems.add(item)
            return WordGameGradeExercise(this, round, item, null, preimage).also { shown = it }
        }

        @Synchronized
        fun isShown(exercise: WordGameGradeExercise): Boolean =
            mutableState.value == State.ACTIVE && shown === exercise

        @Synchronized
        fun withShown(exercise: WordGameGradeExercise, action: () -> Unit): Boolean {
            if (!isShown(exercise)) return false
            action()
            return true
        }

        @Synchronized
        fun begin(exercise: WordGameGradeExercise, request: OwnedWordGameGradeRequest): WordGameGradeOperation? {
            if (mutableState.value != State.ACTIVE || shown !== exercise || queued != null ||
                exercise.attempted || request.receipt !== receipt || request.dictionaryOrigin != dictionaryOrigin ||
                request.expectedCard != exercise.card || request.freshPreimage !== exercise.freshPreimage ||
                request.entryId != exercise.item.card.entryId ||
                request.language != exercise.item.card.language || request.headword != exercise.item.card.headword ||
                request.preview != exercise.item.card.preview
            ) return null
            exercise.attempted = true
            return WordGameGradeOperation(exercise, request).also { queued = it }
        }

        @Synchronized
        fun admitTransaction(operation: WordGameGradeOperation): Boolean {
            if (mutableState.value != State.ACTIVE || queued !== operation || shown !== operation.exercise ||
                operation.admitted
            ) return false
            // This exact original learner's transaction has begun. Revocation
            // denies any new/queued admission, not retroactive cancellation of
            // an operation already linearized within the locked Room transaction.
            operation.admitted = true
            return true
        }

        @Synchronized
        fun recordCommitted(operation: WordGameGradeOperation, ack: OwnedWordGameGradeOutcome.Committed) {
            if (mutableState.value == State.ACTIVE && queued === operation && operation.admitted) {
                operation.ack = ack
            }
        }

        @Synchronized
        fun fail(operation: WordGameGradeOperation) {
            if (queued === operation) revoke()
        }

        /** A returned save failure retires all write authority, but not the still-mounted
         * presentation visit. Unlike lifecycle revoke, this permits explicit local-only practice.
         * A stale/foreign/already-published operation cannot open this path. */
        @Synchronized
        fun suspendWrites(operation: WordGameGradeOperation): Boolean {
            if (mutableState.value != State.ACTIVE || queued !== operation || shown !== operation.exercise) return false
            shown = null
            queued = null
            alreadyShownItems.clear()
            mutableState.value = State.SAVE_UNAVAILABLE
            return true
        }

        @Synchronized
        fun startLocalPractice(): Boolean {
            if (mutableState.value != State.SAVE_UNAVAILABLE) return false
            mutableState.value = State.LOCAL_ONLY
            return true
        }

        @Synchronized
        fun withLocalPractice(action: () -> Unit): Boolean {
            if (mutableState.value != State.SAVE_UNAVAILABLE && mutableState.value != State.LOCAL_ONLY) return false
            action()
            return true
        }

        @Synchronized
        fun canPublish(operation: WordGameGradeOperation, ack: OwnedWordGameGradeOutcome.Committed): Boolean =
            mutableState.value == State.ACTIVE && queued === operation && shown === operation.exercise &&
                operation.ack === ack && !operation.published

        @Synchronized
        fun publish(operation: WordGameGradeOperation, ack: OwnedWordGameGradeOutcome.Committed, action: () -> Unit): Boolean {
            if (!canPublish(operation, ack)) return false
            if (ack.completedDay != null) completedRound = operation.exercise.round
            operation.published = true
            queued = null
            // Synchronous UI state changes only; no I/O or lock re-entry.
            action()
            return true
        }

        @Synchronized
        fun retireShown(exercise: WordGameGradeExercise): Boolean {
            if (mutableState.value != State.ACTIVE || shown !== exercise || queued != null) return false
            shown = null
            return true
        }
    }

    internal class WordGameGradeExercise internal constructor(
        val visit: WordGameGradeVisit,
        val round: Any,
        val item: com.shohlabs.langlearn.domain.model.GameRoundItem,
        val card: FlashcardEntity?,
        val freshPreimage: FreshWordGamePreimage? = null,
    ) {
        internal var attempted = false // guarded only by the visit monitor
    }

    internal class WordGameGradeOperation internal constructor(
        val exercise: WordGameGradeExercise,
        val request: OwnedWordGameGradeRequest,
    ) {
        internal var admitted = false
        internal var ack: OwnedWordGameGradeOutcome.Committed? = null
        internal var published = false
    }

    internal suspend fun withCurrentMountedGradeExercise(
        exercise: WordGameGradeExercise,
        action: () -> Unit,
    ): Boolean = writeMutex.withLock {
        val visit = exercise.visit
        if (!visit.isShown(exercise)) return@withLock false
        var published = false
        withCurrentLearnOwnerReceiptLocked(visit.receipt, visit.dictionaryOrigin) {
            published = visit.withShown(exercise, action)
        }
        published
    }

    internal suspend fun recordMountedOwnedWordGameGrade(
        operation: WordGameGradeOperation,
    ): OwnedWordGameGradeOutcome {
        val visit = operation.exercise.visit
        val result = try {
            performOwnedWordGameGrade(operation.request, operation)
        } catch (cancelled: CancellationException) {
            visit.fail(operation)
            throw cancelled
        }
        if (result is OwnedWordGameGradeOutcome.Committed) visit.recordCommitted(operation, result)
        else visit.suspendWrites(operation)
        return result
    }

    /** Read-only admission for local exercises; never remints or publishes a grade operation. */
    internal suspend fun withCurrentMountedLocalPractice(visit: WordGameGradeVisit, action: () -> Unit): Boolean =
        writeMutex.withLock {
            var published = false
            withCurrentLearnOwnerReceiptLocked(visit.receipt, visit.dictionaryOrigin) {
                published = visit.withLocalPractice(action)
            }
            published
        }

    /**
     * Publish only the actual acknowledgement of this same still-mounted operation
     * and exact committed card. No I/O or async action in the final callback.
     */
    internal suspend fun withCurrentMountedGradeAcknowledgement(
        operation: WordGameGradeOperation,
        ack: OwnedWordGameGradeOutcome.Committed,
        action: () -> Unit,
    ): Boolean = writeMutex.withLock {
        val visit = operation.exercise.visit
        val fresh = operation.request.freshPreimage
        val dictionary = if (fresh != null) dictionaryRef ?: return@withLock false else null
        if (fresh != null && (dictionary == null || !dictionary.isCurrentQualifiedEntry(fresh.proof) ||
                dictionaryRef !== dictionary)) return@withLock false
        if (!visit.canPublish(operation, ack) ||
            !withCurrentLearnOwnerReceiptLocked(visit.receipt, visit.dictionaryOrigin) {}
        ) return@withLock false
        val observed = try {
            val database = visit.receipt.mountedStore.database
            if (ack.freshDay != null && database.dailyStats().get(ack.freshDay.dateKey) != ack.freshDay) return@withLock false
            if (fresh != null && database.favorites().get(ack.savedCard.entryId) != null) return@withLock false
            if (ack.completedItemDay != null && database.dailyStats().get(ack.completedItemDay.dateKey) != ack.completedItemDay) {
                return@withLock false
            }
            database.flashcards().get(ack.savedCard.entryId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock false
        }
        if (observed != ack.savedCard) return@withLock false
        ack.completedItemDay?.let { day ->
            try {
                visit.receipt.settingsAttachment.settings?.recordCompletedItem(
                    visit.receipt.settingsOwner, visit.dictionaryOrigin, ack.savedCard.entryId,
                    ack.independentCorrect, day.dateKey,
                ) { visit.canPublish(operation, ack) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The optional local benefit is independent of the acknowledged grade.
            }
        }
        var published = false
        withCurrentLearnOwnerReceiptLocked(visit.receipt, visit.dictionaryOrigin) {
            if (fresh == null || dictionaryRef === dictionary) published = visit.publish(operation, ack, action)
        }
        published
    }

    /**
     * Actual local card + daily + optional reveal error transaction for a persisted
     * exercise preimage. No old ambient writer, Settings mistake memory, telemetry,
     * new-card insertion, completion reward, known/appeal or network side effect.
     * This remains unmounted until the exact exercise/round lifecycle gates exist.
     */
    // Existing unmounted instrumented storage fixture only. Actual screen calls
    // recordMountedOwnedWordGameGrade with the exact visit's one-shot operation.
    @androidx.annotation.VisibleForTesting(otherwise = androidx.annotation.VisibleForTesting.PRIVATE)
    internal suspend fun recordOwnedWordGameGrade(
        request: OwnedWordGameGradeRequest,
    ): OwnedWordGameGradeOutcome = performOwnedWordGameGrade(request, null)

    private suspend fun hasNoFreshWordGameLineage(database: UserDatabase, receipt: LearnOwnerReceipt, entryId: Long): Boolean {
        val qualified = database.qualifiedFavorites()
        if (qualified.inboxCount() != 0) return false
        val registrations = qualified.registrations()
        if (registrations.size > 1) return false
        val registration = registrations.singleOrNull()
        if (registration != null && (!receipt.settingsOwner.registered || registration.profileId != receipt.profileId ||
                registration.profileCreatedAtMs != receipt.settingsOwner.createdAtMs)) return false
        val operations = qualified.allOperations()
        val states = qualified.allStates()
        return operations.size <= 4096 && states.size <= 4096 &&
            operations.none { it.entryId == entryId || registration == null || it.learnerIncarnationUuid != registration.incarnationUuid } &&
            states.none { it.entryId == entryId || registration == null || it.learnerIncarnationUuid != registration.incarnationUuid }
    }

    private suspend fun performOwnedWordGameGrade(
        request: OwnedWordGameGradeRequest,
        operation: WordGameGradeOperation?,
    ): OwnedWordGameGradeOutcome {
        if (!request.consume()) return OwnedWordGameGradeOutcome.Denied
        val proposed = request.expectedCard
        val fresh = request.freshPreimage
        if ((proposed == null) != (fresh != null) ||
            request.entryId <= 0L || request.language != request.receipt.studyMode.base ||
            request.headword.isBlank() || request.preview.isBlank() || request.responseMs < 0L ||
            (proposed != null && (proposed.entryId != request.entryId || proposed.lang != request.language.code ||
                proposed.headword != request.headword || proposed.preview != request.preview || proposed.isSuspended != 0 ||
                proposed.isKnownSkipped || proposed.vocabState == VocabState.SUSPENDED.code ||
                VocabState.entries.none { it.code == proposed.vocabState })) ||
            (request.isCorrect && request.error != null) ||
            (!request.isCorrect && (request.error == null || request.error.sessionId.isBlank() ||
                request.error.expectedText.isBlank())) ||
            (request.isCorrect && request.explicitRatingOverride == FsrsRating.AGAIN) ||
            (!request.isCorrect && request.explicitRatingOverride != null &&
                request.explicitRatingOverride != FsrsRating.AGAIN)
        ) return OwnedWordGameGradeOutcome.Denied

        return try {
            val dictionary = if (fresh != null) dictionaryRef ?: return OwnedWordGameGradeOutcome.Denied else null
            if (fresh != null && (operation == null || !operation.exercise.visit.allowsFreshCards ||
                    request.dictionaryOrigin != null || fresh.snapshot.receipt !== request.receipt ||
                    operation.exercise.freshPreimage !== fresh || !fresh.matches(operation.exercise.item.card) ||
                    dictionary == null || !dictionary.isCurrentQualifiedEntry(fresh.proof) || dictionaryRef !== dictionary))
                return OwnedWordGameGradeOutcome.Denied
            val result = withOwnedLearningTransaction<OwnedWordGameGradeOutcome>(
                request.receipt, request.dictionaryOrigin, null,
                legacyStudyEntryId = request.entryId.takeIf { fresh != null },
                requireSettledPracticeOwner = fresh != null,
            ) { database ->
                if (operation != null && !operation.exercise.visit.admitTransaction(operation))
                    return@withOwnedLearningTransaction OwnedWordGameGradeOutcome.Denied
                val cards = database.flashcards()
                val actual = cards.get(request.entryId)
                if (actual != proposed) return@withOwnedLearningTransaction OwnedWordGameGradeOutcome.Denied
                if (fresh != null && (database.favorites().get(request.entryId) != null || dictionaryRef !== dictionary ||
                        !hasNoFreshWordGameLineage(database, request.receipt, request.entryId)))
                    return@withOwnedLearningTransaction OwnedWordGameGradeOutcome.Denied
                val now = System.currentTimeMillis()
                // Pure baseline only. Never insert a seed before the actual grade and receipt.
                val existing = actual ?: FlashcardEntity(request.entryId, request.language.code, request.headword,
                    request.preview, 0, 0, 2.5, now, vocabState = VocabState.NEW.code)
                val assistedCorrect = request.isCorrect && (
                    request.usedHintOrNearMiss || request.wasRetriedInRound ||
                        request.assessment == Confidence.GUESSED ||
                        request.explicitRatingOverride == FsrsRating.HARD
                )
                val independentCorrect = request.isCorrect && !assistedCorrect
                val eval = WordGameEngine.evaluateAnswer(
                    existing = actual?.toSnapshot(),
                    entryId = existing.entryId,
                    isCorrect = request.isCorrect,
                    usedHintOrNearMiss = request.usedHintOrNearMiss || assistedCorrect,
                    responseMs = request.responseMs,
                    wasRetriedInRound = request.wasRetriedInRound,
                    nowMs = now,
                )
                val prior = actual?.toFsrsState() ?: FsrsState()
                // Legacy conversion may infer recognition from SM-2 repetitions;
                // never turn an assisted/failed event into independent skill credit.
                // Preserve every explicitly stored skill or confidence counter.
                val currentFsrs = prior.copy(
                    recognitionReps = existing.recognitionReps,
                    productionReps = existing.productionReps,
                    contextReps = existing.contextReps,
                    listeningReps = existing.listeningReps,
                    formReps = existing.formReps,
                    collocationReps = existing.collocationReps,
                    calibratedGuesses = existing.calibratedGuesses,
                    overconfidentErrors = existing.overconfidentErrors,
                    vocabState = VocabState.fromCode(existing.vocabState),
                )
                val rating = when {
                    !request.isCorrect -> FsrsRating.AGAIN
                    assistedCorrect -> FsrsRating.HARD
                    else -> FsrsScheduler.ratingForGameOutcome(
                        isCorrect = true,
                        usedHintOrNearMiss = false,
                        wasRetriedInRound = false,
                        explicitOverride = request.explicitRatingOverride,
                    )
                }
                val confidence = when (request.assessment) {
                    Confidence.CERTAIN -> ConfidenceLevel.CERTAIN
                    Confidence.UNSURE -> ConfidenceLevel.UNSURE
                    Confidence.GUESSED -> ConfidenceLevel.GUESSED
                    null -> null
                }
                val elapsedDays = existing.lastReviewedAt?.let {
                    max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
                } ?: 0.0
                val scheduled = FsrsScheduler.review(
                    current = currentFsrs,
                    rating = rating,
                    elapsedDays = elapsedDays,
                    nowMs = now,
                    skill = request.skill,
                    isCollocation = request.collocation,
                    isFormPrompt = request.skill == LearningSkill.PRODUCTION,
                    confidence = confidence,
                )
                // Hard is still a real FSRS review, but assisted/retried/guessed
                // exposure is not evidence of independent productive or other skill.
                val state = if (assistedCorrect) scheduled.state.copy(
                    vocabState = currentFsrs.vocabState,
                    recognitionReps = currentFsrs.recognitionReps,
                    productionReps = currentFsrs.productionReps,
                    contextReps = currentFsrs.contextReps,
                    listeningReps = currentFsrs.listeningReps,
                    formReps = currentFsrs.formReps,
                    collocationReps = currentFsrs.collocationReps,
                ) else scheduled.state
                val newlyLearned = independentCorrect && eval.newlyLearned
                val reviewedAt = if (existing.lastReviewedAt == null && !independentCorrect) null else now
                // copy retains the exact persisted identity and all unrelated fields.
                val updated = existing.copy(
                    repetitions = state.reps,
                    intervalDays = max(1, scheduled.intervalDays),
                    nextReviewAt = scheduled.nextReviewAtMs,
                    masteryStage = eval.updated.masteryStage,
                    stabilityDays = state.stabilityDays,
                    lapses = state.lapses,
                    lastReviewedAt = reviewedAt,
                    difficulty = state.difficulty,
                    vocabState = state.vocabState.code,
                    recognitionReps = state.recognitionReps,
                    productionReps = state.productionReps,
                    contextReps = state.contextReps,
                    listeningReps = state.listeningReps,
                    formReps = state.formReps,
                    collocationReps = state.collocationReps,
                    calibratedGuesses = state.calibratedGuesses,
                    overconfidentErrors = state.overconfidentErrors,
                )
                if (fresh != null && (dictionary == null || dictionaryRef !== dictionary ||
                        !dictionary.isCurrentQualifiedEntry(fresh.proof)))
                    return@withOwnedLearningTransaction OwnedWordGameGradeOutcome.Denied
                cards.upsert(updated)
                check(cards.get(existing.entryId) == updated)

                val stats = database.dailyStats()
                val dateKey = WordGameEngine.dateKey(now)
                val today = stats.get(dateKey) ?: DailyStatsEntity(dateKey, 0, 0, 0, 0)
                val activeSecs = max(1, ((min(60_000L, request.responseMs) + 500L) / 1000L).toInt())
                // A terminal mounted answer and its round count have one commit point.
                // Explicit Hard and guessed answers re-enter the queue.
                val item = operation?.exercise?.item
                val completesItem = item != null && request.isCorrect &&
                    request.assessment != Confidence.GUESSED && request.explicitRatingOverride != FsrsRating.HARD &&
                    item.requiredCorrectInRound > 0 && item.correctInRound == item.requiredCorrectInRound - 1
                val daily = today.copy(
                    roundsCompleted = if (completesItem && request.lastInQueue) Math.addExact(today.roundsCompleted, 1) else today.roundsCompleted,
                    wordsReviewed = Math.addExact(today.wordsReviewed, 1),
                    wordsLearned = Math.addExact(today.wordsLearned, if (newlyLearned) 1 else 0),
                    xpEarned = Math.addExact(today.xpEarned, eval.xpAwarded),
                    studySeconds = Math.addExact(today.studySeconds, activeSecs),
                    correctReviews = Math.addExact(today.correctReviews, if (independentCorrect) 1 else 0),
                )
                stats.upsert(daily)
                check(stats.get(dateKey) == daily)

                request.error?.let { error ->
                    val event = ErrorEventEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        category = request.errorCategory,
                        source = "word_game",
                        itemId = existing.entryId.toString(),
                        sessionId = error.sessionId,
                        expectedText = error.expectedText,
                        actualText = error.actualText,
                        createdAtMs = now,
                    )
                    val dao = database.errorEvents()
                    // The current error must not be discarded just because older
                    // rows carry future wall-clock timestamps. Prove the actual row
                    // without materializing the full journal. A UUID collision is
                    // not authority to replace an unrelated event.
                    check(dao.getById(event.id) == null)
                    dao.upsert(event)
                    check(dao.getById(event.id) == event)
                    dao.trimToRollingCapKeeping(event.id)
                    check(dao.getById(event.id) == event)
                }
                // A package invalidated during the grade rolls back the entire Room transaction.
                if (fresh != null) check(dictionary != null && dictionaryRef === dictionary &&
                    dictionary.isCurrentQualifiedEntry(fresh.proof))
                OwnedWordGameGradeOutcome.Committed(updated, eval.xpAwarded, newlyLearned,
                    independentCorrect, daily.takeIf { completesItem },
                    daily.takeIf { completesItem && request.lastInQueue }, daily.takeIf { fresh != null })
            } ?: OwnedWordGameGradeOutcome.Denied
            if (result is OwnedWordGameGradeOutcome.Committed && fresh != null &&
                (dictionary == null || !dictionary.isCurrentQualifiedEntry(fresh.proof) || dictionaryRef !== dictionary))
                OwnedWordGameGradeOutcome.Unknown else result
        } catch (cancelled: CancellationException) {
            // The consumed request cannot be used again; commit may be unknown.
            throw cancelled
        } catch (_: Exception) {
            // Do not report success, recreate the receipt or retry an uncertain commit.
            OwnedWordGameGradeOutcome.Unknown
        }
    }

    /**
     * Reverses the failed review recorded when an answer was revealed, after the learner appeals it
     * as correct. Does not append a second review or double-count XP/FSRS/daily activity.
     */
    suspend fun recordAppealCorrection(
        card: WordCardCandidate,
        skill: LearningSkill = LearningSkill.RECOGNITION,
    ) = writeMutex.withLock {
        val existing = db.flashcards().get(card.entryId) ?: return@withLock
        val now = System.currentTimeMillis()
        val restoredLapses = max(0, existing.lapses - 1)
        val restoredStability = max(1.0, existing.stabilityDays)
        val restoredStage = min(4, existing.masteryStage + 1)
        val nextDue = now + (restoredStability * FsrsScheduler.DAY_MS).toLong()
        db.flashcards().upsert(
            existing.copy(
                masteryStage = restoredStage,
                stabilityDays = restoredStability,
                lapses = restoredLapses,
                lastReviewedAt = now,
                nextReviewAt = nextDue,
                isKnownSkipped = false,
            ),
        )
    }

    /** Records an instant 3-second ambient review (notification or interactive widget) without opening a full round. */
    suspend fun recordAmbientReview(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        knewIt: Boolean,
        skill: LearningSkill = LearningSkill.RECOGNITION,
    ) = writeMutex.withLock {
        val canonical = canonicalizeLocked(entryId, language, headword, preview)
        val targetId = canonical.entryId
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(targetId)
        if (existing?.isSuspended == 1) return@withLock
        val currentFsrs = existing?.toFsrsState() ?: FsrsState()
        val elapsedDays = existing?.lastReviewedAt?.let {
            max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
        } ?: 0.0
        val rating = if (knewIt) FsrsRating.GOOD else FsrsRating.AGAIN
        val res = FsrsScheduler.review(
            current = currentFsrs,
            rating = rating,
            elapsedDays = elapsedDays,
            nowMs = now,
            skill = skill,
            isCollocation = ' ' in canonical.headword.trim(),
            isFormPrompt = skill == LearningSkill.PRODUCTION,
        )
        val wasKnown = existing?.isKnownSkipped == true || existing?.vocabState == VocabState.KNOWN.code
        val nextVocabState = if (wasKnown && res.state.vocabState != VocabState.KNOWN) {
            VocabState.KNOWN.code
        } else {
            res.state.vocabState.code
        }
        val nextMastery = max(
            existing?.masteryStage ?: 0,
            if (wasKnown) 4 else if (res.state.vocabState == VocabState.KNOWN) 4 else min(3, res.state.reps),
        )
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = targetId,
                lang = canonical.language.code,
                headword = canonical.headword,
                preview = canonical.preview,
                repetitions = res.state.reps,
                intervalDays = res.intervalDays,
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = res.nextReviewAtMs,
                masteryStage = nextMastery,
                stabilityDays = res.state.stabilityDays,
                lapses = res.state.lapses,
                lastReviewedAt = now,
                isKnownSkipped = existing?.isKnownSkipped ?: false,
                difficulty = res.state.difficulty,
                vocabState = nextVocabState,
                recognitionReps = res.state.recognitionReps,
                productionReps = res.state.productionReps,
                contextReps = res.state.contextReps,
                listeningReps = res.state.listeningReps,
                isSuspended = existing?.isSuspended ?: 0,
                formReps = res.state.formReps,
                collocationReps = res.state.collocationReps,
                calibratedGuesses = res.state.calibratedGuesses,
                overconfidentErrors = res.state.overconfidentErrors,
            ),
        )
        recordDailyActivityLocked(
            nowMs = now,
            wordsReviewedDelta = 1,
            xpDelta = if (knewIt) 8 else 3,
            studySecondsDelta = 3,
            correctDelta = if (knewIt) 1 else 0,
        )
    }

    suspend fun grantLearningCoins(amount: Int, kind: String, reason: String, idempotencyKey: String): Boolean =
        writeMutex.withLock {
            if (amount <= 0) return@withLock false
            if (db.coinLedger().get(idempotencyKey) != null) return@withLock false
            val dayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val earnedToday = db.coinLedger().earnedSince(dayStart)
            val dailyCap = SupabaseSyncClient.cachedConfig.dailyCoinCap
                .takeIf { it > 0 } ?: ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP
            if (kind.startsWith("earn_learning") && earnedToday >= dailyCap) {
                return@withLock false
            }
            db.coinLedger().upsert(
                CoinLedgerEntity(
                    id = idempotencyKey,
                    amount = amount,
                    kind = kind,
                    reason = reason,
                    status = "pending",
                    createdAtMs = System.currentTimeMillis(),
                    synced = 0,
                ),
            )
            true
        }

    suspend fun syncPendingCoinTransactions(installId: String): Int {
        // Zero-Currency policy: coins are retired and never synced to the backend.
        // Local Room CoinLedgerEntity remains untouched for schema stability.
        return 0
    }

    @Suppress("unused")
    private suspend fun retiredSyncPendingCoinTransactions(installId: String): Int {
        val (targetDb, pending) = writeMutex.withLock {
            db to db.coinLedger().getUnsynced()
        }
        if (pending.isEmpty()) return 0
        val batch = pending.map { tx ->
            SupabaseSyncClient.BatchCoinItem(
                idempotencyKey = tx.id,
                amount = tx.amount,
                kind = tx.kind,
                reason = tx.reason,
            )
        }
        val batchResult = SupabaseSyncClient.recordCoinTransactionsBatch(installId, batch)
        if (batchResult != null) {
            return writeMutex.withLock {
                var settled = 0
                for (tx in pending) {
                    val ok = batchResult[tx.id] ?: continue
                    targetDb.coinLedger().markSyncResult(tx.id, if (ok) "credited" else "rejected")
                    settled += 1
                }
                settled
            }
        }
        // Fallback for older backend before batch RPC is pushed
        var settled = 0
        for (tx in pending) {
            val res = SupabaseSyncClient.recordCoinTransactionDetailed(
                installId = installId,
                amount = tx.amount,
                kind = tx.kind,
                reason = tx.reason,
                idempotencyKey = tx.id,
            )
            if (!res.reachable || res.retryable) break
            writeMutex.withLock {
                targetDb.coinLedger().markSyncResult(tx.id, if (res.ok) "credited" else "rejected")
            }
            settled += 1
        }
        return settled
    }

    suspend fun spendCoins(amount: Int, kind: String, reason: String): Boolean =
        writeMutex.withLock {
            if (amount <= 0) return@withLock false
            val balance = db.coinLedger().getBalance()
            if (balance < amount) return@withLock false
            db.coinLedger().upsert(
                CoinLedgerEntity(
                    id = "spend_${java.util.UUID.randomUUID()}_${kind}",
                    amount = -amount,
                    kind = kind,
                    reason = reason,
                    status = "pending",
                    createdAtMs = System.currentTimeMillis(),
                    synced = 0,
                ),
            )
            true
        }

    suspend fun setFlashcardSuspended(entryId: Long, suspended: Boolean) = writeMutex.withLock {
        val cards = db.flashcards()
        val existing = cards.get(entryId) ?: return@withLock
        writeSuspendedState(cards, existing, suspended)
    }

    private suspend fun writeSuspendedState(cards: FlashcardsDao, existing: FlashcardEntity, suspended: Boolean) {
        val restoredState = when {
            existing.isKnownSkipped -> VocabState.KNOWN.code
            existing.stabilityDays >= 21.0 && (existing.productionReps >= 1 || existing.contextReps >= 1) -> VocabState.KNOWN.code
            existing.repetitions > 0 -> VocabState.REVIEW.code
            else -> VocabState.LEARNING.code
        }
        cards.upsert(
            existing.copy(
                isSuspended = if (suspended) 1 else 0,
                vocabState = if (suspended) VocabState.SUSPENDED.code else restoredState,
            ),
        )
    }

    suspend fun markWordKnown(card: WordCardCandidate) = writeMutex.withLock {
        markEntryKnownLocked(card.entryId, card.language, card.headword, card.preview)
    }

    suspend fun markEntryKnown(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ) = writeMutex.withLock {
        markEntryKnownLocked(entryId, language, headword, preview)
    }

    internal sealed interface EntryDetailMutationOutcome {
        data object Committed : EntryDetailMutationOutcome
        data object Denied : EntryDetailMutationOutcome
        data object Unknown : EntryDetailMutationOutcome
    }

    /** Current package proof is read-side evidence only, not a migration or cross-revision mapping. */
    private suspend fun currentLegacyEntrySource(
        receipt: LearnOwnerReceipt, origin: DictionaryStudyOrigin?, proof: QualifiedDictionaryEntryProof?,
        entryId: Long, language: Language, headword: String, preview: String,
        legacyDictionaryFavorite: Boolean = false,
    ): DictionaryRepository? {
        val dictionary = dictionaryRef ?: return null
        if (origin == null || proof == null || origin.owner != receipt.settingsOwner ||
            (!legacyDictionaryFavorite && origin.dictionaryMode != receipt.studyMode) ||
            language !in origin.dictionaryMode.languages ||
            proof.previewTarget != origin.dictionaryMode.translationTarget(language) ||
            proof.entry.id != entryId || proof.entry.lang != language.code ||
            proof.entry.headword != headword || proof.preview != preview ||
            proof.partnerRelationCount <= 0 || preview.isBlank()
        ) return null
        val current = try { dictionary.isCurrentQualifiedEntry(proof) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        return dictionary.takeIf { current && dictionaryRef === it }
    }

    private data class LegacyEntryRows(val favorite: FavoriteEntity?, val card: FlashcardEntity?)

    private suspend fun legacyEntryRows(database: UserDatabase, entryId: Long): LegacyEntryRows =
        LegacyEntryRows(database.favorites().get(entryId), database.flashcards().get(entryId))

    private suspend fun confirmLegacyEntryMutation(
        result: EntryDetailMutationOutcome, receipt: LearnOwnerReceipt, origin: DictionaryStudyOrigin,
        proof: QualifiedDictionaryEntryProof, dictionary: DictionaryRepository, entryId: Long,
        expectedRows: LegacyEntryRows?, admit: () -> Boolean,
        legacyDictionaryFavorite: Boolean = false, expectedMarker: String? = null,
    ): EntryDetailMutationOutcome {
        if (result != EntryDetailMutationOutcome.Committed) return result
        if (expectedRows == null) return EntryDetailMutationOutcome.Unknown
        val sourceCurrent = try { dictionary.isCurrentQualifiedEntry(proof) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        if (!sourceCurrent || dictionaryRef !== dictionary) return EntryDetailMutationOutcome.Unknown
        val published = try {
            writeMutex.withLock {
                val attachment = settingsAttachments.current()
                val settings = attachment.settings ?: return@withLock false
                val mounted = currentLearnStoreLocked() ?: return@withLock false
                if (attachment !== receipt.settingsAttachment || mounted !== receipt.mountedStore ||
                    mounted.profileId != receipt.profileId) return@withLock false
                settings.withCurrentWordGameWriterOwnership(
                    receipt.settingsOwner, origin, legacyEntryId = entryId,
                    legacyDictionaryFavorite = legacyDictionaryFavorite, legacyExpectedMarker = expectedMarker,
                ) {
                    legacyEntryRows(mounted.database, entryId) == expectedRows &&
                        settingsAttachments.current() === attachment && currentLearnStoreLocked() === mounted &&
                        dictionaryRef === dictionary && admit()
                } == true
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        return if (published) result else EntryDetailMutationOutcome.Unknown
    }

    /**
     * Owner-bound favorite toggle with exact Room readback verification.
     * Never mutates numeric IDs or reports success on denied/unknown commits.
     */
    internal suspend fun setFavoriteOwned(
        receipt: LearnOwnerReceipt,
        origin: DictionaryStudyOrigin?,
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        favorite: Boolean,
        proof: QualifiedDictionaryEntryProof? = null,
        admit: () -> Boolean = { false },
    ): EntryDetailMutationOutcome {
        val sourceOrigin = origin ?: return EntryDetailMutationOutcome.Denied
        val sourceProof = proof ?: return EntryDetailMutationOutcome.Denied
        val dictionary = currentLegacyEntrySource(receipt, sourceOrigin, sourceProof, entryId, language, headword, preview,
            legacyDictionaryFavorite = true) ?: return EntryDetailMutationOutcome.Denied
        var expectedRows: LegacyEntryRows? = null
        suspend fun committed(database: UserDatabase): EntryDetailMutationOutcome {
            expectedRows = legacyEntryRows(database, entryId)
            return EntryDetailMutationOutcome.Committed
        }
        val outcome = try {
            withOwnedLearningTransaction(receipt, sourceOrigin, null, legacyEntryId = entryId, legacyFavoriteRemoval = !favorite,
                legacyDictionaryFavorite = true) { database ->
                if (!admit() || dictionaryRef !== dictionary) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val dao = database.favorites()
                val existing = dao.get(entryId)
                if (!admitsLegacyEntryRows(existing, database.flashcards().get(entryId), entryId, language, headword, preview))
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                if (!admit() || dictionaryRef !== dictionary) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                if (favorite) {
                    if (existing != null) return@withOwnedLearningTransaction committed(database)
                    val entity = FavoriteEntity(
                        entryId = entryId,
                        lang = language.code,
                        headword = headword,
                        preview = preview,
                        addedAt = System.currentTimeMillis(),
                    )
                    dao.upsert(entity)
                    check(dao.get(entryId) == entity)
                } else {
                    // An absent numeric favorite is not authority to create a new deletion marker.
                    if (existing == null) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                    dao.delete(entryId)
                    check(dao.get(entryId) == null)
                }
                committed(database)
            } ?: EntryDetailMutationOutcome.Denied
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EntryDetailMutationOutcome.Unknown
        }
        var expectedMarker: String? = null
        if (outcome == EntryDetailMutationOutcome.Committed && !favorite) {
            // A deletion must retain its exact owner-bound historical marker. Never clear a
            // retained numeric tombstone and never claim that Room and Settings are atomic.
            expectedMarker = try {
                writeMutex.withLock {
                    val attachment = settingsAttachments.current()
                    val settings = attachment.settings ?: return@withLock null
                    if (attachment !== receipt.settingsAttachment || currentLearnStoreLocked() !== receipt.mountedStore)
                        return@withLock null
                    val database = receipt.mountedStore.database
                    // A new save or mismatched card at this ID may have arrived after
                    // the Room deletion; do not mark another operation's row deleted.
                    if (expectedRows == null || legacyEntryRows(database, entryId) != expectedRows)
                        return@withLock null
                    settings.recordOwnedLegacyFavoriteTombstone(receipt.settingsOwner, sourceOrigin, entryId)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (expectedMarker == null) return EntryDetailMutationOutcome.Unknown
        }
        return confirmLegacyEntryMutation(outcome, receipt, sourceOrigin, sourceProof, dictionary, entryId,
            expectedRows, admit, legacyDictionaryFavorite = true, expectedMarker = expectedMarker)
    }

    /**
     * Owner-bound queue-for-practice write that preserves any existing flashcard's
     * FSRS schedule and verifies exact Room readback before returning [EntryDetailMutationOutcome.Committed].
     */
    internal suspend fun queueWordForPracticeOwned(
        receipt: LearnOwnerReceipt,
        origin: DictionaryStudyOrigin?,
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        proof: QualifiedDictionaryEntryProof? = null,
        admit: () -> Boolean = { false },
    ): EntryDetailMutationOutcome {
        val sourceOrigin = origin ?: return EntryDetailMutationOutcome.Denied
        val sourceProof = proof ?: return EntryDetailMutationOutcome.Denied
        val dictionary = currentLegacyEntrySource(receipt, sourceOrigin, sourceProof, entryId, language, headword, preview)
            ?: return EntryDetailMutationOutcome.Denied
        var expectedRows: LegacyEntryRows? = null
        suspend fun committed(database: UserDatabase): EntryDetailMutationOutcome {
            expectedRows = legacyEntryRows(database, entryId)
            return EntryDetailMutationOutcome.Committed
        }
        val outcome = try {
            withOwnedLearningTransaction(receipt, sourceOrigin, null, legacyEntryId = entryId) { database ->
                if (!admit() || dictionaryRef !== dictionary) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val cards = database.flashcards()
                val existing = cards.get(entryId)
                if (!admitsLegacyEntryRows(database.favorites().get(entryId), existing, entryId, language, headword, preview))
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                if (!admit() || dictionaryRef !== dictionary) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                if (existing != null) {
                    // Generic Study must not silently reactivate a known or suspended card.
                    return@withOwnedLearningTransaction if (legacyCardAllowsOrdinaryQueue(existing))
                        committed(database) else EntryDetailMutationOutcome.Denied
                }
                val updated = queueCardPreservingSchedule(
                    existing = existing,
                    entryId = entryId,
                    language = language,
                    headword = headword,
                    preview = preview,
                    nowMs = System.currentTimeMillis(),
                )
                cards.upsert(updated)
                check(cards.get(entryId) == updated)
                committed(database)
            } ?: EntryDetailMutationOutcome.Denied
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EntryDetailMutationOutcome.Unknown
        }
        return confirmLegacyEntryMutation(outcome, receipt, sourceOrigin, sourceProof, dictionary, entryId, expectedRows, admit)
    }

    /**
     * Owner-bound mark-known write with exact Room readback verification.
     */
    internal suspend fun markEntryKnownOwned(
        receipt: LearnOwnerReceipt,
        origin: DictionaryStudyOrigin?,
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        proof: QualifiedDictionaryEntryProof? = null,
        admit: () -> Boolean = { false },
    ): EntryDetailMutationOutcome {
        val sourceOrigin = origin ?: return EntryDetailMutationOutcome.Denied
        val sourceProof = proof ?: return EntryDetailMutationOutcome.Denied
        val dictionary = currentLegacyEntrySource(receipt, sourceOrigin, sourceProof, entryId, language, headword, preview)
            ?: return EntryDetailMutationOutcome.Denied
        var expectedRows: LegacyEntryRows? = null
        suspend fun committed(database: UserDatabase): EntryDetailMutationOutcome {
            expectedRows = legacyEntryRows(database, entryId)
            return EntryDetailMutationOutcome.Committed
        }
        val outcome = try {
            withOwnedLearningTransaction(receipt, sourceOrigin, null, legacyEntryId = entryId) { database ->
                if (!admit() || dictionaryRef !== dictionary) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val cards = database.flashcards()
                val existing = cards.get(entryId)
                if (!admitsLegacyEntryRows(database.favorites().get(entryId), existing, entryId, language, headword, preview))
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                if (!admit() || dictionaryRef !== dictionary) return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                if (existing?.isKnownSkipped == true || existing?.vocabState == VocabState.KNOWN.code)
                    return@withOwnedLearningTransaction committed(database)
                if (existing != null && existing.isSuspended != 0)
                    return@withOwnedLearningTransaction EntryDetailMutationOutcome.Denied
                val now = System.currentTimeMillis()
                val future = now + 180L * WordGameEngine.DAY_MS
                val updated = existing?.copy(
                    lang = language.code,
                    headword = headword,
                    preview = preview,
                    repetitions = maxOf(1, existing.repetitions),
                    intervalDays = 180,
                    nextReviewAt = future,
                    masteryStage = 4,
                    stabilityDays = 180.0,
                    lastReviewedAt = now,
                    isKnownSkipped = true,
                    isSuspended = 0,
                    vocabState = VocabState.KNOWN.code,
                ) ?: FlashcardEntity(
                    entryId = entryId,
                    lang = language.code,
                    headword = headword,
                    preview = preview,
                    repetitions = 1,
                    intervalDays = 180,
                    easeFactor = 2.5,
                    nextReviewAt = future,
                    masteryStage = 4,
                    stabilityDays = 180.0,
                    lapses = 0,
                    lastReviewedAt = now,
                    isKnownSkipped = true,
                    vocabState = VocabState.KNOWN.code,
                )
                cards.upsert(updated)
                check(cards.get(entryId) == updated)
                committed(database)
            } ?: EntryDetailMutationOutcome.Denied
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EntryDetailMutationOutcome.Unknown
        }
        return confirmLegacyEntryMutation(outcome, receipt, sourceOrigin, sourceProof, dictionary, entryId, expectedRows, admit)
    }

    suspend fun queueWordForPractice(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ) = writeMutex.withLock {
        val canonical = canonicalizeLocked(entryId, language, headword, preview)
        val targetId = canonical.entryId
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(targetId)
        if (!admitsLegacyEntryRows(db.favorites().get(targetId), existing, targetId, canonical.language, canonical.headword, canonical.preview))
            return@withLock
        if (existing != null) return@withLock // exact existing schedule/state remains untouched
        val newCard = queueCardPreservingSchedule(
            existing = existing,
            entryId = targetId,
            language = canonical.language,
            headword = canonical.headword,
            preview = canonical.preview,
            nowMs = now,
        )
        db.flashcards().upsert(newCard)
    }

    suspend fun recordRoundCompleted(bonusXp: Int = 20) = writeMutex.withLock {
        recordDailyActivityLocked(
            nowMs = System.currentTimeMillis(),
            xpDelta = bonusXp,
            roundsCompletedDelta = 1,
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Weekly Challenges v1 (spec §3.3, §4, §7)
    // ---------------------------------------------------------------------------------------------

    /**
     * Records one finished ranked sprint for [weekKey]. `attempts` is incremented only while it is
     * below [MAX_RANKED_ATTEMPTS] (3); the best score/accuracy/streak/xp are always kept. The row is
     * created when absent and [WeeklyChallengeEntity.lastPlayedAtMs] is updated on every call.
     *
     * Unranked practice must not call this method (spec §3.3).
     */
    suspend fun recordWeeklyAttempt(
        weekKey: String,
        score: Int,
        accuracy: Int,
        streakDays: Int,
        weeklyXp: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): WeeklyChallengeEntity = writeMutex.withLock {
        val existing = db.weeklyChallenges().get(weekKey)
        val base = existing ?: WeeklyChallengeEntity(
            weekKey = weekKey,
            bestScore = 0,
            bestAccuracy = 0,
            attempts = 0,
            bestStreakDays = 0,
            bestWeeklyXp = 0,
            lastPlayedAtMs = nowMs,
        )
        val updated = base.copy(
            bestScore = max(base.bestScore, score),
            bestAccuracy = max(base.bestAccuracy, accuracy),
            attempts = if (base.attempts < MAX_RANKED_ATTEMPTS) base.attempts + 1 else base.attempts,
            bestStreakDays = max(base.bestStreakDays, streakDays),
            bestWeeklyXp = max(base.bestWeeklyXp, weeklyXp),
            lastPlayedAtMs = nowMs,
        )
        db.weeklyChallenges().upsert(updated)
        updated
    }

    /**
     * Claims the once-per-week XP reward of [quest] (§4). Returns `true` only on the first claim;
     * the caller is responsible for actually adding the XP via [addBonusXp]. [WeeklyQuest.HABIT]
     * also marks [WeeklyChallengeEntity.shieldGranted].
     */
    suspend fun claimWeeklyQuest(weekKey: String, quest: WeeklyQuest): Boolean = writeMutex.withLock {
        val existing = db.weeklyChallenges().get(weekKey) ?: WeeklyChallengeEntity(
            weekKey = weekKey,
            bestScore = 0,
            bestAccuracy = 0,
            attempts = 0,
            bestStreakDays = 0,
            bestWeeklyXp = 0,
            lastPlayedAtMs = 0L,
        )
        val alreadyClaimed = when (quest) {
            WeeklyQuest.SPRINT -> existing.sprintXpClaimed
            WeeklyQuest.EXPLORER -> existing.explorerXpClaimed
            WeeklyQuest.HABIT -> existing.habitXpClaimed
        }
        if (alreadyClaimed) return@withLock false
        val updated = when (quest) {
            WeeklyQuest.SPRINT -> existing.copy(sprintXpClaimed = true)
            WeeklyQuest.EXPLORER -> existing.copy(explorerXpClaimed = true)
            WeeklyQuest.HABIT -> existing.copy(habitXpClaimed = true, shieldGranted = true)
        }
        db.weeklyChallenges().upsert(updated)
        true
    }

    /** Adds quest/bonus XP to today's [DailyStatsEntity.xpEarned], preserving all other fields. */
    suspend fun addBonusXp(xp: Int, nowMs: Long = System.currentTimeMillis()) = writeMutex.withLock {
        if (xp <= 0) return@withLock
        recordDailyActivityLocked(nowMs = nowMs, xpDelta = xp)
    }

    /**
     * Imports a decoded Challenge Code v1 as a challenge friend (§6.3/§7). Ignores the anonymous
     * `senderTag == 0`; replaces the row when it is a new peer, a newer week, or an equal/higher
     * score in the same week. Returns `true` when the peer row was stored.
     */
    suspend fun importLeaderboardPeer(
        code: ChallengeCodeData,
        weekKey: String,
        weekIndex: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = writeMutex.withLock {
        if (code.senderTag == 0) return@withLock false
        val existing = db.leaderboardPeers().getAll().firstOrNull { it.senderTag == code.senderTag }
        val shouldStore = existing == null ||
            weekIndex > existing.weekIndex ||
            (weekIndex == existing.weekIndex && code.score >= existing.score)
        if (!shouldStore) return@withLock false
        db.leaderboardPeers().upsert(
            LeaderboardPeerEntity(
                senderTag = code.senderTag,
                name = code.name?.takeIf { it.isNotBlank() },
                avatarIndex = code.avatarIndex,
                weekKey = weekKey,
                weekIndex = weekIndex,
                score = code.score,
                accuracy = code.accuracy,
                streakDays = code.streakDays,
                weeklyXp = code.weeklyXp,
                platform = when (code.platform) {
                    ChallengeCodePlatform.IOS -> "ios"
                    ChallengeCodePlatform.ANDROID -> "android"
                },
                importedAtMs = nowMs,
            ),
        )
        true
    }

    suspend fun clearLeaderboardPeers() = writeMutex.withLock {
        db.leaderboardPeers().clearAll()
    }

    suspend fun applyPlacementAnswers(
        knownCards: List<WordCardCandidate>,
        focusCards: List<WordCardCandidate>,
    ) = writeMutex.withLock {
        val now = System.currentTimeMillis()
        for (card in knownCards) {
            markEntryKnownLocked(card.entryId, card.language, card.headword, card.preview)
        }
        for (card in focusCards) {
            val canonical = canonicalizeLocked(card.entryId, card.language, card.headword, card.preview)
            val targetId = canonical.entryId
            val existing = db.flashcards().get(targetId)
            val newCard = existing?.copy(
                lang = canonical.language.code,
                headword = canonical.headword,
                preview = canonical.preview,
                repetitions = 0,
                intervalDays = 0,
                nextReviewAt = now,
                masteryStage = 0,
                stabilityDays = 0.25,
                lapses = existing.lapses + 1,
                isKnownSkipped = false,
                isSuspended = 0,
                vocabState = VocabState.LEARNING.code,
            ) ?: FlashcardEntity(
                entryId = targetId,
                lang = canonical.language.code,
                headword = canonical.headword,
                preview = canonical.preview,
                repetitions = 0,
                intervalDays = 0,
                easeFactor = 2.3,
                nextReviewAt = now,
                masteryStage = 0,
                stabilityDays = 0.25,
                lapses = 1,
                lastReviewedAt = now,
                isKnownSkipped = false,
                vocabState = VocabState.LEARNING.code,
            )
            db.flashcards().upsert(newCard)
        }
    }

    suspend fun importFullBackup(
        backup: FavoritesBackup.FullBackupData,
        settings: SettingsRepository? = null,
    ): Int = writeMutex.withLock {
        val count = importIntoDbLocked(db, backup.favorites, backup.flashcards, backup.dailyLogs)
        if (settings != null) {
            backup.placement?.let { p ->
                settings.applyPlacementBackup(p.cefrLevel, p.ceilingFreq, p.baselineWords)
            }
            backup.diagnosticPlacement?.let { d ->
                settings.applyDiagnosticBackup(d)
            }
        }
        count
    }

    /**
     * Exports all local profiles (up to [LearnerProfile.MAX_PROFILES]) with their settings,
     * saved words, flashcard progress, and daily logs into a cross-platform `ProfileBackup v1` JSON string.
     */
    suspend fun exportAllProfiles(settings: SettingsRepository): String = writeMutex.withLock {
        val profileList = settings.profiles.first()
        val activeId = settings.activeProfileId.first()
        val budget = FavoritesBackup.ProfileExportBudget()
        val entries = profileList.map { profile ->
            val targetDb = databaseForProfileLocked(profile.id)
            val profileSettings = settings.getProfileSettingsBackup(profile.id)
            val tombstones = settings.getDeletedFavoriteTombstones(profile.id)
            targetDb.withTransaction {
                // Count and snapshot the same per-profile transaction. No exported rows
                // are materialized when even a compact encoding is already too large.
                fun requireBudget(row: FavoritesBackup.ProfileExportRow, count: Long) {
                    if (!budget.consume(row, count)) throw IOException("Profile backup exceeds supported limits")
                }
                requireBudget(FavoritesBackup.ProfileExportRow.FAVORITES, targetDb.favorites().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.FLASHCARDS, targetDb.flashcards().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.DAILY_LOGS, targetDb.dailyStats().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.WEEKLY_CHALLENGES, targetDb.weeklyChallenges().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.GRAMMAR_TOPIC_PROGRESS, targetDb.grammarTopicProgress().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.GRAMMAR_TEST_ATTEMPTS, targetDb.grammarTestAttempts().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.HISTORY, targetDb.history().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.CHUNK_CARDS, targetDb.chunkCards().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.READER_DOCUMENTS, targetDb.readerDocuments().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.GRADED_STORY_PROGRESS, targetDb.gradedStoryProgress().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.MEDIA_LESSON_PROGRESS, targetDb.mediaLessonProgress().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.ERROR_EVENTS, targetDb.errorEvents().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.COIN_LEDGER, targetDb.coinLedger().countForProfileExport())
                requireBudget(FavoritesBackup.ProfileExportRow.WEEKLY_HABIT, targetDb.weeklyHabit().countForProfileExport())
                FavoritesBackup.ProfileEntryBackup(
                    profile = profile,
                    settings = profileSettings,
                    favorites = targetDb.favorites().getAll(),
                    flashcards = targetDb.flashcards().getAll(),
                    dailyLogs = targetDb.dailyStats().getAll(),
                    weeklyChallenges = targetDb.weeklyChallenges().getAll(),
                    deletedFavoriteIds = tombstones.keys.sorted(),
                    grammarTopicProgress = targetDb.grammarTopicProgress().getAll(),
                    grammarTestAttempts = targetDb.grammarTestAttempts().getAll(),
                    history = targetDb.history().getAll(),
                    chunkCards = targetDb.chunkCards().getAll(),
                    readerDocuments = targetDb.readerDocuments().getAll(),
                    gradedStoryProgress = targetDb.gradedStoryProgress().getAll(),
                    mediaLessonProgress = targetDb.mediaLessonProgress().getAll(),
                    errorEvents = targetDb.errorEvents().getAll(),
                    coinLedger = targetDb.coinLedger().getAll(),
                    weeklyHabit = targetDb.weeklyHabit().getAll(),
                    deletedFavoriteTombstones = tombstones,
                )
            }
        }
        FavoritesBackup.encodeProfiles(entries, activeProfileId = activeId)
    }

    /**
     * Imports either a multi-profile `ProfileBackup v1` JSON or a legacy single-profile backup (v1/v2).
     * Returns total number of favorite + flashcard records imported across all profiles.
     */
    suspend fun importProfilesBackup(
        json: String,
        settings: SettingsRepository,
    ): Int = writeMutex.withLock {
        settings.withSavedRowsRestore { importProfilesBackupLocked(json, settings) }
    }

    class ProfileLimitException : IOException()

    private suspend fun importProfilesBackupLocked(json: String, settings: SettingsRepository): Int {
        val trimmed = json.trim()
        val isMultiFormat = trimmed.contains("\"profiles\"")
        if (!isMultiFormat) {
            val decoded = FavoritesBackup.decodeFull(json)
            val activeId = settings.activeProfileId.first()
            val targetDb = databaseForProfileLocked(activeId)
            val count = importIntoDbLocked(targetDb, decoded.favorites, decoded.flashcards, decoded.dailyLogs)
            decoded.placement?.let { p ->
                settings.applyPlacementBackup(p.cefrLevel, p.ceilingFreq, p.baselineWords)
            }
            decoded.diagnosticPlacement?.let { d ->
                settings.applyDiagnosticBackup(d)
            }
            refreshProfileStatsLocked(activeId, targetDb, settings)
            return count
        }

        val multi = FavoritesBackup.decodeProfiles(json)
        if (multi.profiles.size > settings.effectiveProfileLimit(settings.studyPlan.first())) throw ProfileLimitException()
        var totalImported = 0
        for (entry in multi.profiles) {
            val shouldMakeActive = entry.profile.id == multi.activeProfileId
            val targetProfile = settings.upsertImportedProfileDuringRestore(
                incoming = entry.profile,
                settingsBackup = entry.settings,
                makeActive = shouldMakeActive,
            ) ?: throw ProfileLimitException()
            val targetDb = databaseForProfileLocked(targetProfile.id)
            val incomingTombstones = buildMap<Long, Long> {
                entry.deletedFavoriteIds.forEach { id -> put(id, Long.MAX_VALUE) }
                putAll(entry.deletedFavoriteTombstones)
            }
            val tombstones = settings.mergeDeletedFavoriteTombstones(targetProfile.id, incomingTombstones)
            val localFavorites = targetDb.favorites().getAll()
            for (fav in localFavorites) {
                val deletedAt = tombstones[fav.entryId]
                if (deletedAt != null && deletedAt > fav.addedAt) {
                    targetDb.favorites().delete(fav.entryId)
                }
            }
            val liveFavorites = entry.favorites.filter { fav ->
                val deletedAt = tombstones[fav.entryId]
                if (deletedAt != null && deletedAt > fav.addedAt) {
                    false
                } else {
                    if (deletedAt != null) settings.clearDeletedFavoriteId(targetProfile.id, fav.entryId)
                    true
                }
            }
            totalImported += importIntoDbLocked(
                targetDb = targetDb,
                favorites = liveFavorites,
                flashcards = entry.flashcards,
                dailyLogs = entry.dailyLogs,
                weeklyRecords = entry.weeklyChallenges,
                grammarProgress = entry.grammarTopicProgress,
                grammarAttempts = entry.grammarTestAttempts,
                history = entry.history,
                chunkCards = entry.chunkCards,
                readerDocuments = entry.readerDocuments,
                gradedStoryProgress = entry.gradedStoryProgress,
                mediaLessonProgress = entry.mediaLessonProgress,
                errorEvents = entry.errorEvents,
                coinLedger = entry.coinLedger,
                weeklyHabit = entry.weeklyHabit,
            )
            refreshProfileStatsLocked(targetProfile.id, targetDb, settings)
        }
        val activeId = settings.activeProfileId.first()
        switchProfileLocked(activeId)
        return totalImported
    }

    /** Re-read both row sets from the exact currently mounted database, then
     * persist only while the original Settings owner/input snapshot still holds. */
    internal suspend fun refreshMountedProfileStats(
        expected: ProfileStatsInputs,
        expectedWitness: Any,
        lexicon: LexiconStats,
    ): Boolean = writeMutex.withLock {
        val attachment = settingsAttachments.current()
        val settings = attachment.settings ?: return@withLock false
        val mounted = currentLearnStoreLocked() ?: return@withLock false
        if (mounted.witness !== expectedWitness ||
            mounted.profileId != expected.owner.learner.profileId) return@withLock false
        val week = WeeklyChallengeEngine.weekForLocalDate(Date())
        val (cards, logs, weekly) = try {
            mounted.database.withTransaction {
                Triple(mounted.database.flashcards().getAll(), mounted.database.dailyStats().getAll(),
                    mounted.database.weeklyChallenges().get(week.key))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock false
        }
        currentCoroutineContext().ensureActive()
        if (settingsAttachments.current() !== attachment || currentLearnStoreLocked() !== mounted)
            return@withLock false
        val summary = WordGameEngine.computeSummary(
            progress = cards.map { it.toSnapshot() },
            logs = logs.map { it.toSnapshot() },
            dailyGoal = expected.dailyGoal,
            lexiconStats = lexicon,
            placementLevel = expected.placementLevel,
            placementBaselineWords = expected.placementBaselineWords,
        ) ?: return@withLock false
        val snapshot = ProfileStatsSnapshot(
            profileId = mounted.profileId,
            currentStreakDays = summary.currentStreakDays,
            longestStreakDays = summary.longestStreakDays,
            totalXp = summary.totalXp,
            masteredCount = summary.masteredCount,
            knownWordsCount = summary.estimatedKnownWords,
            todayReviewed = summary.todayReviewed,
            dailyGoal = summary.dailyGoal,
            cefrCode = summary.cefrLevel.code,
            lastActiveDateKey = logs.filter { it.wordsReviewed > 0 }.maxByOrNull { it.dateKey }?.dateKey,
            weeklyWeekKey = week.key,
            weeklyScore = weekly?.bestScore ?: 0,
            weeklyAccuracy = weekly?.bestAccuracy ?: 0,
            weeklyXp = weekly?.bestWeeklyXp ?: 0,
        )
        settings.updateMountedProfileStats(expected, snapshot)
    }

    suspend fun computeAndSaveActiveProfileStats(settings: SettingsRepository) {
        val expected = settings.profileStatsInputs.first() ?: return
        val witness = currentLearnStoreWitness() ?: return
        val lexicon = runCatching { dictionaryRef?.lexiconStats() }.getOrNull() ?: LexiconStats.FALLBACK
        refreshMountedProfileStats(expected, witness, lexicon)
    }

    private suspend fun refreshProfileStatsLocked(
        profileId: String,
        targetDb: UserDatabase,
        settings: SettingsRepository,
    ) {
        val cards = targetDb.flashcards().getAll()
        val logs = targetDb.dailyStats().getAll()
        val cfg = settings.getProfileSettingsBackup(profileId)
        val placementLvl = cfg.placementLevel?.let { code ->
            CefrLevel.entries.firstOrNull { it.code.equals(code, ignoreCase = true) || it.name.equals(code, ignoreCase = true) }
        }
        val lexicon = runCatching { dictionaryRef?.lexiconStats() }.getOrNull() ?: LexiconStats.FALLBACK
        val summary = WordGameEngine.computeSummary(
            progress = cards.map { it.toSnapshot() },
            logs = logs.map { it.toSnapshot() },
            dailyGoal = cfg.dailyGoal,
            lexiconStats = lexicon,
            placementLevel = placementLvl,
            placementBaselineWords = cfg.placementBaselineWords,
        ) ?: return // Keep previous summary; imported rows remain untouched.
        val latestDateKey = logs.filter { it.wordsReviewed > 0 }.maxByOrNull { it.dateKey }?.dateKey
        val currentWeek = WeeklyChallengeEngine.weekForLocalDate(Date())
        val weekly = targetDb.weeklyChallenges().get(currentWeek.key)
        settings.updateProfileStats(
            ProfileStatsSnapshot(
                profileId = profileId,
                currentStreakDays = summary.currentStreakDays,
                longestStreakDays = summary.longestStreakDays,
                totalXp = summary.totalXp,
                masteredCount = summary.masteredCount,
                knownWordsCount = summary.estimatedKnownWords,
                todayReviewed = summary.todayReviewed,
                dailyGoal = summary.dailyGoal,
                cefrCode = summary.cefrLevel.code,
                lastActiveDateKey = latestDateKey,
                weeklyWeekKey = currentWeek.key,
                weeklyScore = weekly?.bestScore ?: 0,
                weeklyAccuracy = weekly?.bestAccuracy ?: 0,
                weeklyXp = weekly?.bestWeeklyXp ?: 0,
            ),
        )
    }

    private suspend fun importIntoDbLocked(
        targetDb: UserDatabase,
        favorites: List<FavoriteEntity>,
        flashcards: List<FlashcardEntity>,
        dailyLogs: List<DailyStatsEntity>,
        weeklyRecords: List<WeeklyChallengeEntity> = emptyList(),
        grammarProgress: List<GrammarTopicProgressEntity> = emptyList(),
        grammarAttempts: List<GrammarTestAttemptEntity> = emptyList(),
        history: List<HistoryEntity> = emptyList(),
        chunkCards: List<ChunkCardEntity> = emptyList(),
        readerDocuments: List<ReaderDocumentEntity> = emptyList(),
        gradedStoryProgress: List<GradedStoryProgressEntity> = emptyList(),
        mediaLessonProgress: List<MediaLessonProgressEntity> = emptyList(),
        errorEvents: List<ErrorEventEntity> = emptyList(),
        coinLedger: List<CoinLedgerEntity> = emptyList(),
        weeklyHabit: List<WeeklyHabitEntity> = emptyList(),
    ): Int = targetDb.withTransaction {
        for (fav in favorites) {
            val existing = targetDb.favorites().get(fav.entryId)
            targetDb.favorites().upsert(mergeFavorites(fav, existing))
        }
        for (card in flashcards) {
            val existing = targetDb.flashcards().get(card.entryId)
            targetDb.flashcards().upsert(UserDataRepository.mergeFlashcards(card, existing))
        }
        for (log in dailyLogs) {
            val existing = targetDb.dailyStats().get(log.dateKey)
            if (existing == null) {
                targetDb.dailyStats().upsert(log)
            } else {
                targetDb.dailyStats().upsert(
                    DailyStatsEntity(
                        dateKey = log.dateKey,
                        wordsReviewed = max(existing.wordsReviewed, log.wordsReviewed),
                        wordsLearned = max(existing.wordsLearned, log.wordsLearned),
                        xpEarned = max(existing.xpEarned, log.xpEarned),
                        roundsCompleted = max(existing.roundsCompleted, log.roundsCompleted),
                        studySeconds = max(existing.studySeconds, log.studySeconds),
                        correctReviews = max(existing.correctReviews, log.correctReviews),
                    ),
                )
            }
        }
        for (record in weeklyRecords) {
            val existing = targetDb.weeklyChallenges().get(record.weekKey)
            targetDb.weeklyChallenges().upsert(mergeWeeklyRecords(record, existing))
        }
        for (g in grammarProgress) {
            val existing = targetDb.grammarTopicProgress().get(g.topicId)
            val merged = if (existing == null) g else {
                val winner = if (g.updatedAtMs >= existing.updatedAtMs) g else existing
                winner.copy(
                    lessonStageMask = g.lessonStageMask or existing.lessonStageMask,
                    bestScorePct = max(g.bestScorePct, existing.bestScorePct),
                    passed = g.passed || existing.passed,
                    testedOut = g.testedOut || existing.testedOut,
                    receptiveMastery = max(g.receptiveMastery, existing.receptiveMastery),
                    productiveMastery = max(g.productiveMastery, existing.productiveMastery),
                    stabilityDays = max(g.stabilityDays, existing.stabilityDays),
                    repetitions = max(g.repetitions, existing.repetitions),
                    lapses = max(g.lapses, existing.lapses),
                    updatedAtMs = max(g.updatedAtMs, existing.updatedAtMs),
                )
            }
            targetDb.grammarTopicProgress().upsert(merged)
        }
        for (a in grammarAttempts) {
            targetDb.grammarTestAttempts().upsert(a)
        }
        for (h in history) {
            val existing = targetDb.history().get(h.entryId)
            targetDb.history().upsert(mergeHistory(h, existing))
        }
        for (c in chunkCards) {
            val existing = targetDb.chunkCards().get(c.id)
            targetDb.chunkCards().upsert(if (existing == null) c else {
                if ((c.lastReviewEpochMs ?: 0L) >= (existing.lastReviewEpochMs ?: 0L)) c else existing
            })
        }
        for (d in readerDocuments) {
            val existing = targetDb.readerDocuments().get(d.id)
            if (existing == null || d.updatedAtMs >= existing.updatedAtMs) {
                targetDb.readerDocuments().insert(d)
            }
        }
        for (s in gradedStoryProgress) {
            val existing = targetDb.gradedStoryProgress().get(s.storyId)
            targetDb.gradedStoryProgress().upsert(
                if (existing == null) s else s.copy(
                    completed = s.completed || existing.completed,
                    comprehensionScore = max(s.comprehensionScore, existing.comprehensionScore),
                    lastReadEpochMs = max(s.lastReadEpochMs, existing.lastReadEpochMs),
                    audioDownloaded = s.audioDownloaded || existing.audioDownloaded,
                ),
            )
        }
        for (m in mediaLessonProgress) {
            val existing = targetDb.mediaLessonProgress().get(m.lessonId)
            targetDb.mediaLessonProgress().upsert(
                if (existing == null) m else if (m.updatedAtMs >= existing.updatedAtMs) m else existing,
            )
        }
        for (e in errorEvents) {
            targetDb.errorEvents().upsert(e)
        }
        for (c in coinLedger) {
            targetDb.coinLedger().upsert(c)
        }
        for (w in weeklyHabit) {
            val existing = targetDb.weeklyHabit().get(w.weekKey)
            targetDb.weeklyHabit().upsert(
                if (existing == null) w else w.copy(
                    goalDays = max(w.goalDays, existing.goalDays),
                    completedDays = max(w.completedDays, existing.completedDays),
                    pausedRestUsed = max(w.pausedRestUsed, existing.pausedRestUsed),
                ),
            )
        }
        favorites.size + flashcards.size
    }

    /**
     * Re-links stored Favorites, History, and Flashcards by `(lang, headword)` whenever the bundled
     * `dictionary.sqlite` `data_version` changes so user records survive dictionary rebuilds.
     */
    suspend fun relinkIfNeeded(
        dictionary: DictionaryRepository,
        prefs: SharedPreferences? = null,
    ): Int = writeMutex.withLock {
        val dataVersion = dictionary.info().dataVersion
        if (prefs != null && dataVersion.isNotEmpty() && prefs.getString(PREF_RELINKED_DATA_VERSION, null) == dataVersion) {
            return@withLock 0
        }
        val relinked = relinkAllLocked(
            lookupEntry = { id -> dictionary.entry(id)?.let { it.language.code to it.headword } },
            resolveId = { lang, hw, preview -> dictionary.resolveEntryId(lang, hw, preview) },
        )
        if (prefs != null && dataVersion.isNotEmpty()) {
            prefs.edit().putString(PREF_RELINKED_DATA_VERSION, dataVersion).apply()
        }
        relinked
    }

    internal suspend fun relinkAllLocked(
        lookupEntry: suspend (Long) -> Pair<String, String>?,
        resolveId: suspend (String, String, String) -> Long?,
    ): Int = db.withTransaction {
        var relinkedCount = 0

        for (fav in db.favorites().getAll()) {
            val current = lookupEntry(fav.entryId)
            if (current != null && current.first == fav.lang && current.second.equals(fav.headword, ignoreCase = true)) {
                continue
            }
            val newId = resolveId(fav.lang, fav.headword, fav.preview) ?: continue
            val targetEntry = lookupEntry(newId)
            val newHeadword = targetEntry?.second ?: fav.headword
            if (newId != fav.entryId) {
                val existingTarget = db.favorites().get(newId)
                val merged = mergeFavorites(fav.copy(entryId = newId, headword = newHeadword), existingTarget)
                db.favorites().delete(fav.entryId)
                db.favorites().upsert(merged)
                relinkedCount++
            } else if (newHeadword != fav.headword) {
                db.favorites().upsert(fav.copy(headword = newHeadword))
                relinkedCount++
            }
        }

        for (hist in db.history().getAll()) {
            val current = lookupEntry(hist.entryId)
            if (current != null && current.first == hist.lang && current.second.equals(hist.headword, ignoreCase = true)) {
                continue
            }
            val newId = resolveId(hist.lang, hist.headword, hist.preview) ?: continue
            val targetEntry = lookupEntry(newId)
            val newHeadword = targetEntry?.second ?: hist.headword
            if (newId != hist.entryId) {
                val existingTarget = db.history().get(newId)
                val merged = mergeHistory(hist.copy(entryId = newId, headword = newHeadword), existingTarget)
                db.history().delete(hist.entryId)
                db.history().upsert(merged)
                relinkedCount++
            } else if (newHeadword != hist.headword) {
                db.history().upsert(hist.copy(headword = newHeadword))
                relinkedCount++
            }
        }

        for (card in db.flashcards().getAll()) {
            val current = lookupEntry(card.entryId)
            if (current != null && current.first == card.lang && current.second.equals(card.headword, ignoreCase = true)) {
                continue
            }
            val newId = resolveId(card.lang, card.headword, card.preview) ?: continue
            val targetEntry = lookupEntry(newId)
            val newHeadword = targetEntry?.second ?: card.headword
            if (newId != card.entryId) {
                val existingTarget = db.flashcards().get(newId)
                val merged = mergeFlashcards(card.copy(entryId = newId, headword = newHeadword), existingTarget)
                db.flashcards().delete(card.entryId)
                db.flashcards().upsert(merged)
                relinkedCount++
            } else if (newHeadword != card.headword) {
                db.flashcards().upsert(card.copy(headword = newHeadword))
                relinkedCount++
            }
        }

        for (chunk in db.chunkCards().getAll()) {
            val oldId = chunk.baseEntryId ?: continue
            if (lookupEntry(oldId) != null) continue
            val resolved = resolveId(Language.TAJIK.code, chunk.phrase, chunk.translationL1)
                ?: resolveId(Language.ENGLISH.code, chunk.phrase, chunk.translationL1)
                ?: resolveId(Language.RUSSIAN.code, chunk.phrase, chunk.translationL1)
                ?: resolveId(Language.UZBEK.code, chunk.phrase, chunk.translationL1)
                ?: continue
            if (resolved != oldId) {
                db.chunkCards().upsert(chunk.copy(baseEntryId = resolved))
                relinkedCount++
            }
        }

        relinkedCount
    }

    companion object {
        private const val PREF_RELINKED_DATA_VERSION = "relinked_data_version"

        /** Ranked weekly sprint attempts per ISO week (spec §3.3); further runs are practice only. */
        const val MAX_RANKED_ATTEMPTS = 3

        internal fun mergeFavorites(incoming: FavoriteEntity, existing: FavoriteEntity?): FavoriteEntity =
            if (existing == null) incoming else existing.copy(addedAt = min(existing.addedAt, incoming.addedAt))

        internal fun mergeHistory(incoming: HistoryEntity, existing: HistoryEntity?): HistoryEntity =
            if (existing == null) incoming else existing.copy(viewedAt = max(existing.viewedAt, incoming.viewedAt))

        /** Backup import merge: keeps the higher best attempt, the max streak/xp visits and any claim. */
        internal fun mergeWeeklyRecords(
            incoming: WeeklyChallengeEntity,
            existing: WeeklyChallengeEntity?,
        ): WeeklyChallengeEntity {
            if (existing == null) return incoming
            val winner = when {
                incoming.bestScore > existing.bestScore -> incoming
                existing.bestScore > incoming.bestScore -> existing
                incoming.bestAccuracy >= existing.bestAccuracy -> incoming
                else -> existing
            }
            return winner.copy(
                bestAccuracy = max(incoming.bestAccuracy, existing.bestAccuracy),
                attempts = min(max(incoming.attempts, existing.attempts), MAX_RANKED_ATTEMPTS),
                bestStreakDays = max(incoming.bestStreakDays, existing.bestStreakDays),
                bestWeeklyXp = max(incoming.bestWeeklyXp, existing.bestWeeklyXp),
                lastPlayedAtMs = max(incoming.lastPlayedAtMs, existing.lastPlayedAtMs),
                sprintXpClaimed = incoming.sprintXpClaimed || existing.sprintXpClaimed,
                explorerXpClaimed = incoming.explorerXpClaimed || existing.explorerXpClaimed,
                habitXpClaimed = incoming.habitXpClaimed || existing.habitXpClaimed,
                shieldGranted = incoming.shieldGranted || existing.shieldGranted,
            )
        }

        internal fun mergeFlashcards(incoming: FlashcardEntity, existing: FlashcardEntity?): FlashcardEntity {
            if (existing == null) return incoming
            val incomingLast = incoming.lastReviewedAt ?: 0L
            val existingLast = existing.lastReviewedAt ?: 0L
            val winner = when {
                incomingLast > existingLast -> incoming
                existingLast > incomingLast -> existing
                incoming.masteryStage > existing.masteryStage -> incoming
                existing.masteryStage > incoming.masteryStage -> existing
                incoming.stabilityDays >= existing.stabilityDays -> incoming
                else -> existing
            }
            val maxRec = max(incoming.recognitionReps, existing.recognitionReps)
            val maxProd = max(incoming.productionReps, existing.productionReps)
            val maxCtx = max(incoming.contextReps, existing.contextReps)
            val maxLst = max(incoming.listeningReps, existing.listeningReps)
            val mergedVocabState = if (
                winner.vocabState != VocabState.SUSPENDED.code &&
                winner.stabilityDays >= 21.0 &&
                (maxProd >= 1 || maxCtx >= 1)
            ) {
                VocabState.KNOWN.code
            } else {
                winner.vocabState
            }
            return winner.copy(
                repetitions = max(incoming.repetitions, existing.repetitions),
                masteryStage = max(incoming.masteryStage, existing.masteryStage),
                lapses = max(incoming.lapses, existing.lapses),
                isKnownSkipped = incoming.isKnownSkipped || existing.isKnownSkipped,
                recognitionReps = maxRec,
                productionReps = maxProd,
                contextReps = maxCtx,
                listeningReps = maxLst,
                formReps = max(incoming.formReps, existing.formReps),
                collocationReps = max(incoming.collocationReps, existing.collocationReps),
                calibratedGuesses = max(incoming.calibratedGuesses, existing.calibratedGuesses),
                overconfidentErrors = max(incoming.overconfidentErrors, existing.overconfidentErrors),
                isSuspended = max(incoming.isSuspended, existing.isSuspended),
                vocabState = mergedVocabState,
            )
        }
    }

    private suspend fun markEntryKnownLocked(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ) {
        val canonical = canonicalizeLocked(entryId, language, headword, preview)
        val targetId = canonical.entryId
        val now = System.currentTimeMillis()
        val future = now + 180L * WordGameEngine.DAY_MS
        val existing = db.flashcards().get(targetId)
        val newCard = existing?.copy(
            lang = canonical.language.code,
            headword = canonical.headword,
            preview = canonical.preview,
            repetitions = maxOf(1, existing.repetitions),
            intervalDays = 180,
            nextReviewAt = future,
            masteryStage = 4,
            stabilityDays = 180.0,
            lastReviewedAt = now,
            isKnownSkipped = true,
            isSuspended = 0,
            vocabState = VocabState.KNOWN.code,
        ) ?: FlashcardEntity(
            entryId = targetId,
            lang = canonical.language.code,
            headword = canonical.headword,
            preview = canonical.preview,
            repetitions = 1,
            intervalDays = 180,
            easeFactor = 2.5,
            nextReviewAt = future,
            masteryStage = 4,
            stabilityDays = 180.0,
            lapses = 0,
            lastReviewedAt = now,
            isKnownSkipped = true,
            vocabState = VocabState.KNOWN.code,
        )
        db.flashcards().upsert(newCard)
    }

    private data class CanonicalCard(
        val entryId: Long,
        val language: Language,
        val headword: String,
        val preview: String,
    )

    private suspend fun canonicalizeLocked(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ): CanonicalCard {
        val dict = dictionaryRef ?: return CanonicalCard(entryId, language, headword, preview)
        val mode = runCatching { settingsRef?.studyMode?.first() }.getOrNull()
            ?: return CanonicalCard(entryId, language, headword, preview)
        val baseId = runCatching { dict.canonicalBaseEntryId(entryId, mode) }.getOrNull()
            ?: return CanonicalCard(entryId, language, headword, preview)
        if (baseId == entryId) return CanonicalCard(entryId, language, headword, preview)
        val entry = runCatching { dict.entry(baseId) }.getOrNull()
            ?: return CanonicalCard(entryId, language, headword, preview)
        val newPreview = runCatching { dict.preview(baseId, mode) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: preview
        return CanonicalCard(baseId, entry.language, entry.headword, newPreview)
    }

    /**
     * One screen visit, one original learner/store, and one successful read ticket.
     * The monitor guards only in-memory admission state: never held across I/O.
     * A departed or failed read cannot award stage bits; no exercise/test credit.
     */
    internal class GrammarLessonStageVisit(
        val receipt: LearnOwnerReceipt,
        private val topicId: String,
    ) {
        private var revoked = false
        private var loading: Any? = null
        private var loaded: Any? = null
        private var detail: com.shohlabs.langlearn.domain.model.GrammarTopicDetail? = null
        private var queued: GrammarLessonStageOperation? = null
        private var navigation: GrammarLessonNavigation? = null
        private var attemptedMask: Int = 0

        @Synchronized
        fun startRead(ticket: Any): Boolean {
            if (revoked || loaded != null) return false
            loading = ticket
            return true
        }

        @Synchronized
        fun acceptRead(ticket: Any, value: com.shohlabs.langlearn.domain.model.GrammarTopicDetail): Boolean {
            if (revoked || loading !== ticket || loaded != null || value.index.id != topicId ||
                topicId.isBlank() || value.index.unitId.isBlank() || value.index.level.isBlank() ||
                receipt.studyMode.partner != Language.ENGLISH
            ) return false
            loading = null
            loaded = ticket
            detail = value
            return true
        }

        @Synchronized
        fun begin(ticket: Any, value: com.shohlabs.langlearn.domain.model.GrammarTopicDetail,
                  step: Int): GrammarLessonStageOperation? {
            if (revoked || loaded !== ticket || detail !== value || step !in 0..3 || queued != null || navigation != null)
                return null
            val sections = when (step) {
                0 -> listOf("Discover")
                1 -> listOf("Meaning and Use")
                2 -> listOf("Form", "Spelling and Sound")
                else -> listOf("Learner Language Notes", "Common Mistakes", "Examples",
                    "Key Points", "Remediation and Review")
            }
            val bit = 1 shl step
            if (attemptedMask and bit != 0 || sections.none { value.sections[it]?.isNotBlank() == true })
                return null
            attemptedMask = attemptedMask or bit
            return GrammarLessonStageOperation(this, ticket, value.index.id,
                value.index.unitId, value.index.level, bit).also { queued = it }
        }

        @Synchronized
        fun retireStage() { queued = null; navigation = null }

        @Synchronized
        fun revoke() {
            revoked = true
            loading = null
            loaded = null
            detail = null
            queued = null
            navigation = null
        }

        @Synchronized
        internal fun admitTransaction(operation: GrammarLessonStageOperation): Boolean {
            if (revoked || queued !== operation || loaded !== operation.ticket || operation.admitted)
                return false
            // Exactly this operation may finish its already admitted transaction
            // for the original locked learner. Revocation denies every queued/new one.
            operation.admitted = true
            return true
        }

        @Synchronized
        internal fun finish(operation: GrammarLessonStageOperation) {
            if (queued === operation) queued = null
        }

        /** Freeze the exact displayed read and its real topic/exercise target. */
        @Synchronized
        fun beginNavigation(ticket: Any, value: com.shohlabs.langlearn.domain.model.GrammarTopicDetail,
                            kind: GrammarLessonNavigationKind, target: String): GrammarLessonNavigation? {
            if (revoked || loaded !== ticket || detail !== value || navigation != null || target.isBlank())
                return null
            val present = when (kind) {
                GrammarLessonNavigationKind.TOPIC -> target in value.index.prerequisites || target in value.index.recycles
                GrammarLessonNavigationKind.PRACTICE -> value.practice.count { it.id == target } == 1 &&
                    value.practice.any { it.id == target && it.topicId == topicId }
                GrammarLessonNavigationKind.TOPIC_TEST -> value.test != null &&
                    target == topicId && value.test.targetId == topicId
            }
            if (!present) return null
            queued = null
            return GrammarLessonNavigation(this, ticket, kind, target).also { navigation = it }
        }

        /**
         * Linearize this exact one-use navigation under the original owner/store
         * callback. A denied event must never pop/navigate a successor.
         */
        @Synchronized
        internal fun dispatchNavigation(action: GrammarLessonNavigation, dispatch: () -> Unit): Boolean {
            if (revoked || navigation !== action || loaded !== action.ticket) return false
            revoke()
            dispatch()
            return true
        }

        @Synchronized
        internal fun abandonNavigation(action: GrammarLessonNavigation) {
            if (navigation === action) navigation = null
        }

        @Synchronized
        internal fun withRead(ticket: Any, expectedTopic: String,
                              action: (com.shohlabs.langlearn.domain.model.GrammarTopicDetail) -> Unit): Boolean {
            val current = detail ?: return false
            if (revoked || loaded !== ticket || topicId != expectedTopic) return false
            action(current)
            return true
        }
    }

    internal enum class GrammarLessonNavigationKind { TOPIC, PRACTICE, TOPIC_TEST }

    internal class GrammarLessonNavigation internal constructor(
        internal val visit: GrammarLessonStageVisit,
        internal val ticket: Any,
        val kind: GrammarLessonNavigationKind,
        val target: String,
    )

    /** Current owner/store and route/read admission precede one synchronous dispatch. */
    internal suspend fun withCurrentGrammarLessonNavigation(
        navigation: GrammarLessonNavigation, isCurrentRenderedRoute: () -> Boolean,
        dispatch: (GrammarLessonNavigation) -> Unit,
    ): Boolean = try {
        var published = false
        withCurrentLearnOwnerReceipt(navigation.visit.receipt) {
            if (isCurrentRenderedRoute()) {
                published = navigation.visit.dispatchNavigation(navigation) { dispatch(navigation) }
            }
        }
        published
    } finally {
        navigation.visit.abandonNavigation(navigation)
    }

    internal class GrammarLessonStageOperation internal constructor(
        internal val visit: GrammarLessonStageVisit,
        internal val ticket: Any,
        internal val topicId: String,
        internal val unitId: String,
        internal val levelId: String,
        internal val stageBit: Int,
    ) {
        internal var admitted = false
    }

    internal sealed interface GrammarLessonStageOutcome {
        data object Denied : GrammarLessonStageOutcome
        data object Unknown : GrammarLessonStageOutcome
        data class Committed(val row: GrammarTopicProgressEntity) : GrammarLessonStageOutcome
    }

    /**
     * Actual stage-only transaction. Old ambient method remains separate until
     * all of its callers have an independently reviewed owner/read receipt.
     */
    internal suspend fun recordOwnedGrammarLessonStage(
        operation: GrammarLessonStageOperation,
        nowMs: Long = System.currentTimeMillis(),
    ): GrammarLessonStageOutcome {
        val visit = operation.visit
        return try {
            withOwnedWordGameTransaction<GrammarLessonStageOutcome>(visit.receipt) { database ->
                if (visit.receipt.studyMode.partner != Language.ENGLISH ||
                    operation.stageBit !in setOf(1, 2, 4, 8) || nowMs < 0L ||
                    !visit.admitTransaction(operation)
                ) return@withOwnedWordGameTransaction GrammarLessonStageOutcome.Denied
                val dao = database.grammarTopicProgress()
                val existing = dao.get(operation.topicId)
                if (existing != null && (existing.unitId != operation.unitId || existing.levelId != operation.levelId))
                    return@withOwnedWordGameTransaction GrammarLessonStageOutcome.Denied
                // Idempotent already-seen bit: no timestamp change, never reset
                // mastery, test, scheduling, practice bits or any other field.
                if (existing != null && existing.lessonStageMask and operation.stageBit != 0)
                    return@withOwnedWordGameTransaction GrammarLessonStageOutcome.Committed(existing)
                val updated = (existing ?: GrammarTopicProgressEntity(
                    topicId = operation.topicId, unitId = operation.unitId, levelId = operation.levelId,
                )).let { current ->
                    current.copy(lessonStageMask = current.lessonStageMask or operation.stageBit,
                        updatedAtMs = maxOf(current.updatedAtMs, nowMs))
                }
                dao.upsert(updated)
                check(dao.get(operation.topicId) == updated)
                GrammarLessonStageOutcome.Committed(updated)
            } ?: GrammarLessonStageOutcome.Denied
        } catch (cancelled: CancellationException) {
            // May be a lost acknowledgement; this request is permanently consumed.
            throw cancelled
        } catch (_: Exception) {
            GrammarLessonStageOutcome.Unknown
        } finally {
            visit.finish(operation)
        }
    }

    /** Read badge/progress only from the same original registered store. */
    internal suspend fun withCurrentGrammarLessonProgress(
        visit: GrammarLessonStageVisit, ticket: Any, topicId: String,
        action: (GrammarTopicProgressEntity?) -> Unit,
    ): Boolean = writeMutex.withLock {
        if (!visit.withRead(ticket, topicId) {} || !withCurrentLearnOwnerReceiptLocked(visit.receipt) {})
            return@withLock false
        val row = try {
            visit.receipt.mountedStore.database.grammarTopicProgress().get(topicId)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@withLock false }
        currentCoroutineContext().ensureActive()
        var published = false
        withCurrentLearnOwnerReceiptLocked(visit.receipt) {
            visit.withRead(ticket, topicId) { current ->
                if (row == null || (row.unitId == current.index.unitId && row.levelId == current.index.level)) {
                    action(row)
                    published = true
                }
            }
        }
        published
    }

    /** Presentation-only earned badge. Keep the unmodified stored row for the writer.
     * Same learner, topic receipt and physical witness as the opaque signal. */
    internal suspend fun withCurrentGrammarLessonBadge(
        visit: GrammarLessonStageVisit, ticket: Any, topicId: String,
        invalidation: GrammarRoadmapInvalidation,
        action: (GrammarRoadmapTopicProgress?) -> Unit,
    ): Boolean = writeMutex.withLock {
        if (invalidation.storeWitness !== visit.receipt.mountedStore.witness ||
            !visit.withRead(ticket, topicId) {} || !withCurrentLearnOwnerReceiptLocked(visit.receipt) {})
            return@withLock false
        val row = try {
            visit.receipt.mountedStore.database.grammarTopicProgress().getRoadmapProgressForTopic(topicId)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@withLock false }
        currentCoroutineContext().ensureActive()
        var published = false
        withCurrentLearnOwnerReceiptLocked(visit.receipt) {
            visit.withRead(ticket, topicId) { current ->
                if (row == null || (row.unitId == current.index.unitId && row.levelId == current.index.level)) {
                    action(row)
                    published = true
                }
            }
        }
        published
    }

    suspend fun recordGrammarLessonStage(
        topicId: String,
        unitId: String,
        levelId: String,
        stageBit: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val existing = db.grammarTopicProgress().get(topicId)
        val updated = (existing ?: GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = unitId,
            levelId = levelId,
        )).let { cur ->
            cur.copy(
                lessonStageMask = cur.lessonStageMask or stageBit,
                updatedAtMs = nowMs,
            )
        }
        db.grammarTopicProgress().upsert(updated)
    }

    /** A mounted grammar exercise owns one attempt. Never remint it for a stale route. */
    internal class OwnedGrammarExerciseAttempt(
        internal val receipt: LearnOwnerReceipt,
        internal val id: String,
    ) {
        private val active = java.util.concurrent.atomic.AtomicBoolean(true)
        private val consumed = java.util.concurrent.atomic.AtomicBoolean(false)
        internal fun isActive(): Boolean = active.get()
        internal fun revoke() { active.set(false) }
        internal fun consume(): Boolean = isActive() && consumed.compareAndSet(false, true) && isActive()
    }

    internal data class GrammarExerciseMistake(
        val itemId: String,
        val target: String,
        val expectedText: String,
        val actualText: String,
    )

    internal data class GrammarExerciseEvidence(
        val scope: String,
        val targetId: String,
        val unitId: String,
        val levelId: String,
        val practiceStage: Int,
        val correct: Int,
        val total: Int,
        val passMark: Double,
        val receptive: Double?,
        val productive: Double?,
        val freeWrite: Boolean,
        val missedTargets: List<String>,
        val mistakes: List<GrammarExerciseMistake>,
    ) {
        fun isValid(): Boolean =
            scope in setOf("practice", "unit_review", "topic", "unit", "level") &&
                targetId.isNotBlank() && unitId.isNotBlank() && levelId.isNotBlank() &&
                total >= 0 && correct in 0..total && passMark.isFinite() && passMark in 0.0..1.0 &&
                (receptive == null || receptive.isFinite() && receptive in 0.0..1.0) &&
                (productive == null || productive.isFinite() && productive in 0.0..1.0) &&
                (total != 0 || (receptive == null && productive == null)) &&
                (scope != "practice" || practiceStage in 0..3) &&
                (scope in setOf("practice", "unit_review") || total > 0)
    }

    internal sealed interface GrammarExerciseOutcome {
        data object Denied : GrammarExerciseOutcome
        data object Unknown : GrammarExerciseOutcome
        data class Committed(val attemptId: String, val passed: Boolean?) : GrammarExerciseOutcome
    }

    /**
     * Ordinary fixed lesson/test completion. A nullable modality means NO evidence;
     * it never invents a midpoint. Progress, test record, mistakes and XP all use
     * the same captured Room transaction. Do not retry an unknown acknowledgement.
     * Personalized FSRS selection/seen evidence needs a separate owned batch.
     */
    internal suspend fun recordOwnedGrammarExercise(
        attempt: OwnedGrammarExerciseAttempt,
        evidence: GrammarExerciseEvidence,
        nowMs: Long = System.currentTimeMillis(),
    ): GrammarExerciseOutcome {
        if (!attempt.consume() || !evidence.isValid() || nowMs < 0L ||
            attempt.id.isBlank() || attempt.receipt.studyMode.partner != Language.ENGLISH
        ) return GrammarExerciseOutcome.Denied
        return try {
            withOwnedWordGameTransaction<GrammarExerciseOutcome>(attempt.receipt) { database ->
                if (!attempt.isActive()) return@withOwnedWordGameTransaction GrammarExerciseOutcome.Denied
                val e = evidence
                val isTest = e.scope in setOf("topic", "unit", "level")
                val scorePct = if (e.total > 0) ((e.correct.toDouble() / e.total) * 100).roundToInt() else 0
                val passed = isTest && e.correct.toDouble() / e.total >= e.passMark
                val topicDao = database.grammarTopicProgress()
                val current = if (e.scope == "topic" || e.scope == "practice") topicDao.get(e.targetId) else null
                if (current != null && (current.unitId != e.unitId || current.levelId != e.levelId)) {
                    return@withOwnedWordGameTransaction GrammarExerciseOutcome.Denied
                }
                if (isTest && database.grammarTestAttempts().getById(attempt.id) != null) {
                    return@withOwnedWordGameTransaction GrammarExerciseOutcome.Denied
                }
                val missedJson = org.json.JSONArray(e.missedTargets.distinct()).toString()
                if (isTest) {
                    val row = GrammarTestAttemptEntity(
                        id = attempt.id, scope = e.scope, targetId = e.targetId,
                        scorePct = scorePct, correctCount = e.correct, totalCount = e.total,
                        passed = passed, missedTargetsJson = missedJson, createdAtMs = nowMs,
                    )
                    database.grammarTestAttempts().upsert(row)
                    check(database.grammarTestAttempts().getById(attempt.id) == row)
                }
                if (e.scope == "topic" || e.scope == "practice") {
                    val cur = current ?: GrammarTopicProgressEntity(
                        topicId = e.targetId, unitId = e.unitId, levelId = e.levelId,
                    )
                    val next = if (e.scope == "practice") {
                        val supportsMastery = !e.freeWrite && e.total > 0
                        cur.copy(
                            lessonStageMask = cur.lessonStageMask or (1 shl (4 + e.practiceStage)),
                            receptiveMastery = if (supportsMastery && e.receptive != null)
                                maxOf(cur.receptiveMastery, e.receptive * 0.75) else cur.receptiveMastery,
                            productiveMastery = if (supportsMastery && e.productive != null)
                                maxOf(cur.productiveMastery, e.productive * 0.75) else cur.productiveMastery,
                            updatedAtMs = maxOf(cur.updatedAtMs, nowMs),
                        )
                    } else {
                        val previous = if (cur.stabilityDays > 0.0 || cur.repetitions > 0) FsrsState(
                            stabilityDays = cur.stabilityDays, difficulty = cur.difficulty,
                            reps = cur.repetitions, lapses = cur.lapses,
                            vocabState = if (cur.passed) VocabState.REVIEW else VocabState.LEARNING,
                        ) else FsrsState()
                        val rating = if (!passed) FsrsRating.AGAIN else if (scorePct >= 95) FsrsRating.EASY else FsrsRating.GOOD
                        val elapsed = cur.lastReviewedAtMs?.let { max(0.0, (nowMs - it) / 86_400_000.0) } ?: 0.0
                        val scheduled = FsrsScheduler.review(previous, rating, elapsed, nowMs, skill = LearningSkill.PRODUCTION)
                        cur.copy(
                            bestScorePct = maxOf(cur.bestScorePct, scorePct), passed = cur.passed || passed,
                            receptiveMastery = e.receptive?.let { maxOf(cur.receptiveMastery, it) } ?: cur.receptiveMastery,
                            productiveMastery = e.productive?.let { maxOf(cur.productiveMastery, it) } ?: cur.productiveMastery,
                            stabilityDays = scheduled.state.stabilityDays, difficulty = scheduled.state.difficulty,
                            repetitions = scheduled.state.reps, lapses = scheduled.state.lapses,
                            lastReviewedAtMs = nowMs,
                            nextReviewAtMs = if (passed || cur.passed) max(nowMs + 86_400_000L, scheduled.nextReviewAtMs) else cur.nextReviewAtMs,
                            weakTargetsJson = missedJson, updatedAtMs = maxOf(cur.updatedAtMs, nowMs),
                        )
                    }
                    topicDao.upsert(next)
                    check(topicDao.get(e.targetId) == next)
                }
                val xp = when (e.scope) {
                    "practice" -> if (e.freeWrite) 10 else 12
                    "unit_review" -> 15
                    else -> if (!passed) 8 else when (e.scope) { "level" -> 60; "unit" -> 35; else -> 20 }
                }
                val dateKey = WordGameEngine.dateKey(nowMs)
                val statsDao = database.dailyStats()
                val prior = statsDao.get(dateKey) ?: DailyStatsEntity(dateKey, 0, 0, 0, 0)
                val stats = prior.copy(
                    xpEarned = Math.addExact(prior.xpEarned, xp),
                    roundsCompleted = Math.addExact(prior.roundsCompleted, 1),
                )
                statsDao.upsert(stats)
                check(statsDao.get(dateKey) == stats)
                // Error examples are local only and share the same learner and commit.
                e.mistakes.forEach { mistake ->
                    database.errorEvents().upsert(ErrorEventEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        category = "grammar:${e.scope}:${mistake.target}",
                        source = e.scope, itemId = mistake.itemId, sessionId = attempt.id,
                        expectedText = mistake.expectedText, actualText = mistake.actualText, createdAtMs = nowMs,
                    ))
                }
                if (e.mistakes.isNotEmpty()) database.errorEvents().trimToRollingCap()
                // Losing the route before this point rolls the transaction back.
                // A cancellation after commit is still unknown, never an automatic retry.
                check(attempt.isActive())
                GrammarExerciseOutcome.Committed(attempt.id, passed.takeIf { isTest })
            } ?: GrammarExerciseOutcome.Denied
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            GrammarExerciseOutcome.Unknown
        }
    }

    suspend fun recordGrammarTestAttempt(
        scope: String,
        targetId: String,
        unitId: String,
        levelId: String,
        correctCount: Int,
        totalCount: Int,
        passMark: Double,
        missedTargets: List<String>,
        receptiveRatio: Double = 0.5,
        productiveRatio: Double = 0.5,
        nowMs: Long = System.currentTimeMillis(),
    ): GrammarTestAttemptEntity = writeMutex.withLock {
        val scorePct = if (totalCount > 0) ((correctCount.toDouble() / totalCount) * 100.0).roundToInt() else 0
        val passed = totalCount > 0 && (correctCount.toDouble() / totalCount) >= passMark
        val missedJson = "[" + missedTargets.distinct().joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" } + "]"
        val attempt = GrammarTestAttemptEntity(
            id = java.util.UUID.randomUUID().toString(),
            scope = scope,
            targetId = targetId,
            scorePct = scorePct,
            correctCount = correctCount,
            totalCount = totalCount,
            passed = passed,
            missedTargetsJson = missedJson,
            createdAtMs = nowMs,
        )
        db.withTransaction {
            db.grammarTestAttempts().upsert(attempt)
            if (scope == "topic") {
                val cur = db.grammarTopicProgress().get(targetId) ?: GrammarTopicProgressEntity(
                    topicId = targetId,
                    unitId = unitId,
                    levelId = levelId,
                )
                val fsrsBefore = if (cur.stabilityDays > 0.0 || cur.repetitions > 0) {
                    FsrsState(
                        stabilityDays = cur.stabilityDays,
                        difficulty = cur.difficulty,
                        reps = cur.repetitions,
                        lapses = cur.lapses,
                        vocabState = if (cur.passed) VocabState.REVIEW else VocabState.LEARNING,
                    )
                } else {
                    FsrsState()
                }
                val rating = when {
                    !passed -> FsrsRating.AGAIN
                    scorePct >= 95 -> FsrsRating.EASY
                    else -> FsrsRating.GOOD
                }
                val elapsedDays = cur.lastReviewedAtMs?.let { max(0.0, (nowMs - it) / 86_400_000.0) } ?: 0.0
                val scheduled = FsrsScheduler.review(
                    current = fsrsBefore,
                    rating = rating,
                    elapsedDays = elapsedDays,
                    nowMs = nowMs,
                    skill = LearningSkill.PRODUCTION,
                )
                val nextReviewMs = if (passed || cur.passed) {
                    max(nowMs + 86_400_000L, scheduled.nextReviewAtMs)
                } else {
                    cur.nextReviewAtMs
                }
                db.grammarTopicProgress().upsert(
                    cur.copy(
                        bestScorePct = maxOf(cur.bestScorePct, scorePct),
                        passed = cur.passed || passed,
                        receptiveMastery = maxOf(cur.receptiveMastery, receptiveRatio),
                        productiveMastery = maxOf(cur.productiveMastery, productiveRatio),
                        stabilityDays = scheduled.state.stabilityDays,
                        difficulty = scheduled.state.difficulty,
                        repetitions = scheduled.state.reps,
                        lapses = scheduled.state.lapses,
                        lastReviewedAtMs = nowMs,
                        nextReviewAtMs = nextReviewMs,
                        weakTargetsJson = missedJson,
                        updatedAtMs = nowMs,
                    ),
                )
            }
            recordDailyActivityLocked(
                nowMs = nowMs,
                xpDelta = if (passed) {
                    if (scope == "level") 60 else if (scope == "unit") 35 else 20
                } else {
                    8
                },
                roundsCompletedDelta = 1,
            )
        }
        attempt
    }

    suspend fun recordGrammarPracticeCompletion(
        topicId: String,
        unitId: String,
        levelId: String,
        stageIndex: Int,
        correctCount: Int,
        totalCount: Int,
        receptiveRatio: Double,
        productiveRatio: Double,
        isFreeWrite: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            val cur = db.grammarTopicProgress().get(topicId) ?: GrammarTopicProgressEntity(
                topicId = topicId,
                unitId = unitId,
                levelId = levelId,
            )
            val practiceBit = 1 shl (4 + stageIndex.coerceIn(0, 3))
            val capReceptive = if (!isFreeWrite && totalCount > 0) {
                maxOf(cur.receptiveMastery, (receptiveRatio * 0.75).coerceIn(0.0, 0.75))
            } else {
                cur.receptiveMastery
            }
            val capProductive = if (!isFreeWrite && totalCount > 0) {
                maxOf(cur.productiveMastery, (productiveRatio * 0.75).coerceIn(0.0, 0.75))
            } else {
                cur.productiveMastery
            }
            // Practice builds stage completion and bounded receptive/productive evidence; only topic tests pass a topic.
            db.grammarTopicProgress().upsert(
                cur.copy(
                    lessonStageMask = cur.lessonStageMask or practiceBit,
                    receptiveMastery = capReceptive,
                    productiveMastery = capProductive,
                    updatedAtMs = nowMs,
                ),
            )
            recordDailyActivityLocked(
                nowMs = nowMs,
                xpDelta = if (isFreeWrite) 10 else 12,
                roundsCompletedDelta = 1,
            )
        }
    }

    suspend fun recordGrammarUnitReviewCompletion(
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        recordDailyActivityLocked(
            nowMs = nowMs,
            xpDelta = 15,
            roundsCompletedDelta = 1,
        )
    }

    suspend fun scheduleGrammarTopicForFsrsSupport(
        topicId: String,
        unitId: String,
        levelId: String,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val cur = db.grammarTopicProgress().get(topicId) ?: GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = unitId,
            levelId = levelId,
        )
        val nextDue = if (cur.nextReviewAtMs in 1..nowMs) cur.nextReviewAtMs else nowMs + 86_400_000L
        db.grammarTopicProgress().upsert(
            cur.copy(
                nextReviewAtMs = nextDue,
                updatedAtMs = nowMs,
            ),
        )
    }

    suspend fun recordGrammarErrorEvent(
        category: String,
        source: String,
        itemId: String,
        sessionId: String,
        expectedText: String,
        actualText: String,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            db.errorEvents().upsert(
                ErrorEventEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    category = category,
                    source = source,
                    itemId = itemId,
                    sessionId = sessionId,
                    expectedText = expectedText,
                    actualText = actualText,
                    createdAtMs = nowMs,
                ),
            )
            db.errorEvents().trimToRollingCap()
        }
    }

    suspend fun recordGrammarFsrsReview(
        topicId: String,
        unitId: String,
        levelId: String,
        rating: FsrsRating,
        receptiveCorrectRatio: Double,
        productiveCorrectRatio: Double,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val cur = db.grammarTopicProgress().get(topicId) ?: GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = unitId,
            levelId = levelId,
            passed = false,
        )
        val state = FsrsState(
            stabilityDays = cur.stabilityDays,
            difficulty = cur.difficulty,
            reps = cur.repetitions,
            lapses = cur.lapses,
            vocabState = VocabState.REVIEW,
        )
        val elapsedDays = cur.lastReviewedAtMs?.let { max(0.0, (nowMs - it) / 86_400_000.0) } ?: 0.0
        val scheduled = FsrsScheduler.review(
            current = state,
            rating = rating,
            elapsedDays = elapsedDays,
            nowMs = nowMs,
            skill = LearningSkill.PRODUCTION,
        )
        db.withTransaction {
            db.grammarTopicProgress().upsert(
                cur.copy(
                    receptiveMastery = (cur.receptiveMastery * 0.5 + receptiveCorrectRatio * 0.5).coerceIn(0.0, 1.0),
                    productiveMastery = (cur.productiveMastery * 0.5 + productiveCorrectRatio * 0.5).coerceIn(0.0, 1.0),
                    stabilityDays = scheduled.state.stabilityDays,
                    difficulty = scheduled.state.difficulty,
                    repetitions = scheduled.state.reps,
                    lapses = scheduled.state.lapses,
                    lastReviewedAtMs = nowMs,
                    nextReviewAtMs = scheduled.nextReviewAtMs,
                    updatedAtMs = nowMs,
                ),
            )
            recordDailyActivityLocked(
                nowMs = nowMs,
                xpDelta = 15,
                roundsCompletedDelta = 1,
            )
        }
    }

    suspend fun recordErrorEvent(
        category: String,
        source: String,
        itemId: String,
        sessionId: String,
        expectedText: String = "",
        actualText: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            db.errorEvents().upsert(
                ErrorEventEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    category = category,
                    source = source,
                    itemId = itemId,
                    sessionId = sessionId,
                    expectedText = expectedText,
                    actualText = actualText,
                    createdAtMs = nowMs,
                ),
            )
            db.errorEvents().trimToRollingCap()
        }
    }

    suspend fun recordConfidenceCalibration(
        entryId: Long,
        wasCorrect: Boolean,
        confidence: Confidence,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val existing = db.flashcards().get(entryId) ?: return@withLock
        val updated = when {
            wasCorrect && confidence == Confidence.GUESSED -> {
                val halvedInterval = max(1, (existing.intervalDays + 1) / 2)
                existing.copy(
                    calibratedGuesses = existing.calibratedGuesses + 1,
                    intervalDays = halvedInterval,
                    stabilityDays = min(existing.stabilityDays, halvedInterval.toDouble()),
                    nextReviewAt = nowMs + halvedInterval * FsrsScheduler.DAY_MS,
                )
            }
            !wasCorrect && confidence == Confidence.CERTAIN -> existing.copy(
                overconfidentErrors = existing.overconfidentErrors + 1,
            )
            !wasCorrect && confidence == Confidence.GUESSED -> existing.copy(
                calibratedGuesses = existing.calibratedGuesses + 1,
            )
            else -> existing
        }
        if (updated != existing) {
            db.flashcards().upsert(updated)
        }
    }

    suspend fun enqueueDiagnosticFocusWords(
        cards: List<WordCardCandidate>,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        if (cards.isEmpty()) return@withLock
        db.withTransaction {
            for (card in cards) {
                if (db.flashcards().get(card.entryId) != null) continue
                db.flashcards().upsert(
                    FlashcardEntity(
                        entryId = card.entryId,
                        lang = card.language.code,
                        headword = card.headword,
                        preview = card.preview,
                        repetitions = 0,
                        intervalDays = 1,
                        easeFactor = 2.5,
                        nextReviewAt = nowMs,
                        masteryStage = 0,
                        stabilityDays = 0.0,
                        lapses = 0,
                        lastReviewedAt = null,
                        isKnownSkipped = false,
                        difficulty = 5.0,
                        vocabState = VocabState.LEARNING.code,
                    ),
                )
            }
        }
    }

    suspend fun markGrammarTopicsTestedOut(
        topics: List<Triple<String, String, String>>,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            for ((topicId, unitId, levelId) in topics) {
                val cur = db.grammarTopicProgress().get(topicId)
                if (cur?.passed == true) continue
                db.grammarTopicProgress().upsert(
                    (cur ?: GrammarTopicProgressEntity(topicId = topicId, unitId = unitId, levelId = levelId)).copy(
                        testedOut = true,
                        passed = true,
                        bestScorePct = maxOf(cur?.bestScorePct ?: 0, 85),
                        stabilityDays = maxOf(cur?.stabilityDays ?: 0.0, 14.0),
                        nextReviewAtMs = nowMs + 14L * 86_400_000L,
                        updatedAtMs = nowMs,
                    ),
                )
            }
        }
    }

    private suspend fun recordDailyActivityLocked(
        nowMs: Long,
        wordsReviewedDelta: Int = 0,
        wordsLearnedDelta: Int = 0,
        xpDelta: Int = 0,
        roundsCompletedDelta: Int = 0,
        studySecondsDelta: Int = 0,
        correctDelta: Int = 0,
    ) {
        val dateKey = WordGameEngine.dateKey(nowMs)
        val today = db.dailyStats().get(dateKey)
        db.dailyStats().upsert(
            DailyStatsEntity(
                dateKey = dateKey,
                wordsReviewed = (today?.wordsReviewed ?: 0) + wordsReviewedDelta,
                wordsLearned = (today?.wordsLearned ?: 0) + wordsLearnedDelta,
                xpEarned = (today?.xpEarned ?: 0) + xpDelta,
                roundsCompleted = (today?.roundsCompleted ?: 0) + roundsCompletedDelta,
                studySeconds = (today?.studySeconds ?: 0) + studySecondsDelta,
                correctReviews = (today?.correctReviews ?: 0) + correctDelta,
            ),
        )
    }
}

fun FlashcardEntity.toFsrsState(): FsrsState {
    if (stabilityDays > 0.0 || recognitionReps > 0 || productionReps > 0 || contextReps > 0) {
        return FsrsState(
            stabilityDays = stabilityDays,
            difficulty = difficulty,
            reps = repetitions,
            lapses = lapses,
            vocabState = VocabState.fromCode(vocabState),
            recognitionReps = recognitionReps,
            productionReps = productionReps,
            contextReps = contextReps,
            listeningReps = listeningReps,
            formReps = formReps,
            collocationReps = collocationReps,
            calibratedGuesses = calibratedGuesses,
            overconfidentErrors = overconfidentErrors,
        )
    }
    return FsrsScheduler.fromLegacySm2(repetitions, intervalDays, easeFactor, lapses, stabilityDays)
}

fun FlashcardEntity.toSnapshot() = WordProgressSnapshot(
    entryId = entryId,
    masteryStage = masteryStage,
    stabilityDays = stabilityDays,
    repetitions = repetitions,
    lapses = lapses,
    lastReviewedAtMs = lastReviewedAt,
    nextReviewAtMs = nextReviewAt,
    isKnownSkipped = isKnownSkipped,
    isSuspended = isSuspended != 0,
    vocabState = vocabState,
)

fun DailyStatsEntity.toSnapshot() = DailyStudySnapshot(
    dateKey = dateKey,
    wordsReviewed = wordsReviewed,
    wordsLearned = wordsLearned,
    xpEarned = xpEarned,
    roundsCompleted = roundsCompleted,
    studySeconds = studySeconds,
    correctReviews = correctReviews,
)
