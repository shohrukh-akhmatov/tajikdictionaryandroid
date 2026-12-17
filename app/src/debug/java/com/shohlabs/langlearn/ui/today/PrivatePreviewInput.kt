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
