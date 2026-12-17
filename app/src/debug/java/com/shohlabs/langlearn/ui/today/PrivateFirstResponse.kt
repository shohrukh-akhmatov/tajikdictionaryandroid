package com.shohlabs.langlearn.ui.today

/** One immutable, unaided answer in an ephemeral Debug dialog; no grades or save side effects. */
internal class PrivateFirstResponse private constructor(val submitted: String?) {
    fun submit(text: String): PrivateFirstResponse =
        if (submitted == null && canSubmit(text)) PrivateFirstResponse(text) else this

    companion object {
        const val MAX_UTF16_UNITS = 2_000
        fun empty() = PrivateFirstResponse(null)
        fun canSubmit(text: String) = text.isNotBlank() && text.length <= MAX_UTF16_UNITS
    }
}
