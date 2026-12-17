package com.shohlabs.langlearn.domain.model

internal object LookupToUseNextStep {
    enum class Source { SAVED, REVIEWED_STARTER }
    enum class Action { NONE, REVIEWED_STARTER, AUTHENTIC_TASK, RECALL, DELAYED_RECALL }

    // Inputs are supplied only after the active learner's target and task references resolve.
    data class Target(val id: String, val source: Source, val approved: Boolean)

    data class Snapshot(
        val target: Target?,
        val nowMs: Long,
        val delayedDueAtMs: Long? = null,
        val recallDueAtMs: Long? = null,
        val authenticTaskReady: Boolean = false,
    )

    data class Decision(val action: Action, val targetId: String?, val reasonTg: String)

    fun select(state: Snapshot): Decision {
        val target = state.target
        if (target == null || !target.approved || target.id.isBlank() || state.nowMs <= 0L) {
            return Decision(Action.NONE, null, "Ҳоло маводи тасдиқшуда барои оғоз нест.")
        }
        fun due(at: Long?) = at != null && at in 1L..state.nowMs
        val saved = target.source == Source.SAVED
        return when {
            saved && due(state.delayedDueAtMs) ->
                Decision(Action.DELAYED_RECALL, target.id, "Вақти санҷиши дертар расид.")
            saved && due(state.recallDueAtMs) ->
                Decision(Action.RECALL, target.id, "Вақти ба ёд овардани калима расид.")
            state.authenticTaskReady ->
                Decision(Action.AUTHENTIC_TASK, target.id, "Калимаро дар матн истифода баред.")
            !saved ->
                Decision(Action.REVIEWED_STARTER, target.id, "Маводи санҷидашуда барои оғоз омода аст.")
            else ->
                Decision(Action.NONE, null, "Ҳоло барои ин калима машқи омода нест.")
        }
    }
}
