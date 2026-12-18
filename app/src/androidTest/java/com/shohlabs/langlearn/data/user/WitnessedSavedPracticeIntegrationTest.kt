package com.shohlabs.langlearn.data.user

import android.content.ContextWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WitnessedDictionary
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ReviewRating
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WitnessedSavedPracticeIntegrationTest {
    @Test
    fun witnessedDetailThroughFreshSaveCanonicalDeckAndBothRoomGradeWrites() =
        runBlocking<Unit>(Dispatchers.IO) {
            assumeTrue(
                "Run only on a separate, clean disposable installation",
                InstrumentationRegistry.getArguments().getString("zabonoDisposableCore05") == "yes",
            )
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val root = Files.createTempDirectory(context.cacheDir.toPath(), "core05-native-").toFile()
            val staging = File(root, "no-backup")
            val wrapped = object : ContextWrapper(context) {
                override fun getNoBackupFilesDir(): File = staging
            }
            val storeJob = SupervisorJob()
            var witnessToClose: WitnessedDictionary? = null
            var roomToClose: UserDatabase? = null
            try {
                val witness = checkNotNull(WitnessedDictionary.open(wrapped, ASSET_SHA, ASSET_BYTES)) {
                    "Pinned asset failed native staging or read-only open"
                }.also { witnessToClose = it }
                assertTrue(witness.database.isReadOnly)
                assertEquals(File(staging, "core05-dictionary-witness-v1/dictionary.sqlite").canonicalFile,
                    File(witness.database.path).canonicalFile)
                val dictionary = witness.repository(wrapped)
                val db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
                    .build().also { roomToClose = it }
                val settings = SettingsRepository(PreferenceDataStoreFactory.create(
                    scope = CoroutineScope(storeJob + Dispatchers.IO),
                    produceFile = { File(root, "core05.preferences_pb") },
                ))
                val users = UserDataRepository(db).apply { attachSettings(settings) }
                val mode = DictionaryMode.TJ_EN
                settings.setStudyMode(mode)

                val sourceId = exactId(witness, "water", Language.ENGLISH, mode)
                val targetId = exactId(witness, "об", Language.TAJIK, mode)
                assertNotEquals(sourceId, targetId)
                val origin = checkNotNull(users.captureWitnessedFavoriteOrigin(settings))
                val detail = checkNotNull(dictionary.witnessedDetailForSaving(sourceId, mode))
                assertEquals(sourceId, detail.detail.entry.id)
                assertEquals("water", detail.detail.entry.headword)
                assertEquals("dictionary-entry:v1:$ASSET_SHA:$sourceId", detail.sourceReceipt)

                val favorites = db.favorites()
                val cards = db.flashcards()
                suspend fun deck() = checkNotNull(users.inspectWitnessedSavedPracticeDeck(dictionary, settings, mode))

                val legacyFavorite = FavoriteEntity(sourceId, "en", "water", "legacy preview", 27L)
                favorites.upsert(legacyFavorite)
                assertFalse(users.insertFreshWitnessedFavorite(origin, detail, "об"))
                assertEquals(legacyFavorite, favorites.get(sourceId))
                assertTrue(deck().candidates.isEmpty())
                favorites.delete(sourceId) // Remove only the fixture collision.

                assertTrue(users.insertFreshWitnessedFavorite(origin, detail, "об"))
                val saved = checkNotNull(favorites.get(sourceId))
                assertEquals(detail.sourceReceipt, saved.savedSourceReceipt)
                assertFalse(users.insertFreshWitnessedFavorite(origin, detail, "different preview"))
                assertEquals(saved, favorites.get(sourceId))

                val beforeCollision = deck()
                val offered = beforeCollision.candidates.single()
                assertEquals(sourceId, offered.sourceEntryId)
                assertEquals(targetId, offered.card.entryId)
                assertEquals("об", offered.card.headword)
                assertEquals("dictionary-review:v1:$ASSET_SHA:$targetId", offered.canonicalTargetReceipt)
                assertNull(offered.expectedProgress)
                val legacyProgress = FlashcardEntity(targetId, "tg", "об", "legacy", 4, 7, 2.5, 123L)
                cards.upsert(legacyProgress)
                assertFalse(users.commitWitnessedSavedPracticeGrade(
                    beforeCollision, sourceId, targetId, ReviewRating.GOOD, FIRST_GRADE))
                assertEquals(legacyProgress, cards.get(targetId))
                assertTrue(deck().candidates.isEmpty())
                cards.delete(targetId) // Remove only the fixture collision.

                val firstOffer = deck()
                assertTrue(users.commitWitnessedSavedPracticeGrade(
                    firstOffer, sourceId, targetId, ReviewRating.GOOD, FIRST_GRADE))
                val first = checkNotNull(cards.get(targetId))
                assertEquals(offered.canonicalTargetReceipt, first.canonicalReviewReceipt)
                assertEquals(FIRST_GRADE, checkNotNull(first.lastReviewedAt))
                assertEquals(1, first.repetitions)
                assertTrue(first.nextReviewAt > FIRST_GRADE)

                assertFalse(users.commitWitnessedSavedPracticeGrade(
                    firstOffer, sourceId, targetId, ReviewRating.GOOD, SECOND_GRADE))
                assertEquals(first, cards.get(targetId))
                val secondOffer = deck()
                assertEquals(first, secondOffer.candidates.single().expectedProgress)
                assertTrue(users.commitWitnessedSavedPracticeGrade(
                    secondOffer, sourceId, targetId, ReviewRating.GOOD, SECOND_GRADE))
                val second = checkNotNull(cards.get(targetId))
                assertEquals(first.canonicalReviewReceipt, second.canonicalReviewReceipt)
                assertEquals(SECOND_GRADE, checkNotNull(second.lastReviewedAt))
                assertEquals(first.repetitions + 1, second.repetitions)
                assertEquals(listOf(second), cards.getAll())
                assertEquals(listOf(saved), favorites.getAll())
                assertTrue(db.dailyStats().getAll().isEmpty())
                assertTrue(db.coinLedger().getAll().isEmpty())
                assertTrue(db.history().getAll().isEmpty())
            } finally {
                withContext(NonCancellable) {
                    try {
                        roomToClose?.close()
                    } finally {
                        try {
                            witnessToClose?.database?.close()
                        } finally {
                            storeJob.cancelAndJoin()
                            check(root.deleteRecursively()) { "Could not remove native-test fixtures" }
                        }
                    }
                }
            }
        }

    private fun exactId(
        witness: WitnessedDictionary,
        headword: String,
        language: Language,
        mode: DictionaryMode,
    ): Long {
        val key = TextNormalizer.searchKey(headword)
        witness.database.rawQuery(
            DictionaryRepository.exactMatchesSql(1, 1, 3),
            DictionaryRepository.exactMatchesArgs(listOf(key), setOf(language), mode),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == language.code && cursor.getString(2) == headword) return cursor.getLong(0)
            }
        }
        error("Pinned dictionary has no exact $headword (${language.code})")
    }

    private companion object {
        const val ASSET_SHA = "5b41eb6be5eeb6c3210c2c48bbe0f2e890c1f6301b13da57f946d6086c8e4303"
        const val ASSET_BYTES = 43_282_432L
        const val FIRST_GRADE = 1_700_000_000_000L
        const val SECOND_GRADE = FIRST_GRADE + 86_400_000L
    }
}
