package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import com.shohlabs.langlearn.domain.model.ProfileKind
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** Independent synthetic binary fixtures for the actual fresh producer record grammar. */
class FreshQualifiedBindingCodecTest {
    private val request = "00000000-0000-4000-8000-000000000001"
    private val incarnation = "00000000-0000-4000-8000-000000000002"
    private val root = "/private/app/registration"
    private val reserved = "$root/qualified-new-$incarnation"
    private val database = "$reserved/user.db"

    private fun pending(
        requestId: String = request,
        ownerId: String = "default",
        created: Long = 42L,
        role: String = ProfileKind.ADULT.code,
        directories: List<String> = listOf("/private/app/settings", "/private/app/backup"),
        legacy: String = "/private/app/databases/user.db",
        target: String = database,
        invalidUtf8: Boolean = false,
    ) = bytes {
        field("jahon-android-fresh-registration-pending-v1")
        field(requestId)
        field(incarnation)
        field(ownerId)
        writeLong(created)
        if (invalidUtf8) {
            writeInt(1)
            writeByte(255)
        } else field(role)
        field("/private/app")
        field(root)
        field(legacy)
        writeInt(directories.size)
        directories.forEach { field(it) }
        field(reserved)
        field(target)
    }

    private fun committed(pending: ByteArray, device: Long = 7L, inode: Long = 9L, schema: Int = 9) = bytes {
        field("jahon-android-fresh-registration-binding-v1")
        writeInt(pending.size)
        write(pending)
        writeLong(device)
        writeLong(inode)
        writeInt(schema)
    }

    private fun expect(pending: ByteArray, committed: ByteArray, device: Long = 7L, inode: Long = 9L) =
        PublishedFreshBindingExpectation(QualifiedFavoriteReadScope("default", 42L, incarnation),
            database, device, inode, "$root/qualified-registration.pending", "$root/qualified-registration.binding",
            FreshQualifiedBindingCodec.sha256(pending), FreshQualifiedBindingCodec.sha256(committed))

    @Test fun exactPairRequiresIndependentPublicationAndAllScopeAndDigestFields() {
        val pending = pending()
        val committed = committed(pending)
        val expected = expect(pending, committed)
        val result = requireNotNull(FreshQualifiedBindingCodec.decode(pending, committed, expected))
        assertEquals(request, result.pending.requestUuid)
        assertEquals(incarnation, result.pending.incarnationUuid)
        assertEquals(42L, result.pending.createdAtMs)
        assertEquals(database, result.pending.databasePath)
        assertEquals(7L, result.databaseDevice)
        assertEquals(9L, result.databaseInode)
        assertEquals(expected.pendingSha256, result.pendingSha256)
        assertNull(FreshQualifiedBindingCodec.decode(pending, committed, null))
        for (bad in listOf(
            expected.copy(scope = expected.scope.copy(profileId = "other")),
            expected.copy(scope = expected.scope.copy(profileCreatedAtMs = 43L)),
            expected.copy(scope = expected.scope.copy(incarnationUuid = request)),
            expected.copy(databasePath = "/different"),
            expected.copy(databaseInode = 10L),
            expected.copy(databaseDevice = 8L),
            expected.copy(pendingRecordPath = "$root/other"),
            expected.copy(committedRecordPath = "$root/other"),
            expected.copy(pendingSha256 = expected.pendingSha256.uppercase()),
            expected.copy(committedSha256 = "0".repeat(64)),
        )) assertNull(FreshQualifiedBindingCodec.decode(pending, committed, bad))
        val changed = pending.copyOf().also { it[it.lastIndex] = 1 }
        assertNull(FreshQualifiedBindingCodec.decode(changed, committed, expected))
    }

