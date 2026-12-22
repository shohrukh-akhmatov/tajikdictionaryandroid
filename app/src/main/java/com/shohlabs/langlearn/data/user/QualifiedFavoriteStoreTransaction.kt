package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language

/**
 * Explicit, not inferred, local registration authority. There is deliberately
 * no current app route that obtains ExistingVerified by reading the singleton
 * after a restore: that reauthorization/lifecycle contract remains held.
 */
internal sealed interface QualifiedFavoriteRegistration {
    val incarnationUuid: String
    data class NewLocal(override val incarnationUuid: String) : QualifiedFavoriteRegistration
    data class ExistingVerified(override val incarnationUuid: String) : QualifiedFavoriteRegistration
}

internal data class RenderedQualifiedFavoriteEntry(
    val identity: Q.Identity,
    val lang: String,
    val headword: String,
    val preview: String,
    val previewTarget: String,
)

/** Frozen rendered state and explicitly assigned immutable operation UUID. */
internal data class QualifiedFavoriteStorageInput(
    val registration: QualifiedFavoriteRegistration,
    val rendered: RenderedQualifiedFavoriteEntry,
    val expectedState: QualifiedFavoriteStateEntity?,
    val operationId: String,
    val kind: Q.Kind,
    val occurredAtMs: Long,
)

internal enum class QualifiedFavoriteDenial {
    OWNER_UNREGISTERED, OWNER_OR_SOURCE_STALE, REGISTRATION, LEGACY_UNRESOLVED, CONFLICT, INVALID,
}

internal sealed interface QualifiedFavoriteOutcome {
    data class Denied(val reason: QualifiedFavoriteDenial) : QualifiedFavoriteOutcome
    data class Unknown(val operationId: String) : QualifiedFavoriteOutcome
    data class Committed(
        val registration: QualifiedLearnerIncarnationEntity,
        val operation: QualifiedFavoriteOperationEntity,
        val state: QualifiedFavoriteStateEntity,
    ) : QualifiedFavoriteOutcome
}

private fun QualifiedFavoriteOperationEntity.identity() = Q.Identity(packageSha256, entryId, rowFingerprint)
private fun QualifiedFavoriteOperationEntity.snapshot() = Q.Snapshot(lang, headword, preview, previewTarget, addedAtMs)
private fun QualifiedFavoriteOperationEntity.operation(): Q.Operation? {
    val parsedKind = Q.Kind.entries.firstOrNull { it.wire == kind } ?: return null
    return Q.Operation(operationId, parentOperationId, parsedKind, identity(), snapshot(), occurredAtMs)
}
private fun QualifiedFavoriteStateEntity.identity() = Q.Identity(packageSha256, entryId, rowFingerprint)
private fun QualifiedFavoriteStateEntity.snapshot() = Q.Snapshot(lang, headword, preview, previewTarget, addedAtMs)

private fun Q.Operation.toEntity(owner: String) = QualifiedFavoriteOperationEntity(
    operationId, owner, parentOperationId, kind.wire,
    identity.packageSha256, identity.entryId, identity.rowFingerprint,
    snapshot.lang, snapshot.headword, snapshot.preview, snapshot.previewTarget,
    snapshot.addedAtMs, occurredAtMs,
)

private fun QualifiedFavoriteOperationEntity.toState() = QualifiedFavoriteStateEntity(
    learnerIncarnationUuid, packageSha256, entryId, rowFingerprint, operationId, kind,
    lang, headword, preview, previewTarget, addedAtMs,
)

/** TranslationTarget alone returns the base even for an out-of-pair source. */
internal fun qualifiedFavoriteDirectionMatches(
    mode: DictionaryMode, source: Language, target: Language,
): Boolean = source in mode.languages && target in mode.languages && source != target &&
    mode.translationTarget(source) == target

/**
 * Actual local-storage mutation, called only inside the captured registered
 * learner's Room transaction under the owner/legacy Settings fence. It never
 * reads or mutates DataStore or dictionary files. The caller verifies raw
 * same-package/rendered evidence and legacy raw tombstones before admission.
 * No current app route may call this as a substitute for those proofs.
 */
