package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.TodayLearningSlot

/** Lengths count UTF-16 code units so arbitrary learner text needs no escaping. */
internal object TodayLearningSlotCodec {
    fun prefix(profileId: String) = "today_slot_v1_${profileId.length}:$profileId:"
    fun name(key: LearningSlotKey) = prefix(key.profileId) + key.fixtureId

    fun encode(slot: TodayLearningSlot): String = buildString {
        fun field(value: String) {
            append(value.length).append(':').append(value)
        }
        field(name(slot.key))
        field(slot.draft)
        field(slot.answers.size.toString())
        slot.answers.forEach { (id, answer) ->
            field(id)
            field(answer.toString())
        }
        field(slot.submission?.firstAttempt.orEmpty())
        field(slot.submission?.submittedAt?.toString().orEmpty())
        field(slot.score?.toString().orEmpty())
        field(slot.probeResponse.orEmpty())
    }

    fun decode(key: LearningSlotKey, raw: String): TodayLearningSlot? {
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
            require(field() == name(key))
            val draft = field()
            val count = field().toInt()
            require(count >= 0)
            val answers = mutableMapOf<String, Int>()
            repeat(count) {
                require(answers.put(field(), field().toInt()) == null)
            }
            val attempt = field()
            val timestamp = field()
            val submission = if (timestamp.isEmpty()) {
                require(attempt.isEmpty())
                null
            } else {
                TodayLearningSlot.Submission(attempt, timestamp.toLong())
            }
            val score = field().takeIf { it.isNotEmpty() }?.toInt()
            val response = field().ifEmpty { null }
            require(offset == raw.length)
            TodayLearningSlot(key, draft, answers, submission, score, response)
                .takeIf { encode(it) == raw }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ArithmeticException) {
            // A corrupt timestamp can overflow the domain's seven-day deadline.
            null
        }
    }
}