    @Test fun invalidCanonicalFieldsAndPathLayoutsDeniedEvenWithMatchingSyntheticDigests() {
        for (bad in listOf(
            pending(requestId = request.uppercase().replace("0001", "000A")),
            pending(requestId = incarnation),
            pending(ownerId = "implicit"),
            pending(created = 0L),
            pending(created = Long.MAX_VALUE),
            pending(role = "unknown"),
            pending(role = "adult\u0000"),
            pending(invalidUtf8 = true),
            pending(directories = emptyList()),
            pending(directories = (1..65).map { "/private/app/legacy-$it" }),
            pending(directories = listOf("/private/app/settings", "/private/app/settings")),
            pending(directories = listOf("/private/app/registration/unknown")),
            pending(directories = listOf("/private/app/../settings")),
            pending(legacy = "/private/app/databases/other.db"),
            pending(legacy = "/another/app/databases/user.db"),
            pending(target = "$reserved/../user.db"),
            pending(target = "$reserved//user.db"),
            pending() + byteArrayOf(1),
            pending().copyOfRange(0, pending().size - 1),
        )) {
            val commit = committed(bad)
            assertNull(FreshQualifiedBindingCodec.decode(bad, commit, expect(bad, commit)))
        }
        for (created in listOf(0L, Long.MAX_VALUE)) {
            val raw = pending(created = created)
            val commit = committed(raw)
            val base = expect(raw, commit)
            assertNull(FreshQualifiedBindingCodec.decode(raw, commit,
                base.copy(scope = base.scope.copy(profileCreatedAtMs = created))))
        }
        val huge = ByteArray(FreshQualifiedBindingCodec.MAX_RECORD_BYTES + 1)
        val valid = pending()
        val commit = committed(valid)
        assertNull(FreshQualifiedBindingCodec.decode(huge, commit, expect(huge, commit)))
        val declaredHuge = valid.copyOf().also { it[0] = 0x7f }
        val hugeCommit = committed(declaredHuge)
        assertNull(FreshQualifiedBindingCodec.decode(declaredHuge, hugeCommit, expect(declaredHuge, hugeCommit)))
    }

    @Test fun embeddedPendingVersionNumericAndTrailingBytesMustBeExact() {
        val valid = pending()
        val different = pending(role = ProfileKind.CHILD.code)
        for (commit in listOf(
            committed(different),
            committed(valid, schema = 8),
            committed(valid) + byteArrayOf(0),
            committed(valid).copyOfRange(0, committed(valid).size - 1),
        )) assertNull(FreshQualifiedBindingCodec.decode(valid, commit, expect(valid, commit)))
        val badNode = committed(valid, inode = 0L)
        assertNull(FreshQualifiedBindingCodec.decode(valid, badNode, expect(valid, badNode, inode = 0L)))
        // Signed native device/inode representation is preserved exactly, except
        // zero inode is rejected. There is no lossy JS/decimal conversion.
        val signed = committed(valid, device = -1L, inode = Long.MIN_VALUE)
        assertNotNull(FreshQualifiedBindingCodec.decode(valid, signed, expect(valid, signed, -1L, Long.MIN_VALUE)))
        val child = pending(role = ProfileKind.CHILD.code)
        val childCommit = committed(child)
        assertEquals(ProfileKind.CHILD.code, requireNotNull(FreshQualifiedBindingCodec.decode(
            child, childCommit, expect(child, childCommit),
        )).pending.initialRole)
    }

    @Test fun persistedPathGrammarIsPosixAndHostIndependent() {
        assertEquals(true, FreshQualifiedBindingCodec.strictChild("/private/app", "/private/app/registration"))
        assertEquals(false, FreshQualifiedBindingCodec.strictChild("/private/app", "/private/application"))
        for (bad in listOf("/", "//private/app", "/private//app", "/private/app/", "/private/./app",
            "/private/../app", "private/app", "C:\\private\\app", "\\private\\app", "/private/\u0000app")) {
            assertEquals(bad, false, FreshQualifiedBindingCodec.absolutePath(bad))
        }
        assertEquals("/", FreshQualifiedBindingCodec.wireParent("/file"))
        assertEquals("/file", FreshQualifiedBindingCodec.wireChild("/", "file"))
    }

    private fun bytes(action: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().let { buffer ->
            DataOutputStream(buffer).use { it.action() }
            buffer.toByteArray()
        }

    private fun DataOutputStream.field(value: String) {
        val raw = value.toByteArray(Charsets.UTF_8)
        writeInt(raw.size)
        write(raw)
    }
}
