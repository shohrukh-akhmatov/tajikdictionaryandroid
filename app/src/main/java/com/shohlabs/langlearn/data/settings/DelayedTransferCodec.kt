package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.DelayedTransfer
import com.shohlabs.langlearn.domain.model.DelayedTransferRecord

/**
 * Length-prefixed canonical codec for independent D7 delayed transfer records (`LU-04`).
 * UTF-16 code unit length prefixes avoid escaping and prevent separator collisions across scopes.
 */
internal object DelayedTransferCodec {
    fun prefix(profileId: String): String = "delayed_transfer_v1_${profileId.length}:$profileId:"

    fun name(scope: DelayedTransfer.Scope): String =
        prefix(scope.profileId) +
            "${scope.requestId.length}:${scope.requestId}:${scope.revision.length}:${scope.revision}"

    fun encode(record: DelayedTransferRecord): String = buildString {
        fun field(value: String) {
            append(value.length).append(':').append(value)
        }
        field(name(record.scope))
        field(record.firstAttemptId)
        field(record.originalContextId)
        field(record.initialQualifyingAtMs.toString())
        field(record.dueAtEpochMs.toString())
        field(record.unseenContextId)
        field(record.transferPrompt)
        field(if (record.sameSkillAndUnseenReviewed) "1" else "0")
        field(record.evidence?.originalResponse.orEmpty())
        field(record.evidence?.submittedAtMs?.toString().orEmpty())
        field(record.guidedReplays.size.toString())
        record.guidedReplays.forEach { replay ->
            field(replay.response)
            field(replay.recordedAtMs.toString())
        }
    }

    fun decode(scope: DelayedTransfer.Scope, raw: String): DelayedTransferRecord? {
        if (!scope.valid()) return null
        return try {
            var offset = 0
            fun field(): String {
                val colon = raw.indexOf(':', offset)
                require(colon > offset)
                val length = raw.substring(offset, colon).toInt()
                offset = colon + 1
                require(length in 0..(raw.length - offset))
                val start = offset
                offset += length
                return raw.substring(start, offset)
            }
            require(field() == name(scope))
            val firstAttemptId = field()
            val originalContextId = field()
            val initialQualifyingAtMs = field().toLong()
            val dueAtEpochMs = field().toLong()
            val unseenContextId = field()
            val transferPrompt = field()
            val reviewedFlag = field()
            require(reviewedFlag == "1" || reviewedFlag == "0")
            val sameSkillAndUnseenReviewed = reviewedFlag == "1"
            val evidenceResponse = field()
            val evidenceAtRaw = field()
            val evidence = if (evidenceAtRaw.isEmpty()) {
                require(evidenceResponse.isEmpty())
                null
            } else {
                DelayedTransfer.Evidence(
                    scope = scope,
                    firstAttemptId = firstAttemptId,
                    unseenContextId = unseenContextId,
                    originalResponse = evidenceResponse,
                    submittedAtMs = evidenceAtRaw.toLong(),
                )
            }
            val replayCount = field().toInt()
            require(replayCount in 0..1024)
            val guidedReplays = buildList(replayCount) {
                repeat(replayCount) {
                    val response = field()
                    val recordedAtMs = field().toLong()
                    add(DelayedTransfer.GuidedReplay(scope, unseenContextId, response, recordedAtMs))
                }
            }
            require(offset == raw.length)
            val record = DelayedTransferRecord(
                scope = scope,
                firstAttemptId = firstAttemptId,
                originalContextId = originalContextId,
                initialQualifyingAtMs = initialQualifyingAtMs,
                dueAtEpochMs = dueAtEpochMs,
                unseenContextId = unseenContextId,
                transferPrompt = transferPrompt,
                sameSkillAndUnseenReviewed = sameSkillAndUnseenReviewed,
                evidence = evidence,
                guidedReplays = guidedReplays,
            )
            record.takeIf { DelayedTransfer.fromRecord(it) != null && encode(it) == raw }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }
}
