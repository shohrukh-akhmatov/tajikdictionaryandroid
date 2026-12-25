package com.shohlabs.langlearn.data.settings

import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * UI language resolution and per-app switching for Tajik Dictionary.
 *
 * Default rule (matching Somoni): if the device's primary OS language is not English (`"en"`),
 * the app interface defaults to Russian (`"ru"`). Users can explicitly switch to Russian (`"ru"`),
 * Tajik (`"tg"`), or English (`"en"`) in Settings.
 */
object AppLanguage {
    const val RUSSIAN = "ru"
    const val TAJIK = "tg"
    const val ENGLISH = "en"
    const val UZBEK = "uz"

    val supportedCodes: List<String> = listOf(RUSSIAN, TAJIK, ENGLISH, UZBEK)

    @Volatile private var cachedAppLocaleLoaded: Boolean = false
    @Volatile private var cachedAppLocale: String? = null

    /** Clears the cached per-app locale so the next [currentActive] reads fresh platform state. */
    internal fun invalidateCache() {
        cachedAppLocaleLoaded = false
        cachedAppLocale = null
    }

    private fun normalizePrimarySubtag(languageOrTag: String?): String? =
        languageOrTag
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.replace('-', '_')
            ?.substringBefore('_')
            ?.lowercase(Locale.ROOT)

    /**
     * Resolves the first-launch default UI language from a system language tag:
     * `"en"` if and only if the primary subtag is `"en"`, otherwise `"ru"`.
     */
    fun defaultFromSystemLanguage(languageOrTag: String?): String =
        if (normalizePrimarySubtag(languageOrTag) == ENGLISH) ENGLISH else RUSSIAN

    /** Existing explicit OS app locale, persisted app choice, then fresh system default. */
    internal fun startupLanguage(platformAppLanguage: String?, storedLanguage: String?, systemPrimary: String?): String =
        resolveSupported(platformAppLanguage) ?: resolveSupported(storedLanguage) ?: defaultFromSystemLanguage(systemPrimary)

    /**
     * Resolves an explicit user-selected or per-app locale tag to one of the three supported
     * UI languages (`"ru"`, `"tg"`, `"en"`), or `null` if unsupported.
     */
    fun resolveSupported(languageOrTag: String?): String? =
        when (normalizePrimarySubtag(languageOrTag)) {
            RUSSIAN -> RUSSIAN
            TAJIK -> TAJIK
            ENGLISH -> ENGLISH
            UZBEK -> UZBEK
            else -> null
        }

    /**
     * Whether an explicit `AppCompatDelegate.setApplicationLocales("ru")` override is needed
     * before any manual selection exists. True for every non-English, non-Russian primary OS
     * language (including `"tg"` and `"uz"`) so Android neither falls back to secondary `"en"`
     * nor switches away from Russian by default.
     */
    fun requiresExplicitRussianOverride(primarySystemLanguage: String?): Boolean {
        val normalized = normalizePrimarySubtag(primarySystemLanguage)
        return normalized != ENGLISH && normalized != RUSSIAN
    }

    /** Reads the device's true primary OS language (unaffected by per-app overrides). */
    fun primarySystemLanguage(): String? {
        val systemPrimary = runCatching {
            val locales = ConfigurationCompat.getLocales(Resources.getSystem().configuration)
            if (!locales.isEmpty) locales[0]?.language else null
        }.getOrNull()?.takeIf { it.isNotBlank() }

        return systemPrimary ?: Locale.getDefault().language.takeIf { it.isNotBlank() }
    }

    /** Resolves the device's primary OS language to `"en"` or `"ru"`. */
    fun defaultForSystem(): String = defaultFromSystemLanguage(primarySystemLanguage())

    /**
     * Returns the currently active UI language code (`"ru"`, `"tg"`, or `"en"`):
     * explicit per-app locale if set, otherwise [defaultForSystem].
     */
    fun currentActive(): String {
        if (!cachedAppLocaleLoaded) {
            cachedAppLocale = runCatching {
                val locales = AppCompatDelegate.getApplicationLocales()
                if (!locales.isEmpty) locales[0]?.language else null
            }.getOrNull()?.takeIf { it.isNotBlank() }
            cachedAppLocaleLoaded = true
        }

        return resolveSupported(cachedAppLocale) ?: defaultForSystem()
    }

    /** Applies [code] (`"ru"`, `"tg"`, or `"en"`) as the per-app UI locale. */
    fun apply(code: String) {
        val resolved = resolveSupported(code) ?: RUSSIAN
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(resolved))
        cachedAppLocale = resolved
        cachedAppLocaleLoaded = true
    }
}
