package com.shohlabs.langlearn.core

/**
 * Public links used on share cards and in share text (same values as iOS `AppLinks`).
 * The download page lives on GitHub Pages — change [SHARE_URL] here once it moves (single source of truth).
 */
object AppLinks {
    const val SHARE_URL = "https://shohrukh-akhmatov.github.io/tajikdictionary/download/"
    const val WEB_BASE = "https://zabonomuz.app"
    const val HASHTAG = "#LearnTajik"

    /** Host + path without scheme, for printing on the card ("shohrukh-akhmatov.github.io/tajikdictionary/download"). */
    val displayUrl: String
        get() = SHARE_URL.removePrefix("https://").removePrefix("http://").removeSuffix("/")

    fun challengeUrl(code: String): String = "$WEB_BASE/c/$code"

    fun challengeDeepLink(code: String): String = "${BrandConfig.DEEP_LINK_SCHEME}://c/$code"

    fun referralUrl(code: String): String = "$WEB_BASE/r/$code"

    fun isValidReferralCode(code: String): Boolean =
        code.matches(Regex("[A-Za-z0-9-]{4,24}"))
}
