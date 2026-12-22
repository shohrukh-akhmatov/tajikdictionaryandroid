package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q

class QualifiedFavoriteBackupTest {
    // Identical UTF-8 synthetic wire fixture for iOS/Android. Deliberately
    // earlier deletion wall clock: immutable lineage controls, not timestamp.
    private val fixture = """{"format":"jahon-qualified-favorite-operations","version":3,"qualifiedFavoriteVersion":2,"learnerIncarnation":"00000000-0000-4000-8000-000000000001","operations":[{"operationId":"00000000-0000-4000-8000-000000000002","parentOperationId":null,"kind":"save","identity":{"packageSha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","entryId":"42","rowFingerprint":"36a0013ffe72a6daf0da775b257c8e690ae545eedd1287af7fbf9e7fbf7487ae"},"snapshot":{"lang":"tg","headword":"китоб","preview":"book","previewTarget":"en","addedAtMs":"1700000000000"},"occurredAtMs":"1700000000100"},{"operationId":"00000000-0000-4000-8000-000000000003","parentOperationId":"00000000-0000-4000-8000-000000000002","kind":"delete","identity":{"packageSha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","entryId":"42","rowFingerprint":"36a0013ffe72a6daf0da775b257c8e690ae545eedd1287af7fbf9e7fbf7487ae"},"snapshot":{"lang":"tg","headword":"китоб","preview":"book","previewTarget":"en","addedAtMs":"1700000000000"},"occurredAtMs":"1690000000000"}],"legacyUnresolved":[]}"""
    private val full get() = Q.decode(fixture.toByteArray(Charsets.UTF_8))
    private val save get() = full.operations[0]
    private val delete get() = full.operations[1]
    private val empty get() = full.copy(operations = emptyList())
    private val saved get() = full.copy(operations = listOf(save))
    private val provenSave get() = Q.LocalEvidence.KnownTip(save.operationId, save.snapshot)
    private val provenDelete get() = Q.LocalEvidence.KnownTip(delete.operationId, null)
    private fun plan(local: Q.Envelope, incoming: Q.Envelope, evidence: Q.LocalEvidence,
                     identity: Q.Identity = save.identity, owner: String = full.learnerIncarnation) =
        Q.planFor(local, incoming, owner, identity, evidence)
    private fun invalid(block: () -> Unit) {
        try { block(); fail("Expected strict rejection") }
        catch (_: IllegalArgumentException) { /* expected */ }
    }

    @Test fun canonicalFixtureRoundTripAndExistingReadersReject() {
        assertArrayEquals(fixture.toByteArray(Charsets.UTF_8), Q.encode(full))
        assertEquals(full, Q.decode(Q.encode(full)))
        assertEquals(42L, save.identity.entryId)
        assertTrue(delete.occurredAtMs < save.occurredAtMs)
        invalid { FavoritesBackup.decodeFull(fixture) }
        invalid { FavoritesBackup.decodeProfiles(fixture) }
    }

    @Test fun exactReplayKnownAncestorAndProvenDescendant() {
        val descendant = plan(saved, full, provenSave)
        assertEquals(Q.Outcome.PROPOSE_DESCENDANT, descendant.outcome)
        assertEquals(listOf(save, delete), descendant.proposedChain)
        assertEquals(Q.Outcome.NO_CHANGE, plan(full, full, provenDelete).outcome)
        assertEquals(Q.Outcome.NO_CHANGE, plan(full, saved, provenDelete).outcome)
        assertEquals(Q.Outcome.PROPOSE_DESCENDANT, plan(empty, saved, Q.LocalEvidence.ProvenEmpty).outcome)
        assertEquals(Q.Outcome.NO_CHANGE, plan(empty, empty, Q.LocalEvidence.ProvenEmpty).outcome)
        // Incoming partial chain may only extend an actually proven local parent.
        val partial = full.copy(operations = listOf(delete))
        assertEquals(Q.Outcome.PROPOSE_DESCENDANT, plan(saved, partial, provenSave).outcome)
        assertEquals(Q.Conflict.MISSING_PARENT, plan(empty, partial, Q.LocalEvidence.ProvenEmpty).reason)
    }

