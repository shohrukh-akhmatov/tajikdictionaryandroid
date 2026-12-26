package com.shohlabs.langlearn.ui.quicklookup

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.AppContainer
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.core.audio.SentenceAudioPlayer
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Example
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.InstalledTtsVoice
import com.shohlabs.langlearn.ui.components.chooseInstalledOfflineVoice
import com.shohlabs.langlearn.ui.components.confirmsInstalledOfflineVoice
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.theme.TajikDictionaryTheme
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Bounds the actual text without truncating it into a different lookup. */
internal fun boundedQuickLookupText(raw: String?): String? {
    if (raw == null || raw.length > 1024) return null
    val text = raw.trim()
    if (text.isEmpty() || text.length > 80 || text.any { Character.isISOControl(it) }) return null
    var index = 0
    while (index < text.length) {
        val unit = text[index]
        if (Character.isHighSurrogate(unit)) {
            if (index + 1 >= text.length || !Character.isLowSurrogate(text[index + 1])) return null
            index += 2
        } else {
            if (Character.isLowSurrogate(unit)) return null
            index++
        }
    }
    return text
}

/** One incoming action and its original mounted presentation; no ABA remint. */
internal class QuickLookupOriginGate<Owner : Any, Frame : Any, Repository : Any, Witness : Any>(
    private val inputToken: Any, private val query: String, private val owner: Owner,
    private val frame: Frame, private val repository: Repository, private val witness: Witness,
) {
    private val retired = AtomicBoolean(false)
    fun retire() { retired.set(true) }
    fun admits(token: Any?, queryNow: String?, ownerNow: Owner?, frameNow: Frame?, repositoryNow: Repository?,
               witnessNow: Witness?, resumed: Boolean): Boolean =
        !retired.get() && resumed && token === inputToken && queryNow == query && ownerNow == owner &&
            frameNow === frame && repositoryNow === repository && witnessNow === witness
}

/** A newly returned search row must match the loaded detail, not merely its number. */
internal fun quickLookupDetailMatches(row: SearchResult, detail: EntryDetail, mode: DictionaryMode): Boolean =
    row.id > 0 && row.language in mode.languages && row.headword.isNotBlank() &&
        row.id == detail.entry.id && row.language == detail.entry.language &&
        row.headword == detail.entry.headword && row.pos == detail.entry.pos

internal fun quickLookupOfflineVoice(languageCode: String, voiceLanguage: String, needsNetwork: Boolean): Boolean =
    !needsNetwork && languageCode == voiceLanguage

/** The engine must report a voice feature set without a download requirement. */
internal fun quickLookupVoiceInstalled(features: Set<String>?): Boolean =
    features != null && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features

private fun quickLookupVoiceMetadata(voice: Voice?): InstalledTtsVoice<Voice>? {
    if (voice == null) return null
    val name = voice.name ?: return null
    val locale = voice.locale ?: return null
    return InstalledTtsVoice(voice, name, locale, voice.isNetworkConnectionRequired,
        quickLookupVoiceInstalled(voice.features))
}

/** This receipt is minted only at the original external intent delivery. A
 * later composition cannot substitute its owner, mode, repository or store. */
internal class QuickLookupIntake<Origin : Any, Frame : Any, Repository : Any, Witness : Any> private constructor(
    val text: String, val origin: Origin, val frame: Frame, val repository: Repository, val witness: Witness,
) {
    val token = Any()
    val gate = QuickLookupOriginGate(token, text, origin, frame, repository, witness)

    companion object {
        fun <Origin : Any, Frame : Any, Repository : Any, Witness : Any> freeze(
            text: String, origin: Origin?, frame: Frame?, repository: Repository?, witness: Witness?,
        ): QuickLookupIntake<Origin, Frame, Repository, Witness>? {
            if (boundedQuickLookupText(text) != text || origin == null || frame == null || repository == null || witness == null) return null
            return QuickLookupIntake(text, origin, frame, repository, witness)
        }
    }
}
/** A delayed attachment observation may retire only the exact input it observed. */
internal fun shouldRetireQuickLookupAttachment(
    observedInput: Any?, observedSource: Any?, observedReceipt: Any?, observedAttachment: Any?,
    currentInput: Any?, currentSource: Any?, currentReceipt: Any?, currentAttachment: Any?,
    attachmentRevoked: Boolean,
): Boolean = attachmentRevoked &&
    observedInput != null && observedInput === currentInput &&
    observedSource != null && observedSource === currentSource &&
    observedReceipt != null && observedReceipt === currentReceipt &&
    observedAttachment != null && observedAttachment === currentAttachment

