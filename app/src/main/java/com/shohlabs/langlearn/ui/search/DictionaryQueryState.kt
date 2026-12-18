package com.shohlabs.langlearn.ui.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal fun interface PrivateLookupFocus {
    fun requestIfCurrent(focus: () -> Unit): Boolean
}

/** Owns the query edited by the main-thread search and launch callbacks. */
internal class DictionaryQueryState(initialQuery: String) {
    private val mutable = MutableStateFlow(initialQuery)
    val query: StateFlow<String> = mutable
    private var activation = Any()

    fun replace(value: String) {
        replaceAndCapture(value)
    }

    fun append(ch: Char) {
        replace(mutable.value + ch)
    }

    private fun replaceAndCapture(value: String): Any {
        if (mutable.value == value) return activation
        val next = Any()
        activation = next
        mutable.value = value
        return next
    }

    fun clearForPrivateToday(request: PrivateLookupFocus): PrivateLookupFocus {
        val cleared = replaceAndCapture("")
        return PrivateLookupFocus { focus ->
            var focused = false
            val authorized = request.requestIfCurrent {
                // Check at the actual scroll, inside the existing profile and mode guard.
                if (activation === cleared && mutable.value.isEmpty()) {
                    focus()
                    focused = true
                }
            }
            authorized && focused
        }
    }
}
