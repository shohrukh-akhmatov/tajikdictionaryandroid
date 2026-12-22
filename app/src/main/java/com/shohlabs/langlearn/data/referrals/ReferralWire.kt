package com.shohlabs.langlearn.data.referrals

import androidx.compose.runtime.staticCompositionLocalOf
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan

/**
 * Production default is strictly null: no live referral endpoint is enabled.
 * Mirrors backend/referrals/referral-wire-fixture.json (zero-currency 7+7 policy).
 */
internal val LocalReferralService = staticCompositionLocalOf<ReferralService?> { null }

internal interface ReferralService {
    suspend fun exchange(operation: ReferralOperation, body: ByteArray): ByteArray
}

internal enum class ReferralOperation(val wireName: String) {
    RECORD_LINK_VISIT("recordLinkVisit"),
    ATTRIBUTE_REFERRAL("attributeReferral"),
    LOOKUP_ATTRIBUTION("lookupAttribution"),
    GET_OWNER_STATUS("getOwnerStatus"),
}

internal enum class ReferralStatusKind(val wireName: String) {
    PENDING("pending"),
    GRANTED("granted"),
    EXPIRED("expired"),
    REJECTED("rejected"),
    REVERSED("reversed"),
    SUPPORT("support");

    companion object {
        fun fromWire(value: String): ReferralStatusKind? =
            entries.firstOrNull { it.wireName == value }
    }
}

internal data class ReferralStatusEntry(
    val attributionId: String,
    val role: String,
    val status: ReferralStatusKind,
    val reason: String?,
    val qualifiedCount: Int,
    val requiredCount: Int,
    val bonusDaysGranted: Int,
    val updatedAtMs: Long,
)

internal sealed interface ReferralReply {
    data object NoRewardVisit : ReferralReply
    data class Attribution(
        val status: ReferralStatusKind,
        val attributionId: String,
        val termsVersion: String,
        val expiresAtMs: Long,
    ) : ReferralReply
    data class Rejected(val reason: String) : ReferralReply
    data class OwnerStatus(
        val termsVersion: String,
        val rewardedThisMonth: Int,
        val monthlyLimit: Int,
        val bonusDaysThisYear: Int,
        val annualBonusDayLimit: Int,
        val entries: List<ReferralStatusEntry>,
    ) : ReferralReply
    data object Unknown : ReferralReply
    data object Unavailable : ReferralReply
}

internal data class ReferralAttributeRequest(
    val requestId: String,
    val inviterUid: String,
    val inviterBindingEpoch: String,
    val termsVersion: String = ReferralWire.TERMS_VERSION,
    val inviteeConsentConfirmed: Boolean,
)

/**
 * Strict ASCII flat-JSON wire codec matching backend/referrals/referral-wire-fixture.json.
 * Zero coins, zero click/install credit, exact field validation.
 */
internal object ReferralWire {
    const val TERMS_VERSION = "referrals-7plus7-v1"
    const val REQUIRED_QUALIFIED_PROMPTS = 5
    const val QUALIFY_WINDOW_DAYS = 14
    const val GRANT_DAYS = 7
    const val MONTHLY_INVITER_CAP = 5
    const val ANNUAL_BONUS_DAY_CAP = 60
    const val MAX_REPLY_BYTES = 16_384

    private val idSyntax = Regex("^[A-Za-z0-9._:-]{1,128}$")
    private val strField = Regex("\"([A-Za-z0-9_]+)\":\"([^\"]*)\"")
    private val numField = Regex("\"([A-Za-z0-9_]+)\":([0-9]+)")
    private val boolField = Regex("\"([A-Za-z0-9_]+)\":(true|false)")

    fun validId(value: String): Boolean = idSyntax.matches(value)

    fun encodeAttributeRequest(req: ReferralAttributeRequest): ByteArray? {
        if (!validId(req.requestId) || !validId(req.inviterUid) || !validId(req.inviterBindingEpoch)) return null
        if (req.termsVersion != TERMS_VERSION) return null
        val json = """{"requestId":"${req.requestId}","inviterUid":"${req.inviterUid}","inviterBindingEpoch":"${req.inviterBindingEpoch}","termsVersion":"${req.termsVersion}","inviteeConsentConfirmed":${req.inviteeConsentConfirmed}}"""
        return json.toByteArray(Charsets.US_ASCII)
    }

