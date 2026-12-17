package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import org.junit.Test

class TodayLearningSlotCodecTest {
    private val key = LearningSlotKey("a:b", "c")
    private val codec = TodayLearningSlotCodec
    private val empty = TodayLearningSlot(key)
    private val pending = empty.edit("first:\n🌱", mapOf("q:1" to 2, "" to 0))
    private val submitted = pending.submitFirst(1234).edit("revision")
    private val checked = submitted.selfCheck(1)
    private val due = 604_801_234L

    @Test
    fun restartPreservesEveryStageAndOriginalDeadline() {
        for (slot in listOf(empty, pending, submitted, checked, checked.submitProbe("done", due))) {
            check(codec.decode(key, codec.encode(slot)) == slot)
        }
        val restored = checkNotNull(codec.decode(key, codec.encode(checked))).submitFirst(due)
        check(restored.submission == submitted.submission)
        check(restored.next(due - 1) == TodayLearningSlot.Next.RETRY)
        check(restored.next(due) == TodayLearningSlot.Next.RETRIEVE)
    }

    @Test
    fun ambiguousSeparatorsAndMisplacedRecordsCannotCrossScopes() {
        for (other in listOf(LearningSlotKey("a", "b:c"), key.copy(profileId = "a"), key.copy(fixtureId = "d"))) {
            check(codec.name(key) != codec.name(other))
            check(codec.decode(other, codec.encode(checked)) == null)
        }
        check(!codec.name(key).startsWith(codec.prefix("a")))
    }

    @Test
    fun validEmptyRecordIsDistinctFromUnknownOrMalformedData() {
        val raw = codec.encode(empty)
        check(codec.decode(key, raw) == empty)
        check(codec.decode(key, raw.replace("slot_v1", "slot_v2")) == null)
        check(codec.decode(key, "0$raw") == null)
    }

    @Test
    fun truncatedOverflowAndInvalidDomainValuesAreRejected() {
        val raw = codec.encode(checked)
        for (end in raw.indices) check(codec.decode(key, raw.take(end)) == null)
        for (bad in listOf("x:", "2147483647:", raw + "!", raw.replace("4:1234", "19:${Long.MAX_VALUE}"),
            raw.dropLast(5) + "1:90:")) {
            check(codec.decode(key, bad) == null)
        }
    }
}