    @Test fun unresolvedHistoryAndReusedIdentityNeverAuthorizeDelete() {
        val competing = delete.copy(operationId = "00000000-0000-4000-8000-000000000004")
        val branch = full.copy(operations = listOf(save, competing))
        assertEquals(Q.Conflict.DIVERGENT, plan(full, branch, provenDelete).reason)
        val collision = full.copy(operations = listOf(save, delete.copy(occurredAtMs = 1L)))
        assertEquals(Q.Conflict.COLLIDING_OPERATION, plan(full, collision, provenDelete).reason)
        val newPackage = save.identity.copy(packageSha256 = "b".repeat(64))
        assertEquals(Q.Conflict.DIFFERENT_IDENTITY, plan(saved, full, provenSave, newPackage).reason)
        val reused = save.identity.copy(rowFingerprint = "f".repeat(64))
        assertEquals(Q.Conflict.DIFFERENT_IDENTITY, plan(saved, full, provenSave, reused).reason)
        val wrongOwner = "00000000-0000-4000-8000-000000000009"
        assertEquals(Q.Conflict.WRONG_LEARNER, plan(saved, full, provenSave, owner = wrongOwner).reason)
        assertEquals(Q.Conflict.LOCAL_EVIDENCE, plan(saved, full, Q.LocalEvidence.ProvenEmpty).reason)
        assertEquals(Q.Conflict.LOCAL_EVIDENCE, plan(saved, full, Q.LocalEvidence.Unresolved).reason)
        assertEquals(Q.Conflict.LOCAL_EVIDENCE, plan(saved, full,
            provenSave.copy(liveSnapshot = save.snapshot.copy(preview = "different"))).reason)
        val legacy = "{\"deletedFavoriteIds\":[42]}"
        val imported = full.copy(legacyUnresolved = listOf(legacy))
        assertEquals(imported, Q.decode(Q.encode(imported)))
        assertEquals(Q.Conflict.LEGACY_UNRESOLVED, plan(saved, imported, provenSave).reason)
        assertEquals(Q.Conflict.LEGACY_UNRESOLVED, plan(imported, full, provenDelete).reason)
    }

    @Test fun rejectMalformedDuplicateUnknownAndUnsafeWireValues() {
        val malformed = listOf(
            fixture + "{}",
            fixture.replace("\"version\":3", "\"version\":3,\"version\":3"),
            fixture.replace("\"entryId\":\"42\"", "\"entryId\":\"42\",\"entryId\":\"42\""),
            fixture.replace("\"version\":3", "\"version\":2"),
            fixture.replace("\"version\":3", "\"version\":3.0"),
            fixture.replace("\"entryId\":\"42\"", "\"entryId\":42"),
            fixture.replace("\"entryId\":\"42\"", "\"entryId\":\"042\""),
            fixture.replace("\"entryId\":\"42\"", "\"entryId\":\"9007199254740992\""),
            fixture.replace("\"kind\":\"save\"", "\"kind\":\"unknown\""),
            fixture.replace("\"previewTarget\":\"en\"", "\"previewTarget\":\"tg\""),
            fixture.replace("\"headword\":\"китоб\"", "\"headword\":\"\\uD800\""),
            fixture.replace("\"headword\":\"китоб\"", "\"headword\":\"\\u0000\""),
            fixture.replace("\"headword\":\"китоб\"", "\"headword\":\"\n\""),
            fixture.replace("\"legacyUnresolved\":[]", "\"legacyUnresolved\":[],\"favorites\":[]"),
            fixture.replace("\"parentOperationId\":null", "\"parentOperationId\":\"${save.operationId}\""),
        )
        for (candidate in malformed) invalid { Q.decode(candidate.toByteArray(Charsets.UTF_8)) }
        invalid { Q.decode(byteArrayOf(0xc0.toByte(), 0x80.toByte())) }
        invalid { Q.decode(ByteArray(Q.MAX_BYTES + 1)) }
        invalid { Q.encode(full.copy(legacyUnresolved = List(Q.MAX_LEGACY + 1) { "legacy" })) }
        invalid { Q.encode(full.copy(operations = List(Q.MAX_OPERATIONS + 1) { save })) }
    }

