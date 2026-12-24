package com.shohlabs.langlearn.ui.detail

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.admitsLegacyEntryRows
import com.shohlabs.langlearn.data.user.legacyCardAllowsOrdinaryQueue
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.queueCardPreservingSchedule
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.VocabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryDetailSaveBoundaryTest {

    private val settingsIdentity = Any()

    private fun owner(
        profileId: String = "default",
        epoch: String = "incarnation-1",
        mode: DictionaryMode = DictionaryMode.TJ_EN,
        studyEpoch: String = "study-1",
        kind: ProfileKind = ProfileKind.ADULT,
        createdAtMs: Long = 1_000L,
        registered: Boolean = true,
    ) = PracticeOwnership(
        learner = SavedRowsOrigin(profileId, epoch),
        mode = mode,
        studyModeEpoch = studyEpoch,
        kind = kind,
        createdAtMs = createdAtMs,
        registered = registered,
        settingsIdentity = settingsIdentity,
    )

    private fun capture(
        entryId: Long = 42L,
        ownerValue: PracticeOwnership = owner(),
        mode: DictionaryMode = DictionaryMode.TJ_EN,
        routeGeneration: Long = 1L,
        dictionaryOrigin: DictionaryStudyOrigin? = DictionaryStudyOrigin(ownerValue, ownerValue.mode, "dict-1"),
    ) = EntryDetailActionCapture(
        entryId = entryId,
        profileId = ownerValue.learner.profileId,
        storeIncarnation = ownerValue.learner.epoch,
        mode = mode,
        routeGeneration = routeGeneration,
        owner = ownerValue,
        dictionaryOrigin = dictionaryOrigin,
    )

    @Test
    fun actionCaptureMatchesOnlyExactIdentityAndRejectsStaleStoreOrMode() {
        val base = capture()
        assertTrue(base.matches(capture()))
        assertFalse(base.matches(null))
        assertFalse(base.matches(capture(entryId = 99L)))
        assertFalse(base.matches(capture(mode = DictionaryMode.TJ_RU)))
        assertFalse(base.matches(capture(routeGeneration = 2L)))
        assertFalse(base.matches(capture(ownerValue = owner(profileId = "other"))))
        assertFalse(base.matches(capture(ownerValue = owner(epoch = "incarnation-2"))))
        assertFalse(base.matches(capture(ownerValue = owner(mode = DictionaryMode.TJ_RU))))
        assertFalse(base.matches(capture(ownerValue = owner(studyEpoch = "study-2"))))
        assertFalse(base.matches(capture(ownerValue = owner(kind = ProfileKind.CHILD))))
        assertFalse(base.matches(capture(ownerValue = owner(createdAtMs = 2_000L))))
        assertFalse(base.matches(capture(ownerValue = owner(registered = false))))
        assertFalse(base.matches(capture(dictionaryOrigin = null)))
    }

    @Test
    fun sameProfileIdReplacementAbaIsRejectedByEpochAndGeneration() {
        val initialA = capture(ownerValue = owner(profileId = "default", epoch = "epoch-a1"), routeGeneration = 1L)
        // Profile A -> B -> A with the same profileId but a new store incarnation and generation.
        val replacedA = capture(ownerValue = owner(profileId = "default", epoch = "epoch-a2"), routeGeneration = 3L)
        assertFalse(initialA.matches(replacedA))

        val feedback = reduceEntryDetailSaveOutcome(
            captured = initialA,
            current = replacedA,
            outcome = UserDataRepository.EntryDetailMutationOutcome.Committed,
            targetIsFavorite = true,
            action = EntryDetailSaveAction.QUEUE_PRACTICE,
            allowLearnNavigation = true,
            eventId = 10L,
        )
        assertEquals(EntryDetailSaveStatus.FAILED, feedback.status)
        assertFalse(feedback.isFavoriteCommitted)
        assertFalse(feedback.navigateToLearnAllowed)
        assertEquals("entry_save_stale", feedback.messageKey)
    }

    @Test
    fun failedAndUnknownAckBlockSavedStateAndLearnNavigation() {
        val captured = capture()

        val deniedFeedback = reduceEntryDetailSaveOutcome(
            captured = captured,
            current = captured,
            outcome = UserDataRepository.EntryDetailMutationOutcome.Denied,
            targetIsFavorite = true,
            action = EntryDetailSaveAction.QUEUE_PRACTICE,
            allowLearnNavigation = true,
            eventId = 1L,
        )
        assertEquals(EntryDetailSaveStatus.FAILED, deniedFeedback.status)
        assertFalse(deniedFeedback.isFavoriteCommitted)
        assertFalse(deniedFeedback.navigateToLearnAllowed)
        assertEquals("entry_save_failed", deniedFeedback.messageKey)

        val unknownFeedback = reduceEntryDetailSaveOutcome(
            captured = captured,
            current = captured,
            outcome = UserDataRepository.EntryDetailMutationOutcome.Unknown,
            targetIsFavorite = true,
            action = EntryDetailSaveAction.FAVORITE,
            allowLearnNavigation = true,
            eventId = 2L,
        )
        assertEquals(EntryDetailSaveStatus.UNKNOWN, unknownFeedback.status)
        assertFalse(unknownFeedback.isFavoriteCommitted)
        assertFalse(unknownFeedback.navigateToLearnAllowed)
        assertEquals("entry_save_unconfirmed", unknownFeedback.messageKey)
    }

    @Test
    fun staleCommittedAckNeverTurnsGreenOrAuthorizesNavigation() {
        val captured = capture(routeGeneration = 5L)
        val movedRoute = capture(routeGeneration = 6L)

        val feedback = reduceEntryDetailSaveOutcome(
            captured = captured,
            current = movedRoute,
            outcome = UserDataRepository.EntryDetailMutationOutcome.Committed,
            targetIsFavorite = true,
            action = EntryDetailSaveAction.QUEUE_PRACTICE,
            allowLearnNavigation = true,
            eventId = 7L,
        )
        assertEquals(EntryDetailSaveStatus.FAILED, feedback.status)
        assertFalse(feedback.isFavoriteCommitted)
        assertFalse(feedback.navigateToLearnAllowed)
        assertEquals("entry_save_stale", feedback.messageKey)
    }

    @Test
    fun committedMatchingAckAllowsFavoriteOrQueueNavigationOnlyWhenPermitted() {
        val captured = capture()

        val favoriteCommitted = reduceEntryDetailSaveOutcome(
            captured = captured,
            current = captured,
            outcome = UserDataRepository.EntryDetailMutationOutcome.Committed,
            targetIsFavorite = true,
            action = EntryDetailSaveAction.FAVORITE,
            allowLearnNavigation = false,
            eventId = 11L,
        )
        assertEquals(EntryDetailSaveStatus.SAVED, favoriteCommitted.status)
        assertTrue(favoriteCommitted.isFavoriteCommitted)
        assertFalse(favoriteCommitted.navigateToLearnAllowed)
        assertNull(favoriteCommitted.messageKey)

        val queueCommitted = reduceEntryDetailSaveOutcome(
            captured = captured,
            current = captured,
            outcome = UserDataRepository.EntryDetailMutationOutcome.Committed,
            targetIsFavorite = false,
            action = EntryDetailSaveAction.QUEUE_PRACTICE,
            allowLearnNavigation = true,
            eventId = 12L,
        )
        assertEquals(EntryDetailSaveStatus.SAVED, queueCommitted.status)
        assertFalse(queueCommitted.isFavoriteCommitted)
        assertTrue(queueCommitted.navigateToLearnAllowed)
        assertNull(queueCommitted.messageKey)
    }

    @Test
    fun requeueingExistingCardPreservesFsrsScheduleAndSkillCounters() {
        val existing = FlashcardEntity(
            entryId = 42L,
            lang = "tg",
            headword = "китоб",
            preview = "book",
            repetitions = 6,
            intervalDays = 28,
            easeFactor = 2.6,
            nextReviewAt = 9_999_999L,
            masteryStage = 3,
            stabilityDays = 31.5,
            lapses = 1,
            lastReviewedAt = 5_555_555L,
            isKnownSkipped = false,
            difficulty = 4.2,
            vocabState = VocabState.REVIEW.code,
            recognitionReps = 4,
            productionReps = 2,
            contextReps = 1,
            listeningReps = 3,
            isSuspended = 0,
            formReps = 2,
            collocationReps = 1,
            calibratedGuesses = 1,
            overconfidentErrors = 0,
        )

        val updated = queueCardPreservingSchedule(
            existing = existing,
            entryId = 42L,
            language = Language.TAJIK,
            headword = "китоб",
            preview = "book",
            nowMs = 8_000_000L,
        )
        assertEquals(existing, updated)
        assertEquals("book", updated.preview)
        assertEquals(existing.repetitions, updated.repetitions)
        assertEquals(existing.intervalDays, updated.intervalDays)
        assertEquals(existing.easeFactor, updated.easeFactor, 0.0)
        assertEquals(existing.nextReviewAt, updated.nextReviewAt)
        assertEquals(existing.masteryStage, updated.masteryStage)
        assertEquals(existing.stabilityDays, updated.stabilityDays, 0.0)
        assertEquals(existing.lapses, updated.lapses)
        assertEquals(existing.lastReviewedAt, updated.lastReviewedAt)
        assertEquals(existing.difficulty, updated.difficulty, 0.0)
        assertEquals(existing.vocabState, updated.vocabState)
        assertEquals(existing.recognitionReps, updated.recognitionReps)
        assertEquals(existing.productionReps, updated.productionReps)
        assertEquals(existing.contextReps, updated.contextReps)
        assertEquals(existing.listeningReps, updated.listeningReps)
        assertEquals(existing.formReps, updated.formReps)
        assertEquals(existing.collocationReps, updated.collocationReps)
        assertEquals(existing.calibratedGuesses, updated.calibratedGuesses)
        assertEquals(existing.overconfidentErrors, updated.overconfidentErrors)
    }

    @Test
    fun ordinaryQueuePreservesKnownAndSuspendedCardAndDeniesReactivation() {
        val knownCard = FlashcardEntity(
            entryId = 7L,
            lang = "tg",
            headword = "об",
            preview = "water",
            repetitions = 5,
            intervalDays = 180,
            easeFactor = 2.5,
            nextReviewAt = 9_999_999L,
            masteryStage = 4,
            stabilityDays = 24.0,
            lapses = 0,
            lastReviewedAt = 4_444_444L,
            isKnownSkipped = true,
            isSuspended = 1,
            vocabState = VocabState.KNOWN.code,
            productionReps = 3,
        )

        val updated = queueCardPreservingSchedule(
            existing = knownCard,
            entryId = 7L,
            language = Language.TAJIK,
            headword = "об",
            preview = "water",
            nowMs = 8_000_000L,
        )
        assertEquals(knownCard, updated)
        assertTrue(updated.isKnownSkipped)
        assertEquals(1, updated.isSuspended)
        assertEquals(VocabState.KNOWN.code, updated.vocabState)
        assertFalse(legacyCardAllowsOrdinaryQueue(updated))
        assertEquals(5, updated.repetitions)
        assertEquals(24.0, updated.stabilityDays, 0.0)
        assertEquals(3, updated.productionReps)
        assertEquals(9_999_999L, updated.nextReviewAt)
        assertEquals(4_444_444L, updated.lastReviewedAt)
    }

    @Test
    fun deniesReusedNumericIdentityAcrossBothLegacyTables() {
        val favorite = FavoriteEntity(42L, "tg", "китоб", "book", 10L)
        val card = FlashcardEntity(42L, "tg", "китоб", "book", 6, 28, 2.6, 9_999L)
        assertTrue(admitsLegacyEntryRows(favorite, card, 42L, Language.TAJIK, "китоб", "book"))
        assertTrue(admitsLegacyEntryRows(null, null, 43L, Language.TAJIK, "об", "water"))
        assertTrue(legacyCardAllowsOrdinaryQueue(card))
        for ((lang, headword, preview) in listOf(
            Triple(Language.ENGLISH, "book", "китоб"),
            Triple(Language.TAJIK, "об", "book"),
            Triple(Language.TAJIK, "китоб", "book, volume"),
        )) {
            assertFalse(admitsLegacyEntryRows(favorite, null, 42L, lang, headword, preview))
            assertFalse(admitsLegacyEntryRows(null, card, 42L, lang, headword, preview))
            assertFalse(admitsLegacyEntryRows(favorite, card, 42L, lang, headword, preview))
        }
        assertFalse(admitsLegacyEntryRows(favorite, card, 43L, Language.TAJIK, "китоб", "book"))
        assertFalse(admitsLegacyEntryRows(null, null, 43L, Language.TAJIK, "об", ""))
        assertFalse(admitsLegacyEntryRows(favorite.copy(preview = "other sense"), card, 42L, Language.TAJIK, "китоб", "book"))
        assertFalse(admitsLegacyEntryRows(favorite, card.copy(headword = "other word"), 42L, Language.TAJIK, "китоб", "book"))
        assertFalse(legacyCardAllowsOrdinaryQueue(card.copy(isKnownSkipped = true)))
        assertFalse(legacyCardAllowsOrdinaryQueue(card.copy(isSuspended = 1)))
        assertFalse(legacyCardAllowsOrdinaryQueue(card.copy(vocabState = VocabState.KNOWN.code)))
        assertFalse(legacyCardAllowsOrdinaryQueue(card.copy(vocabState = VocabState.SUSPENDED.code)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun queueHelperRefusesDifferentPreviewAtReusedIdRatherThanRewritingSchedule() {
        val card = FlashcardEntity(42L, "tg", "китоб", "book", 6, 28, 2.6, 9_999L)
        queueCardPreservingSchedule(card, 42L, Language.TAJIK, "китоб", "book, volume", 10_000L)
    }

    private class MemoryStore : DataStore<Preferences> {
        private val values = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data = values
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(values.value).also { values.value = it } }
    }

    @Test
    fun defaultLocalLearnerCanSaveAcrossDictionaryModeButNotBypassStudyOrQualifiedGate() = runBlocking {
        val settings = SettingsRepository(MemoryStore())
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertFalse(origin.owner.registered)
        assertFalse(origin.dictionaryMode == origin.owner.mode)
        assertEquals("admitted", settings.withCurrentWordGameWriterOwnership(
            origin.owner, origin, legacyEntryId = 42L, legacyDictionaryFavorite = true,
        ) { "admitted" })
        assertNull(settings.withCurrentWordGameWriterOwnership(origin.owner, origin, qualifiedFavoriteEntryId = 42L) {
            "not permitted"
        })
        assertNull(settings.withCurrentWordGameWriterOwnership(origin.owner, origin, legacyEntryId = 42L) {
            "not permitted"
        })
        settings.setMode(origin.owner.mode)
        val current = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals("admitted", settings.withCurrentWordGameWriterOwnership(current.owner, current, legacyEntryId = 42L) {
            "admitted"
        })
        assertNull(settings.withCurrentWordGameWriterOwnership(origin.owner, origin, legacyEntryId = 42L,
            legacyDictionaryFavorite = true) { "stale" })
    }

    @Test
    fun staleDictionaryOriginCannotPublishSuccessAfterModeAwayAndBack() = runBlocking {
        val settings = SettingsRepository(MemoryStore())
        val original = requireNotNull(settings.dictionaryStudyOrigin.first())
        var publications = 0
        assertTrue(settings.withCurrentDictionaryStudyOrigin(original) { publications++ })
        val alternateMode = if (original.dictionaryMode == DictionaryMode.TJ_EN) {
            DictionaryMode.TJ_RU
        } else DictionaryMode.TJ_EN
        settings.setMode(alternateMode)
        settings.setMode(original.dictionaryMode)
        val current = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(original.owner, current.owner)
        assertEquals(original.dictionaryMode, current.dictionaryMode)
        assertFalse(original.dictionaryModeEpoch == current.dictionaryModeEpoch)
        // General learner ownership is insufficient for this dictionary publication.
        assertTrue(settings.withCurrentGeneralLearningOwnership(original.owner) {})
        assertFalse(settings.withCurrentDictionaryStudyOrigin(original) { publications++ })
        assertEquals(1, publications)
        assertTrue(settings.withCurrentDictionaryStudyOrigin(current) { publications++ })
        assertEquals(2, publications)
    }

    @Test
    fun ownedLegacyDeletionMarkerAllowsOnlyExactReadbackAndNeverClearsMarker() = runBlocking {
        val settings = SettingsRepository(MemoryStore())
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        val marker = requireNotNull(settings.recordOwnedLegacyFavoriteTombstone(origin.owner, origin, 42L))
        assertTrue(marker.startsWith("42:"))
        assertNull(settings.withCurrentWordGameWriterOwnership(origin.owner, origin, legacyEntryId = 42L,
            legacyDictionaryFavorite = true) { "unsafe recreation" })
        assertEquals("readback", settings.withCurrentWordGameWriterOwnership(
            origin.owner, origin, legacyEntryId = 42L, legacyDictionaryFavorite = true, legacyExpectedMarker = marker,
        ) { "readback" })
        requireNotNull(settings.recordOwnedLegacyFavoriteTombstone(origin.owner, origin, 43L))
        assertNull(settings.withCurrentWordGameWriterOwnership(
            origin.owner, origin, legacyEntryId = 42L, legacyDictionaryFavorite = true, legacyExpectedMarker = marker,
        ) { "stale marker" })
        assertTrue(settings.getDeletedFavoriteIds(origin.owner.learner.profileId).containsAll(listOf(42L, 43L)))
    }

    @Test
    fun queueingNewCardCreatesUnreviewedLearningCard() {
        val created = queueCardPreservingSchedule(
            existing = null,
            entryId = 55L,
            language = Language.TAJIK,
            headword = "салом",
            preview = "hello",
            nowMs = 1_234_567L,
        )
        assertEquals(55L, created.entryId)
        assertEquals(0, created.repetitions)
        assertEquals(0, created.intervalDays)
        assertEquals(1_234_567L, created.nextReviewAt)
        assertNull(created.lastReviewedAt)
        assertFalse(created.isKnownSkipped)
        assertEquals(0, created.isSuspended)
        assertEquals(VocabState.LEARNING.code, created.vocabState)
    }
}