    fun encodeLookupRequest(requestId: String): ByteArray? {
        if (!validId(requestId)) return null
        return """{"requestId":"$requestId"}""".toByteArray(Charsets.US_ASCII)
    }

    fun decode(operation: ReferralOperation, bytes: ByteArray): ReferralReply {
        if (bytes.isEmpty() || bytes.size > MAX_REPLY_BYTES || bytes.any { it.toInt() !in 0..127 }) {
            return ReferralReply.Unknown
        }
        val text = bytes.toString(Charsets.US_ASCII)
        if (!text.startsWith("{") || !text.endsWith("}")) return ReferralReply.Unknown

        val entriesSpan = findEntriesArraySpan(text)
        val topLevelText = if (entriesSpan != null) {
            text.substring(0, entriesSpan.first) + "[]" + text.substring(entriesSpan.last + 1)
        } else {
            text
        }
        val strings = strField.findAll(topLevelText).associate { it.groupValues[1] to it.groupValues[2] }
        val numbers = numField.findAll(topLevelText).associate { it.groupValues[1] to it.groupValues[2].toLongOrNull() }
        val status = strings["status"] ?: return ReferralReply.Unknown

        return when (operation) {
            ReferralOperation.RECORD_LINK_VISIT -> {
                val bonus = numbers["bonusDays"] ?: return ReferralReply.Unknown
                if (status == "no_reward" && bonus == 0L && strings["reason"] == "visit_only_no_benefit") {
                    ReferralReply.NoRewardVisit
                } else ReferralReply.Unknown
            }
            ReferralOperation.ATTRIBUTE_REFERRAL, ReferralOperation.LOOKUP_ATTRIBUTION -> when (status) {
                "unknown" -> ReferralReply.Unknown
                "unavailable" -> ReferralReply.Unavailable
                "rejected" -> {
                    val reason = strings["reason"]?.takeIf(::validId) ?: return ReferralReply.Unknown
                    ReferralReply.Rejected(reason)
                }
                else -> {
                    val kind = ReferralStatusKind.fromWire(status) ?: return ReferralReply.Unknown
                    val attrId = strings["attributionId"]?.takeIf(::validId) ?: return ReferralReply.Unknown
                    val terms = strings["termsVersion"] ?: return ReferralReply.Unknown
                    val exp = numbers["expiresAtMs"] ?: return ReferralReply.Unknown
                    if (terms != TERMS_VERSION) ReferralReply.Unknown
                    else ReferralReply.Attribution(kind, attrId, terms, exp)
                }
            }
            ReferralOperation.GET_OWNER_STATUS -> {
                if (status == "unavailable") return ReferralReply.Unavailable
                if (status != "ok") return ReferralReply.Unknown
                val terms = strings["termsVersion"] ?: return ReferralReply.Unknown
                val monthly = numbers["rewardedThisMonth"]?.toInt() ?: return ReferralReply.Unknown
                val monthlyLimit = numbers["monthlyLimit"]?.toInt() ?: return ReferralReply.Unknown
                val annual = numbers["bonusDaysThisYear"]?.toInt() ?: return ReferralReply.Unknown
                val annualLimit = numbers["annualBonusDayLimit"]?.toInt() ?: return ReferralReply.Unknown
                if (terms != TERMS_VERSION || monthlyLimit != MONTHLY_INVITER_CAP || annualLimit != ANNUAL_BONUS_DAY_CAP) {
                    return ReferralReply.Unknown
                }
                val parsedEntries = parseStatusEntries(text, entriesSpan) ?: return ReferralReply.Unknown
                ReferralReply.OwnerStatus(terms, monthly, monthlyLimit, annual, annualLimit, parsedEntries)
            }
        }
    }

