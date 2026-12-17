package com.shohlabs.langlearn.data.settings

import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Debug-only activity fence. No persisted state; clocks and profile-flow delivery are irrelevant. */
internal class PrivatePreviewActivation private constructor() {
    private val lock = Any()
    private val state = MutableStateFlow<Any?>(Any())
    val tokens: StateFlow<Any?> = state.asStateFlow()
    private var pending = 0

    /** Called before attempting a transaction; close in finally outside DataStore's lock. */
    fun beginMutation(): () -> Unit {
        synchronized(lock) {
            pending++
            state.value = null
        }
        var closed = false
        return {
            synchronized(lock) {
                if (!closed) {
                    closed = true
                    pending--
                    if (pending == 0) state.value = Any()
                }
            }
        }
    }

    /**
     * Keep original cancellation semantics. A cancelled caller may stop awaiting an edit already
     * queued by DataStore. Drain that same store with an acknowledged no-op before reopening.
     */
    suspend fun <T> aroundMutation(drain: suspend () -> Unit, edit: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        val finish = beginMutation()
        var mayReopen = true
        try {
            return edit()
        } catch (cancelled: CancellationException) {
            mayReopen = false
            try {
                withContext(NonCancellable) { drain() }
                mayReopen = true
            } catch (_: Exception) {
                // No acknowledgement: keep this store's private preview closed for the process.
            }
            throw cancelled
        } finally {
            if (mayReopen) finish()
        }
    }

    fun currentTokenOrNull(): Any? = synchronized(lock) { state.value }

    fun isCurrent(token: Any): Boolean = synchronized(lock) { state.value === token }

    fun matches(token: Any?): Boolean = token != null && isCurrent(token)

    /** Use only for bounded synchronous changes to ephemeral UI state. Never suspend here. */
    fun whileCurrent(token: Any, change: () -> Unit): Boolean = synchronized(lock) {
        if (state.value !== token) return@synchronized false
        change()
        true
    }

    companion object {
        private val registry = mutableListOf<Pair<WeakReference<Any>, PrivatePreviewActivation>>()
        private val dictionaryModeRegistry = mutableListOf<Pair<WeakReference<Any>, PrivatePreviewActivation>>()

        /** Independent SettingsRepository facades over the same authoritative store share one fence. */
        fun forStore(store: Any): PrivatePreviewActivation = forRegistry(store, registry)

        /** Mode ownership never invalidates the separate profile or learning-state fence. */
        fun forDictionaryModeStore(store: Any): PrivatePreviewActivation = forRegistry(store, dictionaryModeRegistry)

        private fun forRegistry(
            store: Any,
            entries: MutableList<Pair<WeakReference<Any>, PrivatePreviewActivation>>,
        ): PrivatePreviewActivation = synchronized(entries) {
            entries.removeAll { it.first.get() == null }
            entries.firstOrNull { it.first.get() === store }?.second
                ?: PrivatePreviewActivation().also { entries += WeakReference(store) to it }
        }
    }
}
