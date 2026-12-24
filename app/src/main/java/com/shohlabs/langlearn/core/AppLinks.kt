package com.shohlabs.langlearn.core

/**
 * Public links used on share cards and in share text (same values as iOS `AppLinks`).
 * The download page lives on GitHub Pages — change [SHARE_URL] here once it moves (single source of truth).
 */
object AppLinks {
    const val SHARE_URL = "https://jahon.web.app/download/?lang=ru"
    const val DOWNLOAD_BASE_URL = "https://jahon.web.app/download/"
    const val WEB_BASE = "https://zabonomuz.app"
    const val HASHTAG = "#JahonApp"

    private val SUPPORTED_DOWNLOAD_LANGS = setOf("en", "tg", "ru", "uz")

    /**
     * Download page URL localized to the device language, defaulting to Russian when unsupported.
     */
    fun downloadUrl(languageCode: String? = java.util.Locale.getDefault().language): String {
        val code = languageCode
            ?.trim()
            ?.lowercase(java.util.Locale.ROOT)
            ?.substringBefore('-')
            ?.substringBefore('_')
            .orEmpty()
        val resolved = if (code in SUPPORTED_DOWNLOAD_LANGS) code else "ru"
        return "$DOWNLOAD_BASE_URL?lang=$resolved"
    }

    /** Host + path without scheme, for printing on the card ("jahon.web.app/download"). */
    val displayUrl: String
        get() = "jahon.web.app/download"

    fun challengeUrl(code: String): String = "$WEB_BASE/c/$code"

    fun challengeDeepLink(code: String): String = "${BrandConfig.DEEP_LINK_SCHEME}://c/$code"

    /** Historic referral links remain readable, but new shares are plain downloads. */
    fun referralUrl(@Suppress("UNUSED_PARAMETER") code: String): String = downloadUrl()

    fun isValidReferralCode(code: String): Boolean =
        code.matches(Regex("[A-Za-z0-9-]{4,24}"))
    // Dormant candidate builders; callers must pass existing release/fallback and
    // parent gates before sharing these URLs. Existing share-card URLs are unchanged.
    private val duelAlphabet = "23456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val duelFormats = setOf("escalating", "three_lives", "classic", "async_24h")
    private val pathToken = Regex("[A-Za-z0-9_-]{1,256}")
    private val canonicalReferral = Regex("ZB-[A-Z0-9]{6}")
    private val weeklyPattern = Regex("TJ1(?:-[0-9A-Za-z]{1,4})+", RegexOption.IGNORE_CASE)

    internal fun normalizeDuelCode(code: String): String? {
        if (code.length !in 6..12 || code.any { it !in 'A'..'Z' && it !in 'a'..'z' && it !in '0'..'9' && it != '-' && it != ' ' }) return null
        val normalized = code.filterNot { it == '-' || it == ' ' }.uppercase(java.util.Locale.ROOT)
        return normalized.takeIf { it.length == 6 && it.all { ch -> ch in duelAlphabet } }
    }

    private fun normalizedReferral(code: String): String? {
        if (!code.matches(Regex("[A-Za-z0-9-]{9}"))) return null
        return code.uppercase(java.util.Locale.ROOT).takeIf(canonicalReferral::matches)
    }

    private fun validWeekly(code: String): Boolean =
        code.length <= 180 && weeklyPattern.matches(code) &&
            runCatching { com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine.decodeCode(code) is com.shohlabs.langlearn.domain.model.ChallengeCodeResult.Success }.getOrDefault(false)

    internal fun canonicalDuelInviteUrl(code: String, format: String, isAdult: Boolean, adultReferralCode: String? = null): String? {
        if (!isAdult || format !in duelFormats) return null
        val normalized = normalizeDuelCode(code) ?: return null
        if (adultReferralCode != null && normalizedReferral(adultReferralCode) == null) return null
        // Never emit a reward-bearing query. Old links still parse as deferred input.
        return "${BrandConfig.CANONICAL_WEB_BASE}/duel/$normalized?lang=en&fmt=$format"
    }

    /** Dormant formatting only. The capability must originate at the trusted service. */
    internal fun canonicalPrivateChallengeUrl(capability: PrivateChallengeCapability, isAdult: Boolean): String? =
        if (!isAdult) null else "${BrandConfig.CANONICAL_WEB_BASE}/duel/private?lang=en&fmt=classic#p-${capability.wireValue()}"

