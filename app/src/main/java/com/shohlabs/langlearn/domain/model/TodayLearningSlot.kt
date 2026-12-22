package com.shohlabs.langlearn.domain.model

/** Storage must look up the complete key before applying an edit. */
data class LearningSlotKey(val profileId: String, val fixtureId: String) {
    init {
        require(profileId.isNotBlank() && fixtureId.isNotBlank())
    }

    companion object {
        /** Unambiguous key scoped by `(profileId, candidateId, revision)`. */
        fun forCandidate(profileId: String, candidateId: String, revision: String): LearningSlotKey {
            require(candidateId.isNotBlank() && revision.isNotBlank())
            return LearningSlotKey(profileId, "${candidateId.length}:$candidateId:${revision.length}:$revision")
        }
    }
}

/** One offline text slot. All times are epoch milliseconds supplied by the caller. */
data class TodayLearningSlot(
    val key: LearningSlotKey,
    val draft: String = "",
    val answers: Map<String, Int> = emptyMap(),
    val submission: Submission? = null,
    val score: Int? = null,
    val probeResponse: String? = null,
) {
    enum class Next { RESUME, GUIDED, RETRY, CONTINUE, RETRIEVE }

    data class Submission(val firstAttempt: String, val submittedAt: Long) {
        init {
            require(firstAttempt.isNotBlank())
        }

        val probeDueAt: Long = Math.addExact(submittedAt, 7L * 24 * 60 * 60 * 1000)
    }

    init {
        require(score == null || (submission != null && score in 0..2))
        require(probeResponse == null || (score != null && probeResponse.isNotBlank()))
    }

    fun edit(text: String, selections: Map<String, Int> = answers): TodayLearningSlot =
        copy(draft = text, answers = selections.toMap())

    /** Reveal the checklist and model only after the first unaided submission. */
    val canReview: Boolean get() = submission != null

    fun submitFirst(now: Long): TodayLearningSlot =
        if (submission != null || draft.isBlank()) this
        else copy(submission = Submission(draft, now))

    fun selfCheck(score: Int): TodayLearningSlot {
        require(score in 0..2)
        if (!canReview || this.score != null) return this
        return copy(score = score)
    }

    fun next(now: Long): Next {
        val first = submission ?: return Next.RESUME
        if (score == null) return Next.RESUME
        return when {
            probeResponse != null -> Next.CONTINUE
            now >= first.probeDueAt -> Next.RETRIEVE
            score == 0 -> Next.GUIDED
            score == 1 -> Next.RETRY
            else -> Next.CONTINUE
        }
    }

    fun submitProbe(response: String, now: Long): TodayLearningSlot =
        if (next(now) == Next.RETRIEVE && response.isNotBlank()) copy(probeResponse = response)
        else this
}
