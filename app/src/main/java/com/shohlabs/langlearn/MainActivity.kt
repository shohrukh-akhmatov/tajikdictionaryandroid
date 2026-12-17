package com.shohlabs.langlearn

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.data.settings.AppLanguage
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.ui.LaunchRequest
import com.shohlabs.langlearn.ui.TajikDictionaryRoot
import com.shohlabs.langlearn.ui.theme.TajikDictionaryTheme
import com.shohlabs.langlearn.widget.WordOfTheDayWidget

/**
 * Extends [AppCompatActivity] so per-app language switching in Settings
 * (`AppCompatDelegate.setApplicationLocales`) recreates the running activity cleanly.
 */
class MainActivity : AppCompatActivity() {
    private val launchRequest = MutableStateFlow(LaunchRequest())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        val initialAppLocales = AppCompatDelegate.getApplicationLocales()
        val syncedLanguage: String? = if (initialAppLocales.isEmpty) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val systemPrimary = AppLanguage.primarySystemLanguage()
                if (AppLanguage.requiresExplicitRussianOverride(systemPrimary)) {
                    AppCompatDelegate.setApplicationLocales(
                        LocaleListCompat.forLanguageTags(AppLanguage.RUSSIAN),
                    )
                }
                AppLanguage.defaultFromSystemLanguage(systemPrimary)
            } else {
                null
            }
        } else {
            AppLanguage.resolveSupported(initialAppLocales[0]?.language)
                ?: AppLanguage.defaultForSystem()
        }
        super.onCreate(savedInstanceState)
        val container = (application as TajikDictionaryApp).container
        if (syncedLanguage != null) {
            lifecycleScope.launch { container.settings.setAppLanguage(syncedLanguage) }
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val postCreateLocales = AppCompatDelegate.getApplicationLocales()
            if (!postCreateLocales.isEmpty) {
                val activeLang = AppLanguage.resolveSupported(postCreateLocales[0]?.language)
                    ?: AppLanguage.defaultForSystem()
                lifecycleScope.launch { container.settings.setAppLanguage(activeLang) }
            } else {
                lifecycleScope.launch {
                    val stored = container.settings.storedAppLanguageOrNull()
                    if (AppCompatDelegate.getApplicationLocales().isEmpty) {
                        if (stored != null) {
                            AppLanguage.apply(stored)
                        } else {
                            val systemPrimary = AppLanguage.primarySystemLanguage()
                            if (AppLanguage.requiresExplicitRussianOverride(systemPrimary)) {
                                AppLanguage.apply(AppLanguage.RUSSIAN)
                            }
                        }
                    }
                }
            }
        }
        launchRequest.value = extractLaunchRequest(
            intent,
            seq = if (savedInstanceState == null) 1L else 0L,
        )

        setContent {
            val theme by container.settings.theme.collectAsStateWithLifecycle(initialValue = ThemeSetting.SYSTEM)
            val request by launchRequest.collectAsStateWithLifecycle()
            TajikDictionaryTheme(themeSetting = theme) {
                TajikDictionaryRoot(container = container, launchRequest = request)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val nextSeq = launchRequest.value.seq + 1L
        launchRequest.value = extractLaunchRequest(intent, seq = nextSeq)
    }

    private fun extractLaunchRequest(intent: Intent?, seq: Long): LaunchRequest {
        val data = intent?.data
        var widgetEntryId = intent?.getLongExtra(WordOfTheDayWidget.EXTRA_ENTRY_ID, -1L)
            ?.takeIf { it > 0L }
        var openPractice = intent?.action == "com.shohlabs.langlearn.ACTION_OPEN_PRACTICE"
        var openSearch = intent?.action == "com.shohlabs.langlearn.ACTION_OPEN_SEARCH"
        var query = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
            Intent.ACTION_SEND ->
                intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            else -> ""
        }
        var referralCode = ""
        var challengeCode = ""
        var duelInviteCode = ""
        var grammarTargetId = ""
        var watchLessonId = ""
        if (data != null && (data.scheme == "zabonomuz" || data.scheme == "tajikdictionary" || data.scheme == "https" || data.scheme == "http")) {
            val host = data.host?.lowercase().orEmpty()
            val segments = data.pathSegments.orEmpty()
            when (host) {
                "zabonomuz.app", "www.zabonomuz.app" -> {
                    val pathFirst = segments.firstOrNull()
                    if (pathFirst == "grammar") {
                        val id = segments.drop(1).firstOrNull()?.trim().orEmpty()
                        if (id.isNotEmpty()) {
                            grammarTargetId = id
                        } else {
                            openPractice = true
                        }
                    }
                    if (pathFirst == "watch") {
                        watchLessonId = segments.drop(1).firstOrNull()?.trim().orEmpty()
                    }
                    if (pathFirst == "duel") {
                        duelInviteCode = segments.drop(1).firstOrNull()?.trim().orEmpty()
                    }
                    if (pathFirst == "r" || pathFirst == "invite") {
                        referralCode = segments.drop(1).firstOrNull()?.trim().orEmpty()
                    }
                    if (pathFirst == "c") {
                        challengeCode = segments.drop(1).firstOrNull()?.trim().orEmpty()
                    }
                    if (pathFirst == "lookup") {
                        openSearch = true
                        val q = data.getQueryParameter("q")?.trim().orEmpty()
                        if (q.isNotEmpty()) query = q
                    }
                }
                "shohrukh-akhmatov.github.io" -> {
                    val path = data.path.orEmpty()
                    if (path.startsWith("/tajikdictionary/download")) {
                        val c = data.getQueryParameter("c")?.trim().orEmpty()
                        if (c.isNotEmpty()) challengeCode = c
                    }
                }
                "lookup", "search" -> {
                    openSearch = true
                    val q = data.getQueryParameter("q")?.trim().orEmpty()
                    if (q.isNotEmpty()) query = q
                }
                "practice" -> openPractice = true
                "entry" -> {
                    val id = segments.firstOrNull()?.toLongOrNull()
                    if (id != null && id > 0L) widgetEntryId = id
                }
                "c" -> {
                    challengeCode = segments.firstOrNull()?.trim().orEmpty()
                }
                "r", "invite" -> {
                    referralCode = segments.firstOrNull()?.trim().orEmpty()
                }
                "duel" -> {
                    duelInviteCode = segments.firstOrNull()?.trim().orEmpty()
                }
            }
        }
        if (referralCode.isNotEmpty() && !com.shohlabs.langlearn.core.AppLinks.isValidReferralCode(referralCode)) {
            referralCode = ""
        }
        return LaunchRequest(
            query = query,
            entryId = widgetEntryId,
            openPractice = openPractice,
            openSearch = openSearch,
            referralCode = referralCode,
            challengeCode = challengeCode,
            duelInviteCode = duelInviteCode,
            grammarTargetId = grammarTargetId,
            watchLessonId = watchLessonId,
            seq = seq,
        )
    }
}
