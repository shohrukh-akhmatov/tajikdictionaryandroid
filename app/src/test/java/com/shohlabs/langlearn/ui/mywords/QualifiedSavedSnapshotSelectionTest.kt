package com.shohlabs.langlearn.ui.mywords

import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class QualifiedSavedSnapshotSelectionTest {
    private fun op(kind: Q.Kind = Q.Kind.SAVE, lang: String = "en", target: String = "tg") =
        Q.Operation("00000000-0000-4000-8000-000000000002",
            if (kind == Q.Kind.DELETE) "00000000-0000-4000-8000-000000000001" else null,
            kind, Q.Identity("a".repeat(64), 42L, "b".repeat(64)),
            Q.Snapshot(lang, "café", "café", target, 123L), 456L)

    private fun proof(op: Q.Operation) = QualifiedSavedProofValue(
        op.identity.packageSha256, op.identity.entryId, op.identity.rowFingerprint,
        op.snapshot.lang, op.snapshot.headword, op.snapshot.preview,
        Language.entries.first { it.code == op.snapshot.previewTarget },
    )

    @Test fun legacyRequestHasNoNumericIdentityAndOnlyActualLanguagePairs() {
        val legacy = QualifiedSavedLookupSelection.Legacy("uz", "old spelling")
        assertEquals("old spelling", legacy.spelling)
        assertEquals(Language.UZBEK, legacy.language)
        assertEquals(setOf(DictionaryMode.UZ_RU, DictionaryMode.UZ_EN), legacy.availableModes().toSet())
        assertTrue(QualifiedSavedLookupSelection.Legacy("unknown", "old").availableModes().isEmpty())
        assertTrue(QualifiedSavedLookupSelection.Legacy("en", "  ").availableModes().isEmpty())
        assertTrue(QualifiedSavedLookupSelection.Legacy("en", "a\u0000b").availableModes().isEmpty())
        assertFalse(legacy.confirms(proof(op()), DictionaryMode.TJ_EN))
    }

    @Test fun qualifiedProofDeniesOtherPackageSenseDirectionRawBytesAndDeletion() {
        val saved = op()
        val selection = QualifiedSavedLookupSelection.Qualified(saved)
        val proof = proof(saved)
        assertEquals(listOf(DictionaryMode.TJ_EN), selection.availableModes())
        assertTrue(selection.confirms(proof, DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(null, DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(packageSha256 = "c".repeat(64)), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(entryId = 43L), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(fingerprint = "d".repeat(64)), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(lang = "ru"), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(headword = "cafe\u0301"), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(preview = "cafe\u0301"), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof.copy(previewTarget = Language.RUSSIAN), DictionaryMode.TJ_EN))
        assertFalse(selection.confirms(proof, DictionaryMode.RU_EN))
        val deleted = QualifiedSavedLookupSelection.Qualified(op(Q.Kind.DELETE))
        assertTrue(deleted.availableModes().isEmpty())
        assertFalse(deleted.confirms(proof, DictionaryMode.TJ_EN))
    }

    @Test fun pinRetiredDuringFinalScopedReadCannotPublishVerifiedStatus() = runBlocking {
        val proof = Any()
        var pinCurrent = true
        val order = mutableListOf<String>()
        var status: Boolean? = null
        assertTrue(publishQualifiedLookupAfterRead(
            proof = proof,
            eligible = { true },
            finalRead = { order += "room"; pinCurrent = false; true },
            currentProof = { assertSame(proof, it); order += "pin"; pinCurrent },
            finalAdmission = { action -> order += "owner"; action(); true },
            publish = { order += "publish"; status = it },
        ))
        assertEquals(listOf("room", "pin", "owner", "publish"), order)
        assertEquals(false, status)
    }

    @Test fun finalOwnerOrVisitDenialNeverPublishesEvenWithValidProof() = runBlocking {
        val proof = Any()
        assertFalse(publishQualifiedLookupAfterRead(
            proof = proof, eligible = { true }, finalRead = { true },
            currentProof = { true }, finalAdmission = { false },
            publish = { error("retired owner must never publish") },
        ))
        var current = true
        assertFalse(publishQualifiedLookupAfterRead(
            proof = proof, eligible = { current }, finalRead = { true },
            currentProof = { current = false; true },
            finalAdmission = { error("retired visit must not reach owner gate") },
            publish = { error("retired visit must not publish") },
        ))
        assertTrue(publishQualifiedLookupAfterRead(
            proof = proof, eligible = { true }, finalRead = { true },
            currentProof = { true }, finalAdmission = { action -> action(); true },
            publish = { assertTrue(it) },
        ))
    }

    @Test fun originalVisitAndRetainedDialogReferenceNeverRemintAfterRetirement() {
        val visit = QualifiedSavedMountedVisit()
        val token = requireNotNull(visit.begin())
        assertTrue(visit.allows(token))
        assertNull(visit.begin())
        assertFalse(visit.allows(Any()))
        val retainedDialog = visit
        visit.retire()
        assertFalse(retainedDialog.allows(token))
        assertNull(visit.begin())
        val fresh = QualifiedSavedMountedVisit()
        val newToken = requireNotNull(fresh.begin())
        assertFalse(fresh.allows(token))
        assertTrue(fresh.allows(newToken))
        fresh.retire()
        assertFalse(fresh.allows(newToken))
    }
}
