package com.shohlabs.langlearn.core

/**
 * Single-point brand configuration.
 * Change `APP_DISPLAY_NAME` and `DEEP_LINK_SCHEME` (plus `res/values/strings.xml`) when finalizing store branding.
 */
object BrandConfig {
    const val APP_DISPLAY_NAME = "Jahon"
    const val DEEP_LINK_SCHEME = "zabonomuz"
    const val LEGACY_SCHEME = "tajikdictionary"
    const val APP_SHARE_URL = "https://zabonomuz.app"
    const val CANONICAL_WEB_HOST = "jahon.web.app"
    const val CANONICAL_WEB_BASE = "https://$CANONICAL_WEB_HOST"
}
