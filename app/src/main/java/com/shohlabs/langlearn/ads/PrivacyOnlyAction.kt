package com.shohlabs.langlearn.ads

internal enum class PrivacyOnlyAction { CONSENT_FORM, PRIVACY_OPTIONS, NOT_REQUIRED, UNAVAILABLE }
internal enum class PrivacyOptionsStatus { REQUIRED, NOT_REQUIRED, UNKNOWN }

/** No options/status assumption from a missing or unknown fresh UMP answer. */
internal fun privacyOnlyNextAction(
    consentRequired: Boolean, consentKnown: Boolean, privacyOptions: PrivacyOptionsStatus,
): PrivacyOnlyAction = when {
    !consentKnown -> PrivacyOnlyAction.UNAVAILABLE
    consentRequired -> PrivacyOnlyAction.CONSENT_FORM
    privacyOptions == PrivacyOptionsStatus.REQUIRED -> PrivacyOnlyAction.PRIVACY_OPTIONS
    privacyOptions == PrivacyOptionsStatus.NOT_REQUIRED -> PrivacyOnlyAction.NOT_REQUIRED
    else -> PrivacyOnlyAction.UNAVAILABLE
}

/** Main-thread-only mounted Settings action identity. Retired tickets never revive. */
internal class PrivacyOnlyVisit {
    private var active: Any? = null
    fun begin(): Any = Any().also { active = it }
    fun current(ticket: Any): Boolean = active === ticket
    fun retire() { active = null }
    fun finish(ticket: Any): Boolean {
        if (!current(ticket)) return false
        retire()
        return true
    }
}