internal object QualifiedFavoriteStoreTransaction {
    /**
     * Same captured store, exact durable op/tip/registration and no newly
     * unresolved inbox or legacy favorite. Called inside a read transaction
     * before the final current owner/visit/package acknowledgement.
     */
    suspend fun matchesCommittedReadback(
        database: UserDatabase, committed: QualifiedFavoriteOutcome.Committed,
    ): Boolean {
        val dao = database.qualifiedFavorites()
        return dao.inboxCount() == 0 &&
            dao.registrations() == listOf(committed.registration) &&
            dao.operation(committed.operation.operationId) == committed.operation &&
            dao.state(committed.registration.incarnationUuid, committed.operation.packageSha256,
                committed.operation.entryId, committed.operation.rowFingerprint) == committed.state &&
            database.favorites().get(committed.operation.entryId) == null
    }

    suspend fun apply(
        database: UserDatabase,
        profileId: String, profileCreatedAtMs: Long, registered: Boolean,
        input: QualifiedFavoriteStorageInput,
    ): QualifiedFavoriteOutcome {
        fun deny(reason: QualifiedFavoriteDenial) = QualifiedFavoriteOutcome.Denied(reason)
        if (!registered || profileId.isBlank() || profileCreatedAtMs <= 0L)
            return deny(QualifiedFavoriteDenial.OWNER_UNREGISTERED)
        val dao = database.qualifiedFavorites()
        val registrations = dao.registrations()
        val operations = dao.allOperations()
        val states = dao.allStates()
        val inboxCount = dao.inboxCount()
        if (operations.size > Q.MAX_OPERATIONS || states.size > Q.MAX_OPERATIONS)
            return deny(QualifiedFavoriteDenial.INVALID)
        if (registrations.size > 1 || registrations.any { it.slot != 1 })
            return deny(QualifiedFavoriteDenial.REGISTRATION)
        val oldRegistration = registrations.singleOrNull()
        val requestUuid = input.registration.incarnationUuid
        val registration = when (input.registration) {
            is QualifiedFavoriteRegistration.NewLocal -> {
                if (oldRegistration != null || operations.isNotEmpty() || states.isNotEmpty() || inboxCount != 0 ||
                    input.expectedState != null || input.kind != Q.Kind.SAVE
                ) return deny(QualifiedFavoriteDenial.REGISTRATION)
                // The actual user/owner authorization for new original local UUID
                // is a separate held route. Not a migration-time backfill.
                QualifiedLearnerIncarnationEntity(1, profileId, profileCreatedAtMs, requestUuid)
            }
            is QualifiedFavoriteRegistration.ExistingVerified -> {
                if (oldRegistration == null || oldRegistration.incarnationUuid != requestUuid ||
                    oldRegistration.profileId != profileId || oldRegistration.profileCreatedAtMs != profileCreatedAtMs
                ) return deny(QualifiedFavoriteDenial.REGISTRATION)
                oldRegistration
            }
        }
        if (inboxCount != 0) return deny(QualifiedFavoriteDenial.LEGACY_UNRESOLVED)
        val identity = input.rendered.identity
        // Numeric legacy favorite collision is unresolved even if its old label
        // happens to match. The legacy row is read only as a collision; never bound, updated or deleted.
        if (database.favorites().get(identity.entryId) != null)
            return deny(QualifiedFavoriteDenial.LEGACY_UNRESOLVED)
        if (operations.any { it.learnerIncarnationUuid != requestUuid } ||
            states.any { it.learnerIncarnationUuid != requestUuid })
            return deny(QualifiedFavoriteDenial.REGISTRATION)
        if (operations.any { it.entryId == identity.entryId && it.identity() != identity } ||
            states.any { it.entryId == identity.entryId && it.identity() != identity })
            return deny(QualifiedFavoriteDenial.CONFLICT)
        val byId = operations.associateBy { it.operationId }
        if (byId.size != operations.size || input.operationId in byId)
            return deny(QualifiedFavoriteDenial.CONFLICT)
        // A local-only journal must have a complete chain and exact matching
        // materialized tip for EVERY existing qualified identity. Corruption is
        // held; no guessed winner, repair, imported missing parent, or pruning.
        val groups = operations.groupBy { it.identity() }
        val stateByIdentity = states.associateBy { it.identity() }
        if (stateByIdentity.size != states.size || stateByIdentity.keys != groups.keys ||
            operations.any { it.parentOperationId != null && it.parentOperationId !in byId })
            return deny(QualifiedFavoriteDenial.CONFLICT)
        val referencedParents = operations.mapNotNull { it.parentOperationId }.toSet()
        for ((key, chain) in groups) {
            val tips = chain.filter { it.operationId !in referencedParents }
            if (chain.count { it.parentOperationId == null } != 1 || tips.size != 1 ||
                stateByIdentity[key] != tips.single().toState()
            ) return deny(QualifiedFavoriteDenial.CONFLICT)
        }
        val current = stateByIdentity[identity]
        if (current != input.expectedState) return deny(QualifiedFavoriteDenial.CONFLICT)
        // A delete preserves the original saved snapshot, but the current
        // rendered raw proof must independently be a valid nonblank v3 display.
        // Reuse the common codec rather than a second Unicode/text policy.
        if (input.kind == Q.Kind.DELETE) {
            val shown = input.rendered
            val displayCheck = Q.Operation(input.operationId, null, Q.Kind.SAVE, identity,
                Q.Snapshot(shown.lang, shown.headword, shown.preview, shown.previewTarget, input.occurredAtMs),
                input.occurredAtMs)
            try { Q.encode(Q.Envelope(requestUuid, listOf(displayCheck), emptyList())) }
            catch (_: IllegalArgumentException) { return deny(QualifiedFavoriteDenial.INVALID) }
        }
        val snapshot = when (input.kind) {
            Q.Kind.SAVE -> {
                if (current != null && current.kind != Q.Kind.DELETE.wire)
                    return deny(QualifiedFavoriteDenial.CONFLICT)
                val rendered = input.rendered
                Q.Snapshot(rendered.lang, rendered.headword, rendered.preview, rendered.previewTarget, input.occurredAtMs)
            }
            Q.Kind.DELETE -> {
                // Preserve the exact saved snapshot and original addedAt,
                // not an updated/different displayed translation on removal.
                if (current == null || current.kind != Q.Kind.SAVE.wire) return deny(QualifiedFavoriteDenial.CONFLICT)
                current.snapshot()
            }
        }
        val operation = Q.Operation(
            input.operationId, current?.tipOperationId, input.kind, identity, snapshot, input.occurredAtMs,
        )
        val prior = operations.map { it.operation() ?: return deny(QualifiedFavoriteDenial.INVALID) }
        // Validate exact common v3 wire bounds, UUIDs, strict UTF-8, graph
        // parent identity/alternation and byte-exact deletion. Never truncate
        // history to satisfy capacity. No old backup is changed or exported.
        try { Q.encode(Q.Envelope(requestUuid, prior + operation, emptyList())) }
        catch (_: IllegalArgumentException) { return deny(QualifiedFavoriteDenial.INVALID) }

        val row = operation.toEntity(requestUuid)
        val state = row.toState()
        // No denial after the first mutation; a failed insert, materialization,
        // readback or outer commit must throw/rollback or be unknown to caller.
        if (oldRegistration == null) dao.insertRegistration(registration)
        dao.appendOperation(row)
        dao.putState(state)
        check(dao.registrations() == listOf(registration))
        check(dao.operation(row.operationId) == row)
        check(dao.state(requestUuid, identity.packageSha256, identity.entryId, identity.rowFingerprint) == state)
        return QualifiedFavoriteOutcome.Committed(registration, row, state)
    }
}