private typealias QuickLookupInput = QuickLookupIntake<DictionaryStudyOrigin, PracticePresentation, DictionaryRepository, Any>
private enum class QuickLookupPhase { UNAVAILABLE, LOADING, NOT_FOUND, READY }
private class ActiveQuickLookup(
    val input: QuickLookupInput, val originState: State<DictionaryStudyOrigin?>, val witnessState: State<Any?>,
) {
    val origin get() = input.origin
    val frame get() = input.frame
    val repository get() = input.repository
    val witness get() = input.witness
    val gate get() = input.gate
    var receipt: LearnOwnerReceipt? = null
}
private class QuickLookupResult(val source: ActiveQuickLookup, val detail: EntryDetail)

/**
 * Translucent, local-only Lookup From Anywhere (PROCESS_TEXT and plain-text SEND).
 * An old incoming text never transfers to a new profile or presentation. Full-entry
 * handoff and Save & Learn remain unavailable until a qualified receiver/writer exists.
 */
class QuickLookupActivity : AppCompatActivity() {
    private val container: AppContainer get() = (application as TajikDictionaryApp).container
    private var input by mutableStateOf<QuickLookupInput?>(null)
    private var active by mutableStateOf<ActiveQuickLookup?>(null)
    private var result by mutableStateOf<QuickLookupResult?>(null)
    private var phase by mutableStateOf(QuickLookupPhase.UNAVAILABLE)
    private var resumed by mutableStateOf(false)
    private var audioUnavailable by mutableStateOf(false)
    private var deliveryOriginState: State<DictionaryStudyOrigin?>? = null
    private var speechAttempt: Any = Any()
    private var tts: TextToSpeech? = null
    private var bundledAudio: SentenceAudioPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun parseText(intent: Intent?): String? {
        if (intent?.type != "text/plain") return null
        val raw = try {
            when (intent.action) {
                Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                else -> null
            }
        } catch (_: Exception) { null }
        return boundedQuickLookupText(raw)
    }

    /** Only use a mode/owner observation that was already available at delivery.
     * DataStore's origin is a Flow, not a synchronous getter. A nonblocking
     * immediate observation is allowed only if it completes in this Main-thread
     * call; any suspended read is cancelled and cannot bind the input later. */
    private fun originAtDelivery(): DictionaryStudyOrigin? {
        deliveryOriginState?.value?.let { return it }
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        var observed: DictionaryStudyOrigin? = null
        val read = lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try { observed = container.settings.dictionaryStudyOrigin.first() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { observed = null }
        }
        if (!read.isCompleted) { read.cancel(); return null }
        return observed
    }

    private fun captureInput(text: String): QuickLookupInput? {
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        val frame = container.settings.practicePresentation.value
        val witness = container.userData.currentLearnStoreWitness() ?: return null
        val repository = container.dictionary
        val original = originAtDelivery() ?: return null
        if (!frame.allows(original.owner) || frame !== container.settings.practicePresentation.value ||
            witness !== container.userData.currentLearnStoreWitness() || repository !== container.dictionary) return null
        return QuickLookupIntake.freeze(text, original, frame, repository, witness)
    }

