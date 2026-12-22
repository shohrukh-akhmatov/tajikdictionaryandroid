package com.shohlabs.langlearn.data.user

import android.content.Context
import com.shohlabs.langlearn.data.settings.MAX_QUALIFIED_STORE_CREATION_MS
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Future actual pre-open startup owner creates one visit and revokes it before
 * departure or any competing legacy startup. This is a local revocation fence,
 * not evidence of actual startup exclusivity or files being pristine.
 */
internal class FreshQualifiedPublicationVisit {
    private val active = AtomicBoolean(true)
    fun revoke() { active.set(false) }
    internal fun isActive(): Boolean = active.get()
}

/**
 * Exact original raw-pristine Settings witness, retained by its actual
 * SettingsRepository before the explicit local intent is consumed. A caller
 * constructed twin cannot match the repository's private reference.
 */
internal class FreshQualifiedPublicationOrigin(
    internal val settings: SettingsRepository,
    internal val visit: FreshQualifiedPublicationVisit,
    internal val intent: FreshLocalQualifiedIntent,
    internal val presentation: PracticePresentation,
)

/** Immutable candidate metadata, NOT an activated/published profile. */
internal data class FreshQualifiedPublicationRecord(
    val profileId: String,
    val profileCreatedAtMs: Long,
    val incarnationUuid: String,
    val requestUuid: String,
    val initialRole: String,
    val databasePath: String,
    val databaseDevice: Long,
    val databaseInode: Long,
    val pendingRecordPath: String,
    val committedRecordPath: String,
    val pendingSha256: String,
    val committedSha256: String,
) {
    override fun toString(): String = "FreshQualifiedPublicationRecord"
}

internal sealed interface FreshQualifiedPublicationOutcome {
    data object Denied : FreshQualifiedPublicationOutcome
    data object Unconfirmed : FreshQualifiedPublicationOutcome
    // Candidate record only. Do not create PublishedFreshBindingExpectation
    // or route a learner until a separately admitted actual publication.
    data class CandidateStored(val record: FreshQualifiedPublicationRecord) : FreshQualifiedPublicationOutcome
}

/** Strict canonical local preference record. No old v1/v3 user backup format. */
internal object FreshQualifiedPublicationCodec {
    const val PREFIX = "FQP1:"
    const val MAX_ENCODED_CHARS = 65_536
    private const val MAX_RAW_BYTES = 32_768
    private const val FIELD_BYTES = 4096
    private const val TAG = "jahon-android-fresh-publication-candidate-v1"
    private val hashPattern = Regex("[0-9a-f]{64}")

    fun encode(record: FreshQualifiedPublicationRecord): String? {
        if (!valid(record)) return null
        return try {
            val raw = ByteArrayOutputStream().let { buffer ->
                DataOutputStream(buffer).use { out ->
                    out.field(TAG)
                    out.field(record.profileId)
                    out.writeLong(record.profileCreatedAtMs)
                    out.field(record.incarnationUuid)
                    out.field(record.requestUuid)
                    out.field(record.initialRole)
                    out.field(record.databasePath)
                    out.writeLong(record.databaseDevice)
                    out.writeLong(record.databaseInode)
                    out.field(record.pendingRecordPath)
                    out.field(record.committedRecordPath)
                    out.field(record.pendingSha256)
                    out.field(record.committedSha256)
                }
                buffer.toByteArray()
            }
            if (raw.size !in 1..MAX_RAW_BYTES) null
            else (PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw))
                .takeIf { it.length <= MAX_ENCODED_CHARS }
        } catch (_: Exception) { null }
    }

    fun decode(value: String): FreshQualifiedPublicationRecord? {
        if (value.length !in (PREFIX.length + 1)..MAX_ENCODED_CHARS || !value.startsWith(PREFIX)) return null
        return try {
            val raw = Base64.getUrlDecoder().decode(value.removePrefix(PREFIX))
            if (raw.size !in 1..MAX_RAW_BYTES) return null
            val record = DataInputStream(ByteArrayInputStream(raw)).use { input ->
                if (input.field() != TAG) return null
                val result = FreshQualifiedPublicationRecord(
                    input.field(), input.readLong(), input.field(), input.field(), input.field(),
                    input.field(), input.readLong(), input.readLong(), input.field(), input.field(),
                    input.field(), input.field(),
                )
                if (input.read() != -1) return null
                result
            }
            // Exact canonical base64, no padding, extra bytes or alternate field
            // spellings. This also reapplies every structural validation.
            record.takeIf { encode(it) == value }
        } catch (_: Exception) { null }
    }

    private fun valid(r: FreshQualifiedPublicationRecord): Boolean {
        if (r.profileId != LearnerProfile.DEFAULT_PROFILE_ID ||
            r.profileCreatedAtMs !in 1L..MAX_QUALIFIED_STORE_CREATION_MS ||
            !uuid(r.incarnationUuid) || !uuid(r.requestUuid) || r.incarnationUuid == r.requestUuid ||
            ProfileKind.entries.none { it.code == r.initialRole } ||
            r.databaseInode == 0L || !hashPattern.matches(r.pendingSha256) ||
            !hashPattern.matches(r.committedSha256) ||
            !absolute(r.databasePath) || !absolute(r.pendingRecordPath) || !absolute(r.committedRecordPath)
        ) return false
        val root = File(r.pendingRecordPath).parentFile ?: return false
        val reserved = File(root, "qualified-new-" + r.incarnationUuid)
        return File(root, "qualified-registration.pending").path == r.pendingRecordPath &&
            File(root, "qualified-registration.binding").path == r.committedRecordPath &&
            File(reserved, UserDatabase.dbFileName(r.profileId)).path == r.databasePath
    }

    private fun uuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    private fun absolute(value: String): Boolean =
        value.startsWith(File.separator) && value.length > 1 && File(value).path == value &&
            value.removePrefix(File.separator).split(File.separator).all { it.isNotEmpty() && it != "." && it != ".." }

    private fun DataOutputStream.field(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > FIELD_BYTES || value.contains('\u0000') ||
            bytes.toString(Charsets.UTF_8) != value) throw IOException("invalid publication field")
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.field(): String {
        val size = readInt()
        if (size !in 0..FIELD_BYTES) throw IOException("invalid publication field size")
        val bytes = ByteArray(size).also { readFully(it) }
        val value = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        if (value.contains('\u0000') || !value.toByteArray(Charsets.UTF_8).contentEquals(bytes)) {
            throw IOException("invalid publication field")
        }
        return value
    }
}

