package com.shohlabs.langlearn.data.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualifiedFavoriteLegacyAdmissionTest {
    private suspend fun registeredOrigin(settings: SettingsRepository): DictionaryStudyOrigin {
        settings.updatePurchases(StudyPlan.PRO, false)
        checkNotNull(settings.addProfile("Learner", "", "", nowMs = 42))
        settings.setStudyMode(DictionaryMode.TJ_EN)
        settings.setMode(DictionaryMode.TJ_EN)
        return checkNotNull(settings.dictionaryStudyOrigin.first()).also {
            check(it.owner.registered)
        }
    }

    @Test
    fun absentOrStrictUnrelatedLegacyMarkersPermitOnlyExactRegisteredWriter() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val origin = registeredOrigin(settings)
        val key = stringPreferencesKey("deleted_fav_ids_${origin.owner.learner.profileId}")
        var calls = 0
        for (raw in listOf(null, "7", "7:0", "7:9223372036854775807,8", "9223372036854775807:1")) {
            store.edit { if (raw == null) it.remove(key) else it[key] = raw }
            assertEquals("written", settings.withCurrentWordGameWriterOwnership(
                origin.owner, origin, qualifiedFavoriteEntryId = 42L,
            ) { calls++; "written" })
            assertEquals(raw, store.data.first()[key])
        }
        assertEquals(5, calls)
        assertNull(settings.withCurrentWordGameWriterOwnership(
            origin.owner, null, qualifiedFavoriteEntryId = 42L,
        ) { error("missing dictionary authority") })
        for (id in listOf(0L, -1L, 9_007_199_254_740_992L)) {
            assertNull(settings.withCurrentWordGameWriterOwnership(
                origin.owner, origin, qualifiedFavoriteEntryId = id,
            ) { error("invalid qualified ID") })
        }
    }

    @Test
    fun targetOrUnknownRawSyntaxNeverEntersTransactionAndPreservesOriginal() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val origin = registeredOrigin(settings)
        val key = stringPreferencesKey("deleted_fav_ids_${origin.owner.learner.profileId}")
        val bad = listOf(
            "42", "7:1,42:0", "", " ", "7,", ",7", "7,,8", "7:1,7",
            "07", "+7", "-7", "0", " 7", "7 ", "７", "7:01", "7:+1",
            "7:-1", "7:", "7:1:2", "7:9223372036854775808", "9223372036854775808",
        )
        for (raw in bad) {
            store.edit { it[key] = raw }
            assertNull(settings.withCurrentWordGameWriterOwnership(
                origin.owner, origin, qualifiedFavoriteEntryId = 42L,
            ) { error("unknown legacy evidence was admitted: $raw") })
            assertEquals(raw, store.data.first()[key])
        }
        // A nonqualified existing caller keeps its previous behavior.
        assertTrue(settings.withCurrentWordGameWriterOwnership(origin.owner, origin) { true } == true)
    }

    @Test
    fun implicitGuestAndStaleDictionaryOrRestoreCannotEnterQualifiedTransaction() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val guest = checkNotNull(settings.dictionaryStudyOrigin.first())
        assertFalse(guest.owner.registered)
        assertNull(settings.withCurrentWordGameWriterOwnership(
            guest.owner, guest, qualifiedFavoriteEntryId = 42L,
        ) { error("implicit guest registration") })
        val origin = registeredOrigin(settings)
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setMode(DictionaryMode.TJ_EN)
        assertNull(settings.withCurrentWordGameWriterOwnership(
            origin.owner, origin, qualifiedFavoriteEntryId = 42L,
        ) { error("old dictionary ABA") })
        val current = checkNotNull(settings.dictionaryStudyOrigin.first())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val restore = launch(start = CoroutineStart.UNDISPATCHED) {
            settings.withSavedRowsRestore {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val queued = async(start = CoroutineStart.UNDISPATCHED) {
            settings.withCurrentWordGameWriterOwnership(
                current.owner, current, qualifiedFavoriteEntryId = 42L,
            ) { error("old queued restore owner") }
        }
        release.complete(Unit)
        restore.join()
        assertNull(queued.await())
    }
}
