package com.shohlabs.langlearn

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import com.shohlabs.langlearn.core.AppLinks
import com.shohlabs.langlearn.core.AppLinkTarget
import com.shohlabs.langlearn.core.PrivateChallengeCapability
import com.shohlabs.langlearn.data.dictionary.DictionarySearchBudget
import com.shohlabs.langlearn.data.settings.AppLanguage
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.ui.LaunchRequest
import com.shohlabs.langlearn.ui.PrivateCallIngress
import com.shohlabs.langlearn.ui.PrivateCallMountedOwner
import com.shohlabs.langlearn.ui.TajikDictionaryRoot
import com.shohlabs.langlearn.ui.theme.TajikDictionaryTheme
import com.shohlabs.langlearn.widget.WordOfTheDayWidget

/**
 * Extends [AppCompatActivity] so per-app language switching in Settings
 * (`AppCompatDelegate.setApplicationLocales`) recreates the running activity cleanly.
 */
class MainActivity : AppCompatActivity() {
    private val launchRequest = MutableStateFlow(LaunchRequest())
    private val privateCallIngress = PrivateCallIngress<PrivateCallMountedOwner>(SystemClock::elapsedRealtime)
    private val privateCallExpiry = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        // Cold/recreated startup has no previously confirmed mounted owner.
        // Scrub private-shaped VIEW data before application-owned callbacks;
        // retain at most a single-slot unbound in-memory ColdOffer on cold start.
        var coldCapability: PrivateChallengeCapability? = null
        val coldPrivate = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.let { data ->
            val target = AppLinks.parse(data.toString())
            val privateShape = data.path == "/duel/private" || target is AppLinkTarget.PrivateCall
            if (privateShape) {
                intent?.data = null
                if (target is AppLinkTarget.PrivateCall && savedInstanceState == null) {
                    coldCapability = target.capability
                }
            }
            privateShape
        } == true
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
        val initialSeq = if (savedInstanceState == null && !coldPrivate) 1L else 0L
        if (coldPrivate && savedInstanceState == null && initialSeq == 0L) {
            val cap = coldCapability
            coldCapability = null
            val cold = if (cap != null) privateCallIngress.receiveCold(cap) else null
            if (cold != null) {
                val generation = cold.generation
                val remaining = (cold.deadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                privateCallExpiry.postDelayed({ privateCallIngress.expire(generation) }, remaining)
            } else {
                android.widget.Toast.makeText(this, R.string.app_link_unavailable, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        coldCapability = null
        launchRequest.value = if (coldPrivate) {
            LaunchRequest(seq = 0L)
        } else {
            extractLaunchRequest(intent, seq = initialSeq)
        }

        setContent {
            val theme by container.settings.theme.collectAsStateWithLifecycle(initialValue = ThemeSetting.SYSTEM)
            val request by launchRequest.collectAsStateWithLifecycle()
            TajikDictionaryTheme(themeSetting = theme) {
                TajikDictionaryRoot(container = container, launchRequest = request, privateCallIngress = privateCallIngress)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        // Every competing incoming intent retires the prior in-memory offer.
        // Android delivers onNewIntent while paused, not yet RESUMED.
        privateCallExpiry.removeCallbacksAndMessages(null)
        privateCallIngress.competingIntent()
        val nextSeq = launchRequest.value.seq + 1L
        val request = extractLaunchRequest(intent, seq = nextSeq, allowPrivateQuarantine = true)
        super.onNewIntent(intent)
        setIntent(intent)
        launchRequest.value = request
    }

    override fun onPostResume() {
        super.onPostResume()
        privateCallIngress.resume()
    }

    override fun onPause() {
        privateCallIngress.pause()
        privateCallExpiry.removeCallbacksAndMessages(null)
        super.onPause()
    }

    override fun onStop() {
        privateCallIngress.stop()
        privateCallExpiry.removeCallbacksAndMessages(null)
        super.onStop()
    }

    override fun onDestroy() {
        privateCallIngress.stop()
        privateCallExpiry.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun extractLaunchRequest(intent: Intent?, seq: Long, allowPrivateQuarantine: Boolean = false): LaunchRequest {
        val data = intent?.data
        var widgetEntryId = intent?.getLongExtra(WordOfTheDayWidget.EXTRA_ENTRY_ID, -1L)
            ?.takeIf { it > 0L }
        var openPractice = intent?.action == "com.shohlabs.langlearn.ACTION_OPEN_PRACTICE"
        var openSearch = intent?.action == "com.shohlabs.langlearn.ACTION_OPEN_SEARCH"
        val externalText = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        val admittedText = DictionarySearchBudget.externalText(externalText)
        if (admittedText == null) {
            // Reject before copying/trimming an oversized external selection.
            // The user can return to the sending app and select a shorter text.
            android.widget.Toast.makeText(this, R.string.search_query_too_long, android.widget.Toast.LENGTH_SHORT).show()
            openSearch = true
        }
        var query = admittedText.orEmpty()
        var grammarTargetId = ""
        var watchLessonId = ""
        if (intent?.action == Intent.ACTION_VIEW) {
            // An external VIEW link cannot smuggle unrelated widget/action extras.
            widgetEntryId = null
            openPractice = false
            openSearch = false
            query = ""
            when (val target = data?.toString()?.let(AppLinks::parse)) {
                is AppLinkTarget.Entry -> widgetEntryId = target.entryId
                AppLinkTarget.Practice -> openPractice = true
                is AppLinkTarget.Search -> { openSearch = true; query = target.query }
                is AppLinkTarget.Grammar -> grammarTargetId = target.id
                is AppLinkTarget.Watch -> watchLessonId = target.id
                is AppLinkTarget.PrivateCall -> {
                    // Scrub before handing this Intent to application-owned
                    // callbacks. Raw token never enters the LaunchRequest.
                    intent?.data = null
                    val offer = if (allowPrivateQuarantine) privateCallIngress.receive(target.capability) else null
                    if (offer != null) {
                        val generation = offer.generation
                        val remaining = (offer.deadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                        privateCallExpiry.postDelayed({ privateCallIngress.expire(generation) }, remaining)
                    } else if (seq != 0L) {
                        android.widget.Toast.makeText(this, R.string.app_link_unavailable, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                is AppLinkTarget.Deferred -> {
                    // Social ingress can join/import/attribute and the word route records history.
                    // Keep these public routes dormant until a safe preview/admission exists.
                    if (seq != 0L) android.widget.Toast.makeText(this, R.string.app_link_unavailable, android.widget.Toast.LENGTH_SHORT).show()
                }
                null -> if (data?.path == "/duel/private") { intent?.data = null }
            }
        }
        return LaunchRequest(
            query = query,
            entryId = widgetEntryId,
            openPractice = openPractice,
            openSearch = openSearch,
            grammarTargetId = grammarTargetId,
            watchLessonId = watchLessonId,
            seq = seq,
        )
    }
}