    @Suppress("UNUSED_PARAMETER")
    internal fun canonicalReferralUrl(code: String, isAdult: Boolean): String? = null

    internal fun canonicalChallengeUrl(code: String): String? =
        code.takeIf(::validWeekly)?.let { "${BrandConfig.CANONICAL_WEB_BASE}/c/$it" }

    internal fun canonicalWordUrl(entryId: Long): String? =
        entryId.takeIf { it > 0L }?.let { "${BrandConfig.CANONICAL_WEB_BASE}/w/$it" }

    private fun queryParameters(raw: String?): Map<String, String>? {
        if (raw == null) return emptyMap()
        if (raw.isEmpty() || raw.endsWith('&')) return null
        val result = linkedMapOf<String, String>()
        for (pair in raw.split('&')) {
            val parts = pair.split('=', limit = 2)
            if (parts.size != 2 || !parts[0].matches(Regex("[a-z]+")) || result.containsKey(parts[0])) return null
            result[parts[0]] = parts[1]
        }
        return result
    }

    private fun segments(raw: String): List<String>? {
        if (raw.isEmpty()) return emptyList()
        if (!raw.startsWith('/') || raw.endsWith('/') || raw.contains("//")) return null
        return raw.drop(1).split('/').takeIf { it.all(pathToken::matches) }
    }

    private fun positiveId(value: String): Long? =
        value.takeIf { it.matches(Regex("[1-9][0-9]{0,18}")) }?.toLongOrNull()?.takeIf { it > 0L }

    private fun searchTarget(query: Map<String, String>): AppLinkTarget? {
        if (query.keys.any { it != "q" }) return null
        val raw = query["q"].orEmpty()
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: return null
        if (decoded.length > 1000 || decoded.any { it.isISOControl() || it == '\uFFFD' }) return null
        return AppLinkTarget.Search(decoded.trim())
    }

    private fun duelTarget(code: String, query: Map<String, String>, canonical: Boolean): AppLinkTarget? {
        if (query.keys.any { it !in setOf("lang", "fmt", "ref") }) return null
        val language = query["lang"]
        val format = query["fmt"]
        if ((canonical && (language == null || format == null)) ||
            (language != null && language != "en") || (format != null && format !in duelFormats)) return null
        val ref = query["ref"]?.let { normalizedReferral(it) ?: return null }
        val decodedCode = if (canonical) {
            code.takeIf { it.matches(Regex("[A-Za-z0-9]{6}|[A-Za-z0-9]{3}-[A-Za-z0-9]{3}")) }?.let(::normalizeDuelCode)
        } else
            code.takeIf { it.matches(Regex("[0-9A-Fa-f]{6}")) }?.uppercase(java.util.Locale.ROOT)
        return decodedCode?.let { AppLinkTarget.Duel(it, format, ref, legacy = !canonical) }
    }

    private fun socialTarget(route: String, code: String, query: Map<String, String>, canonical: Boolean): AppLinkTarget? =
        when (route) {
            "duel" -> duelTarget(code, query, canonical)
            "r", "invite" -> if (query.isNotEmpty() || (canonical && route != "r")) null else
                (if (canonical) normalizedReferral(code) else code.takeIf(::isValidReferralCode))
                    ?.let { AppLinkTarget.Referral(it) }
            "c" -> if (query.isEmpty() && validWeekly(code)) AppLinkTarget.WeeklyChallenge(code) else null
            else -> null
        }

