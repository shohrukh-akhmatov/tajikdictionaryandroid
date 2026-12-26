package com.shohlabs.langlearn.data.cloud

/** A cached SDK token is usable only when it still has the required transport margin. */
internal fun usableAppCheckToken(
    token: String?, expiresAtMs: Long, nowMs: Long, minimumValidityMs: Long,
): String? = token?.takeIf {
    it.isNotBlank() && nowMs > 0L && minimumValidityMs >= 0L &&
        expiresAtMs > nowMs && expiresAtMs - nowMs > minimumValidityMs
}
