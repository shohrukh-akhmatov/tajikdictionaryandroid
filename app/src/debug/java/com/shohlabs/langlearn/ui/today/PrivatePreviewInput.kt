package com.shohlabs.langlearn.ui.today

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** Loading is not evidence that synthetic fallback is appropriate. */
internal sealed interface PrivatePreviewLoad<out T> {
    data object Loading : PrivatePreviewLoad<Nothing>
    data object Absent : PrivatePreviewLoad<Nothing>
    data class Available<T>(val candidate: T) : PrivatePreviewLoad<T>

    companion object {
        fun <T : Any> resolved(candidate: T?): PrivatePreviewLoad<T> =
            candidate?.let(::Available) ?: Absent
    }
}

/** Uses the Debug-only token; this is not a persistent authorization. */
internal data class PrivateTodayRoute(val profileId: String, val revision: String, val activationToken: Any) {
    fun permits(activeProfileId: String?, isChild: Boolean, loadedRevision: String?): Boolean =
        !isChild && activeProfileId == profileId && loadedRevision == revision &&
            profileId.isNotBlank() && revision.isNotBlank()
}

/** Rejected edits do not silently truncate or overwrite the last valid draft. */
internal data class PrivatePreviewDraft(val text: String = "", val overLimit: Boolean = false) {
    fun edit(candidate: String): PrivatePreviewDraft =
        if (candidate.length <= PrivateFirstResponse.MAX_UTF16_UNITS) PrivatePreviewDraft(candidate)
        else copy(overLimit = true)
}

/** One dialog lifetime; never durable or shared with the synthetic or release learning flow. */
internal class PrivatePreviewAttempt private constructor(
    val session: Any,
    val draft: PrivatePreviewDraft,
    val response: PrivateFirstResponse,
) {
    fun edit(text: String): PrivatePreviewAttempt =
        if (response.submitted == null) PrivatePreviewAttempt(session, draft.edit(text), response) else this

    fun submit(): PrivatePreviewAttempt {
        if (draft.overLimit) return this
        val next = response.submit(draft.text)
        return if (next === response) this else PrivatePreviewAttempt(session, PrivatePreviewDraft(), next)
    }

    fun <T : Any> requestReview(review: T?): PrivatePreviewAttempt {
        val next = response.requestReview(review)
        return if (next === response) this else PrivatePreviewAttempt(session, draft, next)
    }

    companion object {
        fun open(retainedCommit: String? = null) = PrivatePreviewAttempt(
            Any(), PrivatePreviewDraft(), PrivateFirstResponse.empty().submit(retainedCommit.orEmpty()),
        )

        // The transform must execute against the current live attempt, not a rendered snapshot.
        fun update(
            current: PrivatePreviewAttempt?,
            expectedSession: Any,
            transform: (PrivatePreviewAttempt) -> PrivatePreviewAttempt?,
        ): PrivatePreviewAttempt? =
            if (current != null && current.session === expectedSession) transform(current) else current
    }
}

/** The Explore owner outlives its lazy item, but never the current Debug activation. */
internal class PrivatePreviewCommitMemory {
    private var closed = false
    private var route: PrivateTodayRoute? = null
    private var item: Any? = null
    private var committed: String? = null

    fun attach(route: PrivateTodayRoute, item: Any) {
        if (closed) return
        if (this.route != route) committed = null
        this.route = route
        this.item = item
    }

    fun detach(item: Any) {
        if (this.item === item) this.item = null
    }

    fun isCurrent(route: PrivateTodayRoute, item: Any): Boolean =
        !closed && this.route == route && this.item === item

    fun first(route: PrivateTodayRoute, item: Any): String? =
        if (isCurrent(route, item)) committed else null

    fun commit(route: PrivateTodayRoute, item: Any, original: String): Boolean {
        if (!isCurrent(route, item) || committed != null || !PrivateFirstResponse.canSubmit(original)) return false
        committed = original
        return true
    }

    fun clearAndClose() {
        closed = true
        route = null
        item = null
        committed = null
    }
}

internal fun InputStream.readPrivatePreviewVerified(maxBytes: Int, sha256: String): ByteArray? {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (result.size() + count > maxBytes) return null
        result.write(buffer, 0, count)
    }
    val bytes = result.toByteArray()
    val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    return bytes.takeIf { actual == sha256 }
}