    private fun scrubIncomingIntent(intent: Intent?) {
        // Keep the original external text only in this process-local input.
        intent?.removeExtra(Intent.EXTRA_PROCESS_TEXT)
        intent?.removeExtra(Intent.EXTRA_TEXT)
        intent?.clipData = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated external sheet cannot prove it still owns that private input.
        val text = if (savedInstanceState == null) parseText(intent) else null
        scrubIncomingIntent(intent)
        if (text == null) { finish(); return }
        // A valid but unowned/cold intake is discarded, not saved for whichever
        // learner or mode loads first. The existing unavailable sheet is honest.
        input = captureInput(text)
        setContent {
            val theme by container.settings.theme.collectAsStateWithLifecycle(initialValue = ThemeSetting.SYSTEM)
            TajikDictionaryTheme(themeSetting = theme) { QuickLookupSheet() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        retireInput()
        val text = parseText(intent)
        val fresh = text?.let(::captureInput)
        scrubIncomingIntent(intent)
        super.onNewIntent(intent)
        setIntent(intent)
        input = fresh
        if (text == null) finish()
    }

    override fun onPostResume() { super.onPostResume(); resumed = true }
    override fun onPause() {
        resumed = false
        retireInput()
        super.onPause()
    }
    override fun onStop() { retireInput(); super.onStop() }
    override fun onDestroy() { retireInput(); deliveryOriginState = null; super.onDestroy() }

    private fun stopSpeech() {
        speechAttempt = Any()
        tts?.let { engine ->
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
        }
        tts = null
        bundledAudio?.let { runCatching { it.stop() } }
        bundledAudio = null
        audioUnavailable = false
    }

    private fun retireInput() {
        input?.gate?.retire()
        active?.gate?.retire()
        active = null
        input = null
        result = null
        phase = QuickLookupPhase.UNAVAILABLE
        stopSpeech()
    }

    private fun dismissLookup() { retireInput(); finish() }

    private fun gateCurrent(source: ActiveQuickLookup): Boolean =
        active === source && source.gate.admits(input?.token, input?.text, source.originState.value,
            container.settings.practicePresentation.value, container.dictionary, source.witnessState.value,
            resumed && lifecycle.currentState == Lifecycle.State.RESUMED) &&
            source.frame.allows(source.origin.owner) && container.userData.currentLearnStoreWitness() === source.witness

    // Existing generic Reader witness is a synchronous, read-only physical store
    // check, not a writer grant. It catches physical same-ID replacement too.
    private fun current(source: ActiveQuickLookup): Boolean =
        gateCurrent(source) && source.receipt?.let {
            it.settingsAttachment.isCurrent.value && container.userData.isCurrentReaderLibraryMount(it, source.frame, source.witness)
        } == true

    private suspend fun admit(source: ActiveQuickLookup): Boolean {
        return try {
            val receipt = source.receipt ?: return false
            if (!current(source)) return false
            var ownerAdmitted = false
            if (!container.userData.withCurrentLearnOwnerReceipt(receipt) { ownerAdmitted = gateCurrent(source) } ||
                !ownerAdmitted) return false
            var modeAdmitted = false
            if (!container.settings.withCurrentDictionaryStudyOrigin(source.origin) { modeAdmitted = gateCurrent(source) } ||
                !modeAdmitted) return false
            current(source)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }

    /** Publish local UI state at the exact dictionary-mode admission event, not
     * from a destination's newly sampled mode. No I/O under the Settings fence. */
    private suspend fun publish(source: ActiveQuickLookup, update: () -> Unit): Boolean {
        if (!admit(source)) return false
        var published = false
        container.settings.withCurrentDictionaryStudyOrigin(source.origin) {
            if (gateCurrent(source)) { update(); published = true }
        }
        return published && current(source)
    }

    private fun resultCurrent(rendered: QuickLookupResult): Boolean = result === rendered &&
        phase == QuickLookupPhase.READY && current(rendered.source)

    /** Speech input is the current rendered public headword, never the incoming text.
     * Only a bundled asset or an explicitly non-network voice is used. */
    private fun speak(rendered: QuickLookupResult) {
        if (!resultCurrent(rendered)) return
        stopSpeech()
        val attempt = Any().also { speechAttempt = it }
        fun stillCurrent() = speechAttempt === attempt && resultCurrent(rendered)
        lifecycleScope.launch {
            if (!stillCurrent() || !admit(rendered.source) || !stillCurrent()) return@launch
            val word = rendered.detail.entry.headword
            val language = rendered.detail.entry.language
            // The queued prepare receipt is not a native-start receipt. A
            // pre-start failure can retry the same local-only route exactly once.
            var fallbackAttempted = false
            fun startOfflineSpeech() {
                if (fallbackAttempted || !stillCurrent()) return
                fallbackAttempted = true
                // Do not initialize the engine on mount. The user explicitly tapped
                // Listen in this exact admitted presentation.
                val engine = try {
                    TextToSpeech(applicationContext) { status ->
                        mainHandler.post {
                            val initialized = tts ?: return@post
                            if (!stillCurrent()) return@post
                            lifecycleScope.launch voice@{
                                if (tts !== initialized || !stillCurrent() || !admit(rendered.source) || !stillCurrent()) return@voice
                                val spoken = runCatching {
                                    if (status != TextToSpeech.SUCCESS) return@runCatching false
                                    val locale = if (language == Language.ENGLISH) Locale.US else Locale.forLanguageTag(language.code)
                                    val candidates = initialized.voices.orEmpty()
                                        .mapNotNull(::quickLookupVoiceMetadata)
                                        .filter { quickLookupOfflineVoice(language.code, it.locale.language, it.networkRequired) }
                                    val voice = chooseInstalledOfflineVoice(locale, candidates) ?: return@runCatching false
                                    if (!stillCurrent() || initialized.setVoice(voice.native) != TextToSpeech.SUCCESS) return@runCatching false
                                    val selected = quickLookupVoiceMetadata(initialized.voice)
                                    if (!confirmsInstalledOfflineVoice(voice, selected, locale) ||
                                        !stillCurrent()) return@runCatching false
                                    initialized.speak(word, TextToSpeech.QUEUE_FLUSH, null, "quick_lookup") == TextToSpeech.SUCCESS
                                }.getOrDefault(false)
                                if (stillCurrent() && !spoken) audioUnavailable = true
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (stillCurrent()) audioUnavailable = true
                    return
                }
                if (stillCurrent()) tts = engine else runCatching { engine.shutdown() }
            }
            val local = runCatching { SentenceAudioPlayer(applicationContext, container.sentenceAudio) }.getOrNull()
            if (local != null && runCatching { local.hasAudioFor(language, word) }.getOrDefault(false)) {
                bundledAudio = local
                val queued = stillCurrent() && runCatching {
                    local.playSentence(language, word,
                        onFailure = {
                            if (stillCurrent() && bundledAudio === local) {
                                bundledAudio = null
                                lifecycleScope.launch {
                                    if (stillCurrent() && admit(rendered.source) && stillCurrent()) startOfflineSpeech()
                                }
                            }
                        },
                        admitPlayback = { bundledAudio === local && stillCurrent() },
                    )
                }.getOrDefault(false)
                if (queued) return@launch
                runCatching { local.stop() }
                if (bundledAudio === local) bundledAudio = null
            }
            startOfflineSpeech()
        }
    }

    @Composable
    private fun QuickLookupSheet() {
        val originState = container.settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
        val frameState = container.settings.practicePresentation.collectAsStateWithLifecycle()
        DisposableEffect(originState) {
            deliveryOriginState = originState
            onDispose { if (deliveryOriginState === originState) deliveryOriginState = null }
        }
        val witnessState = container.userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
        val origin = originState.value
        val frame = frameState.value
        val witness = witnessState.value
        val incoming = input
        val observedSource = active
        val observedReceipt = observedSource?.receipt
        val attachmentFlow = observedReceipt?.settingsAttachment?.isCurrent
        val attachmentCurrent = if (attachmentFlow != null) attachmentFlow.collectAsStateWithLifecycle().value else false
        LaunchedEffect(incoming, observedSource, observedReceipt, attachmentFlow, attachmentCurrent) {
            val currentSource = active
            val currentReceipt = currentSource?.receipt
            // A queued effect from an old external input must not clear a
            // newly installed one before Compose disposes the old effect.
            if (observedSource?.input === incoming && shouldRetireQuickLookupAttachment(
                    incoming, observedSource, observedReceipt, attachmentFlow,
                    input, currentSource, currentReceipt, currentReceipt?.settingsAttachment?.isCurrent,
                    attachmentFlow?.value == false,
                )) retireInput()
        }

        LaunchedEffect(incoming, resumed, origin, frame, witness) {
            // A newly delivered intent can replace input before this old
            // composition's queued lookup effect runs.
            if (incoming !== input) return@LaunchedEffect
            val old = active
            if (old != null) {
                // Never transfer a previous input to another owner, store, mode,
                // or away-and-back frame, even if the query text is identical.
                if (!gateCurrent(old) || (old.receipt != null && !current(old))) retireInput()
                return@LaunchedEffect
            }
            if (incoming == null || !resumed) return@LaunchedEffect
            // No origin may be minted here. Missing observations are masked,
            // while any positive changed frame/repository/physical mount or
            // different dictionary-mode epoch retires the original intake.
            if (frame !== incoming.frame || container.settings.practicePresentation.value !== incoming.frame ||
                container.dictionary !== incoming.repository || container.userData.currentLearnStoreWitness() !== incoming.witness ||
                (origin != null && origin != incoming.origin) || (witness != null && witness !== incoming.witness)) {
                retireInput()
                return@LaunchedEffect
            }
            if (origin == null || witness == null || !incoming.frame.allows(incoming.origin.owner)) return@LaunchedEffect
            if (!incoming.gate.admits(incoming.token, incoming.text, origin, frame, container.dictionary, witness,
                    resumed && lifecycle.currentState == Lifecycle.State.RESUMED)) { retireInput(); return@LaunchedEffect }
            val source = ActiveQuickLookup(incoming, originState, witnessState)
            active = source
            try {
                if (!gateCurrent(source)) return@LaunchedEffect
                val receipt = container.userData.captureLearnOwnerReceipt(incoming.origin.owner) ?: return@LaunchedEffect
                source.receipt = receipt
                if (!publish(source) { phase = QuickLookupPhase.LOADING }) return@LaunchedEffect
                val mode = source.origin.dictionaryMode
                val found = source.repository.search(source.input.text, mode, limit = 5)
                if (!admit(source)) return@LaunchedEffect
                val row = found.results.firstOrNull()
                if (row == null && found.results.isEmpty()) {
                    publish(source) { phase = QuickLookupPhase.NOT_FOUND }
                    return@LaunchedEffect
                }
                if (found.query != source.input.text || row == null ||
                    found.results.count { it.id == row.id } != 1 || row.language !in mode.languages) {
                    phase = QuickLookupPhase.UNAVAILABLE
                    return@LaunchedEffect
                }
                val detail = source.repository.detail(row.id, mode)
                if (!admit(source)) return@LaunchedEffect
                if (detail == null || !quickLookupDetailMatches(row, detail, mode)) {
                    phase = QuickLookupPhase.UNAVAILABLE
                    return@LaunchedEffect
                }
                publish(source) {
                    result = QuickLookupResult(source, detail)
                    phase = QuickLookupPhase.READY
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (active === source && gateCurrent(source)) {
                    result = null
                    phase = QuickLookupPhase.UNAVAILABLE
                }
            } finally {
                // A denied or lost owner cannot leave a false loading state.
                if (active === source && phase == QuickLookupPhase.LOADING) phase = QuickLookupPhase.UNAVAILABLE
            }
        }

        val visibleSource = active?.takeIf { current(it) && phase != QuickLookupPhase.UNAVAILABLE }
        val visibleResult = result?.takeIf(::resultCurrent)
        Box(
            modifier = Modifier.fillMaxSize().statusBarsPadding().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = ::dismissLookup,
            ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(visibleSource?.input?.text ?: stringResource(R.string.tab_dictionary),
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = ::dismissLookup, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    }
                    when {
                        visibleSource == null -> Text(stringResource(R.string.quick_lookup_unavailable_owned))
                        phase == QuickLookupPhase.LOADING -> Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.search_hint_generic))
                        }
                        phase == QuickLookupPhase.NOT_FOUND ->
                            Text(stringResource(R.string.entry_not_found), style = MaterialTheme.typography.titleMedium)
                        visibleResult != null -> {
                            val detail = visibleResult.detail
                            val mode = visibleResult.source.origin.dictionaryMode
                            if (detail.entry.headword != visibleResult.source.input.text) {
                                Text(stringResource(R.string.quick_lookup_matched_entry), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LanguageTag(detail.entry.language)
                                Text(detail.entry.stressedHeadword ?: detail.entry.headword,
                                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f))
                                IconButton(onClick = { speak(visibleResult) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = stringResource(R.string.listen),
                                        tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            val target = mode.translationTarget(detail.entry.language)
                            val translation = detail.translations[target].orEmpty().map { it.headword }
                                .filter { it.isNotBlank() }.distinct().take(4).joinToString(", ")
                            Text(if (translation.isBlank()) stringResource(R.string.quick_lookup_translation_unavailable) else translation,
                                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            detail.examples.firstOrNull()?.let { example ->
                                val text = listOfNotNull(example.textFor(mode.base), example.textFor(mode.partner))
                                    .filter { it.isNotBlank() }.joinToString(" — ")
                                if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (audioUnavailable) Text(stringResource(R.string.quick_lookup_offline_audio_unavailable),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(R.string.quick_lookup_qualified_actions_unavailable), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        else -> Text(stringResource(R.string.quick_lookup_unavailable_owned))
                    }
                }
            }
        }
    }
}

private fun Example.textFor(language: Language): String? = when (language) {
    Language.TAJIK -> tg
    Language.RUSSIAN -> ru
    Language.ENGLISH -> en
    Language.UZBEK -> uz
}
