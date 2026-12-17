package com.shohlabs.langlearn.data.settings

/** Release has no private preview, token, or mutable activation state. */
internal object PrivatePreviewActivation {
    fun forStore(@Suppress("UNUSED_PARAMETER") store: Any): PrivatePreviewActivation = this
    fun forDictionaryModeStore(@Suppress("UNUSED_PARAMETER") store: Any): PrivatePreviewActivation = this
    fun currentTokenOrNull(): Any? = null
    fun matches(@Suppress("UNUSED_PARAMETER") token: Any?): Boolean = false
    suspend fun <T> aroundMutation(
        @Suppress("UNUSED_PARAMETER") drain: suspend () -> Unit,
        edit: suspend () -> T,
    ): T = edit()
}