    private fun findEntriesArraySpan(json: String): IntRange? {
        val marker = Regex("\"entries\"\\s*:\\s*\\[")
        val match = marker.find(json) ?: return null
        val openBracket = match.range.last
        var depth = 0
        var inString = false
        var escaped = false
        for (i in openBracket until json.length) {
            val ch = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) return openBracket..i
                    }
                }
            }
        }
        return null
    }

    private fun parseStatusEntries(json: String, span: IntRange?): List<ReferralStatusEntry>? {
        val arraySpan = span ?: return null
        val body = json.substring(arraySpan.first + 1, arraySpan.last).trim()
        if (body.isEmpty()) return emptyList()
        val entries = mutableListOf<ReferralStatusEntry>()
        val objRegex = Regex("\\{([^{}]*)\\}")
        val matches = objRegex.findAll(body).toList()
        if (matches.isEmpty() || matches.size > 64) return null
        for (match in matches) {
            val inner = match.groupValues[1]
            val s = strField.findAll(inner).associate { it.groupValues[1] to it.groupValues[2] }
            val n = numField.findAll(inner).associate { it.groupValues[1] to it.groupValues[2].toLongOrNull() }
            val attrId = s["attributionId"]?.takeIf(::validId) ?: return null
            val role = s["role"]?.takeIf { it == "inviter" || it == "invitee" } ?: return null
            val kind = s["status"]?.let(ReferralStatusKind::fromWire) ?: return null
            val rawReason = s["reason"]
            val reason = if (rawReason != null) {
                rawReason.takeIf(::validId) ?: return null
            } else {
                null
            }
            val qualified = n["qualifiedCount"]?.toInt() ?: return null
            val required = n["requiredCount"]?.toInt() ?: return null
            val bonusDays = n["bonusDaysGranted"]?.toInt() ?: return null
            val updatedAt = n["updatedAtMs"] ?: return null
            if (required != REQUIRED_QUALIFIED_PROMPTS || qualified < 0 || bonusDays < 0 || updatedAt < 0L) return null
            entries.add(ReferralStatusEntry(attrId, role, kind, reason, qualified, required, bonusDays, updatedAt))
        }
        return entries
    }
}

/**
 * Explicit consent & eligibility gate required BEFORE any Share or Accept action.
 * Child profiles are strictly excluded. Both parties must have clear 7+7 terms
 * disclosed beforehand. Clicks/installs alone earn nothing.
 */
internal object ReferralConsentGate {
    fun canShareOrAccept(
        serviceAvailable: Boolean,
        ownerRegistered: Boolean,
        profileKind: ProfileKind,
        termsShownBeforeAction: Boolean,
        explicitConsentConfirmed: Boolean,
        termsVersion: String,
    ): Boolean =
        serviceAvailable &&
            ownerRegistered &&
            profileKind == ProfileKind.ADULT &&
            termsShownBeforeAction &&
            explicitConsentConfirmed &&
            termsVersion == ReferralWire.TERMS_VERSION
}

/**
 * Plus-only cloud sync/restore consent & ownership gate (Wave 5B / CORE-23).
 * Local manual JSON export and all essential learning/hints remain completely free
 * and accountless. Cloud restore is denied unless explicit consent, Plus/Pro
 * entitlement, proven same-owner match, and fresh readback all hold.
 */
internal object CloudRestoreAdmission {
    fun canRestoreFromCloud(
        plan: StudyPlan,
        profileKind: ProfileKind,
        explicitConsentConfirmed: Boolean,
        sameOwnerVerified: Boolean,
        freshReadbackVerified: Boolean,
    ): Boolean =
        (plan == StudyPlan.PLUS || plan == StudyPlan.PRO) &&
            profileKind == ProfileKind.ADULT &&
            explicitConsentConfirmed &&
            sameOwnerVerified &&
            freshReadbackVerified

    fun isLocalExportFreeAndAccountless(isSignedIn: Boolean): Boolean = true
    fun isEssentialLearningFreeWithoutAdsOrPlus(isSignedIn: Boolean): Boolean = true
}
