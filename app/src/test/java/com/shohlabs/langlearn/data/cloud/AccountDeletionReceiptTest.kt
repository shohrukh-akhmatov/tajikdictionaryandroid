package com.shohlabs.langlearn.data.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountDeletionReceiptTest {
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
            .put("installId", "installed").put("ownerEpoch", epoch)
        assertEquals(epoch, SupabaseSyncClient.registeredOwnerEpoch(receipt, "owner-uid", "installed"))
        assertNull(SupabaseSyncClient.registeredOwnerEpoch(receipt, "other", "installed"))
        assertNull(SupabaseSyncClient.registeredOwnerEpoch(receipt, "owner-uid", "replacement"))
        for (field in listOf("uid", "installId", "ownerEpoch", "ok")) {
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
    }

    @Test
    fun requestAcknowledgmentCannotClaimDeletionCompletion() {
        val requested = JSONObject().put("operationId", "operation-123")
            .put("requestAccepted", true).put("deletionCompleted", false).put("status", "requested")

        assertTrue(SupabaseSyncClient.deletionRequestReceiptPending(requested, "operation-123"))
        assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(requested, "other"))
        assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(JSONObject(), "operation-123"))
        for (field in listOf("requestAccepted", "deletionCompleted", "status")) {
            for (invalid in listOf("true", "false", 1, JSONObject.NULL)) {
                assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(
                    JSONObject(requested.toString()).put(field, invalid), "operation-123",
                ))
            }
        }
        for (status in listOf("requested", "completed")) {
            assertFalse(SupabaseSyncClient.deletionRequestReceiptPending(
                JSONObject(requested.toString()).put("deletionCompleted", true).put("status", status),
                "operation-123",
            ))
        }
    }
}