/**
 * Read-only verification of a retained successful result's exact original
 * intent, startup visit and real marker/path bytes. Called by the one
 * Settings publication method ONLY after consuming the producer capability.
 * This method returns raw candidate data, never a published expectation.
 */
internal object FreshQualifiedPublication {
    internal suspend fun verifyRetained(
        context: Context,
        frame: FreshQualifiedPristineFrame,
        binding: FreshCommittedQualifiedStoreBinding,
        source: FreshQualifiedPristineSource,
        verifyClosedImage: suspend () -> Boolean,
    ): FreshQualifiedPublicationRecord? {
        val origin = frame.publicationOrigin ?: return null
        if (origin.visit !== frame.startupVisit || origin.intent !== frame.intent ||
            !origin.visit.isActive() || !frame.rawEmpty() ||
            binding.registration.slot != 1 || binding.registration.profileId != frame.intent.profileId ||
            binding.registration.profileCreatedAtMs != frame.intent.createdAtMs ||
            binding.registration.incarnationUuid != frame.intent.incarnationUuid
        ) return null

        suspend fun current(): Boolean {
            currentCoroutineContext().ensureActive()
            return origin.visit.isActive() && source.readCurrentPreOpenFrame()?.matches(frame) == true &&
                origin.visit.isActive()
        }

        suspend fun inspect(): FreshDecodedBinding? = withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            FreshQualifiedBindingReader.inspectRetainedSuccess(context, frame.configuration, binding)
        }

        return try {
            if (!verifyClosedImage() || !current()) return null
            val first = inspect() ?: return null
            if (!verifyClosedImage()) return null
            val pending = first.pending
            if (pending.requestUuid != frame.intent.requestUuid || pending.incarnationUuid != frame.intent.incarnationUuid ||
                pending.profileId != frame.intent.profileId || pending.createdAtMs != frame.intent.createdAtMs ||
                pending.initialRole != frame.intent.kind.code || pending.databasePath != binding.databasePath ||
                first.databaseDevice != binding.databaseDevice || first.databaseInode != binding.databaseInode ||
                first.pendingSha256 != binding.pendingSha256 || first.committedSha256 != binding.committedSha256
            ) return null
            // Last raw startup callback is followed by the exact marker/path
            // check, not the reverse. No IO while the Settings fence is held.
            if (!verifyClosedImage() || !current() || inspect() != first ||
                !verifyClosedImage() || !origin.visit.isActive()
            ) return null
            currentCoroutineContext().ensureActive()
            FreshQualifiedPublicationRecord(
                pending.profileId, pending.createdAtMs, pending.incarnationUuid, pending.requestUuid,
                pending.initialRole, binding.databasePath, binding.databaseDevice, binding.databaseInode,
                binding.pendingRecordPath, binding.committedRecordPath, binding.pendingSha256, binding.committedSha256,
            ).takeIf { FreshQualifiedPublicationCodec.encode(it) != null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}
