package com.shohlabs.langlearn.ads

/**
 * The IAB TCF strings UMP stores, translated into each network's own privacy switch.
 * Do not infer consent from malformed preferences or manufacture CMP signals.
 */
internal data class TcfConsentSignals(
    val gdprApplies: Int?,
    val purposeConsents: String?,
    val additionalConsent: String?,
) {
    fun allowsStorage(consentNotRequired: Boolean): Boolean = when (gdprApplies) {
        0 -> true
        1 -> !consentNotRequired && purposeConsents.hasConsentFor(1)
        null -> consentNotRequired
        else -> false
    }

    fun allowsYandex(consentNotRequired: Boolean): Boolean {
        if (!allowsStorage(consentNotRequired)) return false
        if (gdprApplies != 1) return consentNotRequired
        return additionalConsent.hasAdditionalConsentFor(YANDEX_ADDITIONAL_CONSENT_ID)
    }

    /**
     * Personalized ads need TCF purposes 3 and 4 (build/select a personalized ads profile) on top of
     * purpose 1 storage. With storage consent but neither or only one personalization purpose, request
     * non-personalized treatment; actual eligibility depends on the SDK and CMP.
     */
    fun allowsPersonalization(consentNotRequired: Boolean): Boolean {
        if (gdprApplies != 1) return allowsStorage(consentNotRequired) && consentNotRequired
        return allowsStorage(consentNotRequired) &&
            purposeConsents.hasConsentFor(3) &&
            purposeConsents.hasConsentFor(4)
    }

    private fun String?.hasConsentFor(oneBasedId: Int): Boolean =
        this != null && length >= oneBasedId && all { it == '0' || it == '1' } && this[oneBasedId - 1] == '1'

    private fun String?.hasAdditionalConsentFor(vendorId: Int): Boolean {
        val fields = this?.split('~') ?: return false
        val consented = when {
            fields.size == 2 && fields[0] == "1" -> fields[1].positiveVendorIds()
            fields.size == 3 && fields[0] == "2" -> {
                val disclosed = fields[2]
                if (disclosed != "dv" && !disclosed.startsWith("dv.")) return false
                if (disclosed != "dv" && disclosed.removePrefix("dv.").positiveVendorIds() == null) return false
                fields[1].positiveVendorIds()
            }
            else -> null
        } ?: return false
        return vendorId in consented
    }

    private fun String.positiveVendorIds(): List<Int>? {
        if (isEmpty()) return emptyList()
        return split('.').map {
            if (it.isEmpty() || it.any { ch -> ch !in '0'..'9' }) return null
            it.toIntOrNull()?.takeIf { id -> id > 0 } ?: return null
        }
    }

    companion object {
        /** Only actual absence may use the fresh UMP NOT_REQUIRED fallback. */
        fun fromStoredValues(values: Map<String, *>): TcfConsentSignals {
            val key = "IABTCF_gdprApplies"
            val gdpr = if (!values.containsKey(key)) null else when (val value = values[key]) {
                0, "0" -> 0
                1, "1" -> 1
                else -> -1
            }
            return TcfConsentSignals(
                gdpr,
                values["IABTCF_PurposeConsents"] as? String,
                values["IABTCF_AddtlConsent"] as? String,
            )
        }

        // Yandex's Google Additional Consent ID, not an IAB GVL vendor ID.
        private const val YANDEX_ADDITIONAL_CONSENT_ID = 1033
    }
}
