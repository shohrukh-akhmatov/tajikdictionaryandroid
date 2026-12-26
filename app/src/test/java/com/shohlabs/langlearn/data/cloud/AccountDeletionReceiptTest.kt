package com.shohlabs.langlearn.data.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountDeletionReceiptTest {
    @Test
    fun confirmationTargetsExactAccountInstallGenerationAndPendingOperation() {
        fun target(uid: String = "fixture-uid", epoch: String = "fixture-epoch",
                   install: String = "fixture-install", generation: Long = 7,
                   operation: String? = null) =
            FirebaseAuthSession.DeletionTarget(uid, epoch, install, generation, operation)
        val original = target()
        assertTrue(FirebaseAuthSession.deletionTargetMatches(original, target()))
        assertFalse(FirebaseAuthSession.deletionTargetMatches(original, target(uid = "other-uid")))
        assertFalse(FirebaseAuthSession.deletionTargetMatches(original, target(epoch = "other-epoch")))
        assertFalse(FirebaseAuthSession.deletionTargetMatches(original, target(install = "other-install")))
        assertFalse(FirebaseAuthSession.deletionTargetMatches(original, target(generation = 8)))
        assertFalse(FirebaseAuthSession.deletionTargetMatches(original, target(operation = "pending")))
        assertTrue(FirebaseAuthSession.deletionTargetMatches(target(operation = "pending"), target(operation = "pending")))
    }

    @Test
    fun registrationAssociationSurvivesOnlyIdenticalOwnerRemount() {
        assertTrue(FirebaseAuthSession.sameRegisteredOwner("uid", "epoch", "uid", "epoch"))
        assertFalse(FirebaseAuthSession.sameRegisteredOwner("uid", "epoch", "other", "epoch"))
        assertFalse(FirebaseAuthSession.sameRegisteredOwner("uid", "epoch", "uid", "new"))
        assertFalse(FirebaseAuthSession.sameRegisteredOwner("uid", null, "uid", null))
        assertFalse(FirebaseAuthSession.sameRegisteredOwner(null, "epoch", null, "epoch"))
    }

    @Test
    fun deletionRequiresAnExactPreviouslyRegisteredInstallation() {
        assertFalse(FirebaseAuthSession.registeredInstallMatches(null, "installed"))
        assertFalse(FirebaseAuthSession.registeredInstallMatches("original", "replacement"))
        assertFalse(FirebaseAuthSession.registeredInstallMatches("", ""))
        assertTrue(FirebaseAuthSession.registeredInstallMatches("original", "original"))
    }

    @Test
    fun registrationRequiresMatchingEchoesAndCanonicalEpoch() {
        val epoch = "123e4567-e89b-42d3-a456-426614174000"
        val receipt = JSONObject().put("ok", true).put("uid", "owner-uid")
            .put("installId", "installed").put("ownerEpoch", epoch).put("replayed", false)
        assertEquals(epoch, SupabaseSyncClient.registeredOwnerEpoch(receipt, "owner-uid", "installed"))
        assertNull(SupabaseSyncClient.registeredOwnerEpoch(receipt, "other", "installed"))
        assertNull(SupabaseSyncClient.registeredOwnerEpoch(receipt, "owner-uid", "replacement"))
        for (field in listOf("uid", "installId", "ownerEpoch", "ok", "replayed")) {
            val missing = JSONObject(receipt.toString())
            missing.remove(field)
            assertNull(SupabaseSyncClient.registeredOwnerEpoch(missing, "owner-uid", "installed"))
            assertNull(SupabaseSyncClient.registeredOwnerEpoch(
                JSONObject(receipt.toString()).put(field, 1), "owner-uid", "installed",
            ))
        }
        for (invalidEpoch in listOf("", "arbitrary", "1-1-1-1-1", epoch.uppercase(), " $epoch", "123e4567-e89b-12d3-a456-426614174000", "123e4567-e89b-42d3-7456-426614174000")) {
            assertNull(SupabaseSyncClient.registeredOwnerEpoch(
                JSONObject(receipt.toString()).put("ownerEpoch", invalidEpoch), "owner-uid", "installed",
            ))
        }
        assertNull(SupabaseSyncClient.registeredOwnerEpoch(
            JSONObject(receipt.toString()).put("ok", "true"), "owner-uid", "installed",
        ))
        assertEquals(epoch, SupabaseSyncClient.registeredOwnerEpoch(
            JSONObject(receipt.toString()).put("alias", "Learner").put("replayed", true), "owner-uid", "installed",
        ))
        for ((field, value) in listOf("alias" to 1, "extra" to true, "replayed" to "false", "roleChangeHeld" to false)) {
            assertNull(SupabaseSyncClient.registeredOwnerEpoch(
                JSONObject(receipt.toString()).put(field, value), "owner-uid", "installed",
            ))
        }
    }

    @Test
    fun requestAcknowledgmentCannotClaimDeletionCompletion() {
        val operation = "74d1ecaf-b7cf-47cb-841e-8e260d6a80bf"
        val requested = JSONObject().put("operationId", operation)
            .put("requestAccepted", true).put("deletionCompleted", false).put("status", "requested").put("replayed", false)

        assertTrue(SupabaseSyncClient.deletionRequestReceiptPending(requested, operation))
        assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(requested, "97e48f4b-5d9b-4cd7-89cc-6c3e1a8da209"))
        for (invalid in listOf("operation-123", operation.uppercase(), " $operation", "74d1ecaf-b7cf-17cb-841e-8e260d6a80bf", "74d1ecaf-b7cf-47cb-741e-8e260d6a80bf")) {
            assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(
                JSONObject(requested.toString()).put("operationId", invalid), invalid,
            ))
        }
        assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(JSONObject(), operation))
        for (field in listOf("operationId", "requestAccepted", "deletionCompleted", "status", "replayed")) {
            val missing = JSONObject(requested.toString())
            missing.remove(field)
            assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(missing, operation))
            for (invalid in listOf("true", "false", 1, JSONObject.NULL)) {
                assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(
                    JSONObject(requested.toString()).put(field, invalid), operation,
                ))
            }
        }
        assertTrue(SupabaseSyncClient.deletionRequestReceiptPending(
            JSONObject(requested.toString()).put("replayed", true), operation,
        ))
        assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(
            JSONObject(requested.toString()).put("extra", true), operation,
        ))
        for (status in listOf("requested", "completed")) {
            assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(
                JSONObject(requested.toString()).put("deletionCompleted", true).put("status", status),
                operation,
            ))
        }
    }
}
