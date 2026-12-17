package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.domain.model.TodayLearningSlot

/** Rebase callbacks from one frame onto the latest edits, never across a review boundary. */
internal fun TodayLearningSlot.previewEdit(
    rendered: TodayLearningSlot,
    edit: (TodayLearningSlot) -> TodayLearningSlot,
): TodayLearningSlot {
    if (key != rendered.key || submission != rendered.submission || score != rendered.score ||
        probeResponse != rendered.probeResponse || answers["text"] != rendered.answers["text"]
    ) return this
    return edit(this)
}
