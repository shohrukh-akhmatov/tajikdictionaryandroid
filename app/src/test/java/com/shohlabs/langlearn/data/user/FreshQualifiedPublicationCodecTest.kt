package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshQualifiedPublicationCodecTest {
    private val incarnation = "00000000-0000-4000-8000-000000000002"
    private val request = "00000000-0000-4000-8000-000000000001"
    private val root = "/private/app/registration"
    private val record = FreshQualifiedPublicationRecord(
        "default", 42L, incarnation, request, ProfileKind.CHILD.code,
        "$root/qualified-new-$incarnation/user.db", 7L, 9L,
        "$root/qualified-registration.pending", "$root/qualified-registration.binding",
        "a".repeat(64), "b".repeat(64),
    )

    @Test fun canonicalCandidateRecordRoundTripsWithoutPublishedAuthority() {
        val encoded = requireNotNull(FreshQualifiedPublicationCodec.encode(record))
        assertTrue(encoded.startsWith(FreshQualifiedPublicationCodec.PREFIX))
        assertEquals(encoded, FreshQualifiedPublicationCodec.encode(record))
        assertEquals(record, FreshQualifiedPublicationCodec.decode(encoded))
        assertNull(FreshQualifiedPublicationCodec.decode(encoded + "="))
        assertNull(FreshQualifiedPublicationCodec.decode(encoded + "AA"))
        assertNull(FreshQualifiedPublicationCodec.decode("unknown:" + encoded))
        assertNull(FreshQualifiedPublicationCodec.decode("FQP1:" + "A".repeat(65_536)))
        assertNull(FreshQualifiedPublicationCodec.decode(""))
    }

    @Test fun malformedScopeDigestsPathsAndBoundedFieldsCannotEncode() {
        for (bad in listOf(
            record.copy(profileId = "other"),
            record.copy(profileCreatedAtMs = 0L),
            record.copy(profileCreatedAtMs = Long.MAX_VALUE),
            record.copy(requestUuid = incarnation),
            record.copy(incarnationUuid = "bad"),
            record.copy(initialRole = "unknown"),
            record.copy(databasePath = "$root/qualified-new-$incarnation/../user.db"),
            record.copy(databasePath = "$root/qualified-new-$incarnation//user.db"),
            record.copy(databasePath = "$root/qualified-new-$incarnation/other.db"),
            record.copy(databaseInode = 0L),
            record.copy(pendingRecordPath = "$root/other.pending"),
            record.copy(committedRecordPath = "/private/other/qualified-registration.binding"),
            record.copy(pendingSha256 = "A".repeat(64)),
            record.copy(committedSha256 = "x".repeat(64)),
        )) assertNull(FreshQualifiedPublicationCodec.encode(bad))
        val oversizedRoot = "/private/" + "a".repeat(4097)
        assertNull(FreshQualifiedPublicationCodec.encode(record.copy(
            databasePath = "$oversizedRoot/qualified-new-$incarnation/user.db",
            pendingRecordPath = "$oversizedRoot/qualified-registration.pending",
            committedRecordPath = "$oversizedRoot/qualified-registration.binding",
        )))
        val invalidRaw = "/private/bad\uD800"
        assertNull(FreshQualifiedPublicationCodec.encode(record.copy(
            databasePath = "$invalidRaw/qualified-new-$incarnation/user.db",
            pendingRecordPath = "$invalidRaw/qualified-registration.pending",
            committedRecordPath = "$invalidRaw/qualified-registration.binding",
        )))
    }
}
