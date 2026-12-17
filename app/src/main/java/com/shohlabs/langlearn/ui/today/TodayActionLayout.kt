package com.shohlabs.langlearn.ui.today

/** Expand already-stacked targets within constrained Today content or with enlarged text. */
internal fun todayActionsUseFullWidth(widthDp: Float, fontScale: Float): Boolean =
    widthDp < 360f || fontScale >= 1.3f