    @Test fun sharedControlFixtureAndRawUnicodeWhitespaceContract() {
        val control = fixture.replace("\"preview\":\"book\"",
            "\"preview\":\"b\\u0008\\u0009\\u000a\\u000b\\u000c\\u000d\\u001fook\"")
            .replace("\"legacyUnresolved\":[]", "\"legacyUnresolved\":[\"raw\\u0009\\u000a\\u000d\\u001f\"]")
        val decoded = Q.decode(control.toByteArray(Charsets.UTF_8))
        assertArrayEquals(control.toByteArray(Charsets.UTF_8), Q.encode(decoded))
        assertArrayEquals(byteArrayOf(98, 8, 9, 10, 11, 12, 13, 31, 111, 111, 107),
            decoded.operations.first().snapshot.preview.toByteArray(Charsets.UTF_8))
        assertArrayEquals(byteArrayOf(114, 97, 119, 9, 10, 13, 31),
            decoded.legacyUnresolved.single().toByteArray(Charsets.UTF_8))

        val white = (0x0009..0x000d).toList() + listOf(0x0020, 0x0085, 0x00a0, 0x1680) +
            (0x2000..0x200a).toList() + listOf(0x2028, 0x2029, 0x202f, 0x205f, 0x3000)
        assertEquals(25, white.size)
        for (codepoint in white) {
            val blank = codepoint.toChar().toString()
            invalid { Q.encode(saved.copy(operations = listOf(save.copy(snapshot = save.snapshot.copy(preview = blank))))) }
            invalid { Q.encode(saved.copy(operations = listOf(save.copy(snapshot = save.snapshot.copy(headword = blank))))) }
        }
        val mixed = "\u00a0book\u00a0"
        val valid = saved.copy(operations = listOf(save.copy(snapshot = save.snapshot.copy(preview = mixed))),
            legacyUnresolved = listOf("\u00a0"))
        val roundTrip = Q.decode(Q.encode(valid))
        assertArrayEquals(byteArrayOf(0xc2.toByte(), 0xa0.toByte(), 98, 111, 111, 107,
            0xc2.toByte(), 0xa0.toByte()), roundTrip.operations.single().snapshot.preview.toByteArray(Charsets.UTF_8))
        assertEquals(listOf("\u00a0"), roundTrip.legacyUnresolved)
    }

    @Test fun totalTypedEncodedBoundsPrecedeLegacyAndWrongOwnerConflict() {
        val longLegacy = "x".repeat(Q.MAX_TEXT_BYTES)
        val oversized = saved.copy(legacyUnresolved = List(80) { longLegacy })
        invalid { Q.encode(oversized) }
        assertEquals(Q.Conflict.INVALID, plan(oversized, full, provenSave).reason)
        assertEquals(Q.Conflict.INVALID, plan(saved, oversized, provenSave,
            owner = "00000000-0000-4000-8000-000000000009").reason)
    }

    @Test fun canonicallyEquivalentButByteDifferentSnapshotsAreNotIdentical() {
        val composed = save.copy(snapshot = save.snapshot.copy(preview = "\u00e9"))
        val decomposed = save.copy(snapshot = save.snapshot.copy(preview = "e\u0301"))
        assertTrue(composed.snapshot.preview != decomposed.snapshot.preview)
        val local = saved.copy(operations = listOf(composed))
        val incoming = saved.copy(operations = listOf(decomposed))
        assertEquals(Q.Conflict.COLLIDING_OPERATION,
            plan(local, incoming, Q.LocalEvidence.KnownTip(composed.operationId, composed.snapshot)).reason)
        invalid { Q.encode(full.copy(operations = listOf(composed, delete.copy(snapshot = decomposed.snapshot)))) }
    }

    @Test fun rejectCyclesDuplicateOperationIdsWrongParentAndInexactDeleteSnapshot() {
        invalid { Q.encode(full.copy(operations = listOf(save, save))) }
        invalid { Q.encode(full.copy(operations = listOf(save.copy(parentOperationId = delete.operationId), delete))) }
        invalid { Q.encode(full.copy(operations = listOf(delete.copy(parentOperationId = null)))) }
        invalid { Q.encode(full.copy(operations = listOf(save, delete.copy(snapshot = save.snapshot.copy(preview = "wrong"))))) }
        invalid { Q.encode(full.copy(operations = listOf(save, delete.copy(identity = save.identity.copy(entryId = 43L))))) }
        // A complete divergent graph is a valid preserved envelope, not a
        // decoder error; the planner must not choose a wall-clock winner.
        val fork = full.copy(operations = full.operations + delete.copy(operationId = "00000000-0000-4000-8000-000000000004"))
        assertEquals(fork, Q.decode(Q.encode(fork)))
        assertEquals(Q.Conflict.DIVERGENT, plan(saved, fork, provenSave).reason)
    }
}