    /** Parse only: social routes are deliberately not eligible for automatic mutation or joining. */
    internal fun parse(raw: String): AppLinkTarget? {
        if (raw.length > 2048 || raw.any { it.isISOControl() || it == '\\' }) return null
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return null
        if (uri.isOpaque || uri.rawUserInfo != null || uri.port != -1) return null
        val authority = uri.rawAuthority ?: return null
        val path = uri.rawPath.orEmpty()
        val query = queryParameters(uri.rawQuery) ?: return null
        // Private bearer data is permitted only in this exact fragment; HTTPS
        // hosting receives the generic path/query, not the capability. No
        // legacy/path-token fallback, no implicit referral or join.
        if (uri.scheme == "https" && authority == BrandConfig.CANONICAL_WEB_HOST && path == "/duel/private") {
            if (query != mapOf("lang" to "en", "fmt" to "classic")) return null
            val rawFragment = uri.rawFragment ?: return null
            if (!rawFragment.startsWith("p-")) return null
            return PrivateChallengeCapability.parse(rawFragment.drop(2))?.let { AppLinkTarget.PrivateCall(it) }
        }
        if (uri.rawFragment != null) return null
        if (uri.scheme == "https") {
            if (authority == "shohrukh-akhmatov.github.io") {
                if (path !in setOf("/tajikdictionary/download", "/tajikdictionary/download/") || query.keys != setOf("c")) return null
                return query["c"]?.let { socialTarget("c", it, emptyMap(), canonical = false) }
            }
            val canonical = authority == BrandConfig.CANONICAL_WEB_HOST
            if (!canonical && authority !in setOf("zabonomuz.app", "www.zabonomuz.app")) return null
            val parts = segments(path) ?: return null
            if (canonical) {
                if (parts.size != 2) return null
                if (parts[0] == "w") {
                    if (query.keys.any { it != "ref" } || (query["ref"] != null && normalizedReferral(query.getValue("ref")) == null)) return null
                    return positiveId(parts[1])?.let { AppLinkTarget.WordLink(it) }
                }
                return socialTarget(parts[0], parts[1], query, canonical = true)
            }
            return when (parts.firstOrNull()) {
                "grammar" -> if (query.isEmpty() && parts.size in 1..2)
                    parts.getOrNull(1)?.let { AppLinkTarget.Grammar(it) } ?: AppLinkTarget.Practice else null
                "watch" -> if (query.isEmpty() && parts.size == 2) AppLinkTarget.Watch(parts[1]) else null
                "lookup" -> if (parts.size == 1) searchTarget(query) else null
                "duel", "r", "invite", "c" -> if (parts.size == 2) socialTarget(parts[0], parts[1], query, canonical = false) else null
                else -> null
            }
        }
        if (uri.scheme !in setOf(BrandConfig.DEEP_LINK_SCHEME, BrandConfig.LEGACY_SCHEME)) return null
        val parts = segments(path) ?: return null
        return when (authority) {
            "lookup", "search" -> if (parts.isEmpty()) searchTarget(query) else null
            "practice" -> if (parts.isEmpty() && query.isEmpty()) AppLinkTarget.Practice else null
            "entry" -> if (parts.size == 1 && query.isEmpty()) positiveId(parts[0])?.let { AppLinkTarget.Entry(it) } else null
            "duel", "r", "invite", "c" -> if (parts.size == 1) socialTarget(authority, parts[0], query, canonical = false) else null
            else -> null
        }
    }
}

/**
 * Ephemeral canonical encoding only. This does not establish entropy,
 * eligibility, existence, expiry or authorization; only a trusted server
 * response can establish those. The client never generates this capability.
 */
internal class PrivateChallengeCapability private constructor(private val canonical: String) {
    internal fun wireValue(): String = canonical

    override fun toString(): String = "PrivateChallengeCapability([redacted])"
    override fun equals(other: Any?): Boolean = other is PrivateChallengeCapability && canonical == other.canonical
    override fun hashCode(): Int = canonical.hashCode()

    companion object {
        private val syntax = Regex("[A-Za-z0-9_-]{43}")

        internal fun parse(value: String): PrivateChallengeCapability? {
            if (!syntax.matches(value)) return null
            val decoded = try { java.util.Base64.getUrlDecoder().decode(value) }
            catch (_: IllegalArgumentException) { return null }
            if (decoded.size != 32 ||
                java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(decoded) != value
            ) return null
            return PrivateChallengeCapability(value)
        }
    }
}

/** Local navigation and deferred public intent are deliberately different types. */
internal sealed interface AppLinkTarget {
    data class Search(val query: String) : AppLinkTarget
    data object Practice : AppLinkTarget
    data class Entry(val entryId: Long) : AppLinkTarget
    data class Grammar(val id: String) : AppLinkTarget
    data class Watch(val id: String) : AppLinkTarget
    sealed interface Deferred : AppLinkTarget
    data class Duel(val code: String, val format: String?, val referral: String?, val legacy: Boolean) : Deferred
    data class PrivateCall(val capability: PrivateChallengeCapability) : Deferred {
        override fun toString(): String = "PrivateCall([redacted])"
    }
    data class Referral(val code: String) : Deferred
    data class WeeklyChallenge(val code: String) : Deferred
    data class WordLink(val entryId: Long) : Deferred
}
