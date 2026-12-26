package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.ui.components.AssessmentKeyboard
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.domain.model.DiagnosticAnswerGrader
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One exact mounted quiz card. Player completion is a technical receipt, not proof a human heard it. */
internal class ListeningClipEvidence {
    var isActive: Boolean = true
        private set
    private var playback: Any? = null
    private var completed = false
    private var graded = false

    fun begin(): Any? {
        if (!isActive || graded) return null
        completed = false
        return Any().also { playback = it }
    }

    fun complete(token: Any): Boolean {
        if (!isActive || playback !== token || completed || graded) return false
        completed = true
        return true
    }

    fun fail(token: Any) {
        if (playback !== token) return
        playback = null
        completed = false
    }

    fun canGrade(): Boolean = isActive && completed && !graded
    fun grade(): Boolean {
        if (!canGrade()) return false
        graded = true
        return true
    }
    fun retire() {
        isActive = false
        playback = null
        completed = false
    }
}

/** A failed attempt is not proof that the packaged asset is absent. */
internal fun listeningClipActionLabel(
    hasAsset: Boolean, preparing: Boolean, playing: Boolean,
    failed: Boolean, completed: Boolean,
): Int? = if (!hasAsset) null else when {
    preparing -> R.string.listening_clip_preparing
    playing -> R.string.listening_clip_playing
    failed -> R.string.search_retry
    completed -> R.string.listening_clip_replay
    else -> R.string.listening_play_audio
}

/** Never present the exact heard answer as a fallback clue. */
internal fun listeningFallbackClue(
    card: WordCardCandidate, studyMode: DictionaryMode,
    audioLang: Language, targetSentence: String,
): String? {
    if (card.language != studyMode.base) return null
    val clue = when (audioLang) {
        studyMode.partner -> card.headword
        studyMode.base -> card.preview
        else -> return null
    }.trim()
    val normalizedTarget = DiagnosticAnswerGrader.normalize(targetSentence)
    val normalizedClue = DiagnosticAnswerGrader.normalize(clue)
    if (normalizedTarget.isBlank() || normalizedClue.isBlank()) return null
    val answerAsWord = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(normalizedTarget)}(?![\\p{L}\\p{N}])")
    return clue.takeUnless { answerAsWord.containsMatchIn(normalizedClue) }
}

internal fun listeningClipPath(path: String?): String? {
    val raw = path ?: return null
    val normalized = if (raw.startsWith("audio/")) raw else "audio/$raw"
    return normalized.takeIf {
        it.length <= 250 && it.matches(Regex("audio/[A-Za-z0-9_./-]+\\.(mp3|m4a|wav|ogg)")) &&
            it.split('/').none { segment -> segment.isEmpty() || segment == "." || segment == ".." }
    }
}

/**
 * One screen-owned player, with distinct preparation and successful completion
 * receipts. All asset/native I/O happens outside learner/Settings mutexes.
 * Call from the mounted UI scope. An old callback cannot release a successor.
 */
internal class ListeningLocalPlayer(private val context: Context) {
    private class Attempt(val media: MediaPlayer, val ownershipToken: Any) {
        val prepared = CompletableDeferred<Boolean>()
        val finished = CompletableDeferred<Boolean>()
        var started = false
        var failed = false
        var focusRequest: AudioFocusRequest? = null
        var focusGranted = false
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var active: Attempt? = null
    var playing by mutableStateOf(false)
        private set
    var preparing by mutableStateOf(false)
        private set

    fun stop(ownershipToken: Any? = null) {
        val attempt = active ?: return
        if (ownershipToken != null && attempt.ownershipToken !== ownershipToken) return
        active = null // retire before callbacks or resource release
        playing = false
        preparing = false
        attempt.prepared.complete(false)
        attempt.finished.complete(false)
        runCatching { attempt.media.setOnPreparedListener(null); attempt.media.setOnCompletionListener(null); attempt.media.setOnErrorListener(null) }
        runCatching { attempt.media.release() }
        if (attempt.focusGranted) {
            val manager = audioManager
            if (manager != null) {
                runCatching {
                    attempt.focusRequest?.let { manager.abandonAudioFocusRequest(it) }
                }
            }
        }
    }

    private fun focus(attempt: Attempt): Boolean {
        val manager = audioManager ?: return false
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            // minSdk 26: this listener uses the main handler supplied below.
            if (change < 0 && active === attempt) {
                attempt.failed = true
                stop()
            }
        }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(listener, mainHandler).build()
        attempt.focusRequest = request
        val granted = manager.requestAudioFocus(request)
        attempt.focusGranted = granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (attempt.focusGranted && active !== attempt) {
            runCatching { manager.abandonAudioFocusRequest(request) }
            attempt.focusGranted = false
        }
        return attempt.focusGranted && active === attempt
    }

    suspend fun play(path: String, rate: Float, ownershipToken: Any, current: () -> Boolean,
                     admit: suspend () -> Boolean): Boolean {
        if (!current() || listeningClipPath(path) != path || !rate.isFinite() || rate !in 0.5f..2f) return false
        stop()
        val candidate = try { MediaPlayer() } catch (_: Exception) { return false }
        val attempt = Attempt(candidate, ownershipToken)
        active = attempt
        preparing = true
        try {
            if (!current() || !admit() || !current() || active !== attempt) return false
            candidate.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            context.assets.openFd(path).use { afd ->
                candidate.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            candidate.setOnPreparedListener { if (active === attempt) attempt.prepared.complete(true) }
            candidate.setOnCompletionListener {
                if (active === attempt && attempt.started && !attempt.failed) attempt.finished.complete(true)
            }
            candidate.setOnErrorListener { _, _, _ ->
                if (active === attempt) {
                    attempt.failed = true
                    attempt.prepared.complete(false)
                    attempt.finished.complete(false)
                }
                true
            }
            if (!current() || active !== attempt) return false
            candidate.prepareAsync()
            if (withTimeoutOrNull(10_000L) { attempt.prepared.await() } != true ||
                attempt.finished.isCompleted || !current() || active !== attempt) return false
            // Focus and prepared-player operations are outside owner locks.
            if (!focus(attempt) || !current() || active !== attempt) return false
            // Exact event-time owner admission immediately before the native
            // dispatch. There is no asset/SDK I/O inside the admission callback.
            if (!admit() || !current() || active !== attempt || attempt.finished.isCompleted) return false
            attempt.started = true
            candidate.start()
            if (rate != 1f) {
                if (!current() || active !== attempt) return false
                candidate.playbackParams = candidate.playbackParams.setSpeed(rate)
            }
            preparing = false
            playing = true
            val completed = withTimeoutOrNull(30_000L) { attempt.finished.await() } == true
            // No error/stop/timeout counts as a successful clip.
            return completed && !attempt.failed && current() && active === attempt
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        } finally {
            if (active === attempt) stop()
        }
    }
}

/** Raw UTF-8 admission precedes whitespace scan and grading. Keep the edit itself recoverable. */
internal fun listeningTypedAnswerAdmitted(text: String): Boolean =
    WordGameTypingAdmission.fits(text) && text.isNotBlank()

/** Immutable local draft; changing any input or generation invalidates the queued result. */
internal data class ListeningAnswerDraft(
    val generation: Any, val mode: String, val text: String, val tiles: List<Int>,
) {
    fun matches(current: ListeningAnswerDraft): Boolean = generation === current.generation &&
        mode == current.mode && text == current.text && tiles == current.tiles
}

private enum class QuizInputMode(val labelRes: Int) {
    CLOZE(R.string.loc_learning_cloze_blank),
    TILES(R.string.loc_learning_word_tiles),
}

@Composable
private fun analyzeConnectedSpeechNotes(sentence: String): List<String> {
    val notes = ArrayList<String>()
    val lower = sentence.lowercase()
    if (Regex("\\b\\w+'(t|s|re|ve|ll|d|m)\\b").containsMatchIn(lower)) {
        notes += stringResource(R.string.loc_learning_connected_contractions)
    }
    val weakForms = listOf("to", "for", "of", "the", "and", "a", "an", "at")
        .filter { Regex("\\b$it\\b").containsMatchIn(lower) }
    if (weakForms.isNotEmpty()) {
        notes += stringResource(R.string.loc_learning_connected_weak, weakForms.take(4).joinToString(", "))
    }
    if (Regex("[bcdfghjklmnpqrstvwxyz]\\s+[aeiou]").containsMatchIn(lower)) {
        notes += stringResource(R.string.loc_learning_connected_linking)
    }
    if (notes.isEmpty()) {
        notes += stringResource(R.string.loc_learning_connected_stress)
    }
    return notes
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListeningQuizCard(
    card: WordCardCandidate,
    studyMode: DictionaryMode,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    audioCatalog: PrebundledAudioCatalog = PrebundledAudioCatalog.Empty,
    evidence: ListeningClipEvidence,
    current: () -> Boolean,
    admit: suspend (() -> Unit) -> Boolean,
    registerAudioRetirement: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val clozeData = remember(card, studyMode) {
        WordGameEngine.clozePromptAndAnswers(card, studyMode)
    }

    val partnerLang = studyMode.partner
    val targetSentence = remember(card, clozeData, studyMode) {
        clozeData?.first?.fullSentence?.takeIf { it.isNotBlank() }
            ?: card.examplePartner?.takeIf { it.isNotBlank() }
            ?: card.headword
    }
    val audioLang = remember(card, clozeData, partnerLang) {
        if (clozeData != null || !card.examplePartner.isNullOrBlank()) partnerLang else card.language
    }
    val fallbackClue = remember(card, studyMode, audioLang, targetSentence, clozeData) {
        if (clozeData == null) listeningFallbackClue(card, studyMode, audioLang, targetSentence) else null
    }
    val bundledAsset = remember(evidence, audioCatalog, targetSentence, audioLang) {
        // No numeric entry fallback: the file must name this exact language/text.
        listeningClipPath(audioCatalog.audioAssetFor(audioLang, targetSentence))
    }

    val sentenceTokens = remember(targetSentence) {
        targetSentence.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    val shuffledTiles = remember(evidence, sentenceTokens) {
        sentenceTokens.withIndex().shuffled()
    }
    val pickedTileIndices = remember(evidence) { mutableStateListOf<Int>() }

    var inputMode by remember(evidence) {
        mutableStateOf(
            if (clozeData != null) QuizInputMode.CLOZE
            else if (sentenceTokens.size >= 2) QuizInputMode.TILES
            else QuizInputMode.CLOZE,
        )
    }
    var typedInput by remember(evidence) { mutableStateOf("") }
    var isSubmitted by remember(evidence) { mutableStateOf(false) }
    var isCorrect by remember(evidence) { mutableStateOf(false) }
    var showConnectedSpeech by remember(evidence) { mutableStateOf(false) }
    val connectedNotes = analyzeConnectedSpeechNotes(targetSentence)

    val localPlayer = remember(context, evidence) { ListeningLocalPlayer(context) }
    var clipCompleted by remember(evidence) { mutableStateOf(false) }
    var clipFailed by remember(evidence) { mutableStateOf(false) }
    var clipBusy by remember(evidence) { mutableStateOf(false) }
    var draftGeneration by remember(evidence) { mutableStateOf(Any()) }
    var pendingAnswer by remember(evidence) { mutableStateOf<Any?>(null) }

    DisposableEffect(evidence, localPlayer) {
        registerAudioRetirement { localPlayer.stop() }
        onDispose { localPlayer.stop() }
    }

    fun draft() = ListeningAnswerDraft(
        draftGeneration, inputMode.name,
        if (inputMode == QuizInputMode.CLOZE) typedInput else "",
        if (inputMode == QuizInputMode.TILES) pickedTileIndices.toList() else emptyList(),
    )
    fun canEdit() = current() && !isSubmitted && pendingAnswer == null
    fun edit(action: () -> Unit) {
        if (!canEdit()) return
        draftGeneration = Any()
        action()
    }

    fun playClip() {
        if (!current() || isSubmitted || clipBusy || pendingAnswer != null) return
        val path = bundledAsset ?: return
        val token = evidence.begin() ?: return
        clipCompleted = false
        clipFailed = false
        clipBusy = true
        scope.launch {
            var confirmed = false
            try {
                val completed = localPlayer.play(path, 1f, token, current) { admit { } }
                if (!current()) return@launch
                var published = false
                val admitted = admit {
                    if (current() && completed && evidence.complete(token)) {
                        clipCompleted = true
                        published = true
                    }
                }
                confirmed = admitted && published
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A clean failed playback/admission has no assessment credit.
            } finally {
                if (!confirmed) {
                    evidence.fail(token)
                    if (current()) {
                        clipCompleted = false
                        clipFailed = true
                    }
                }
                clipBusy = false
            }
        }
    }

    fun checkAnswer() {
        if (!current() || isSubmitted || clipBusy || !clipCompleted || !evidence.canGrade() || pendingAnswer != null) return
        // Refuse an oversized draft before snapshotting or synchronously grading.
        if (inputMode == QuizInputMode.CLOZE && !listeningTypedAnswerAdmitted(typedInput)) return
        val captured = draft()
        if (captured.mode != QuizInputMode.CLOZE.name && captured.tiles.isEmpty()) return
        val attempt = Any()
        pendingAnswer = attempt // reserve at tap, before any suspended admission
        val match = if (captured.mode == QuizInputMode.CLOZE.name) {
            val accepted = clozeData?.second ?: listOf(targetSentence)
            DiagnosticAnswerGrader.gradeBlank(captured.text, accepted, typoTolerance = true)
        } else {
            val assembled = captured.tiles.mapNotNull { idx -> sentenceTokens.getOrNull(idx) }.joinToString(" ")
            DiagnosticAnswerGrader.normalize(assembled) == DiagnosticAnswerGrader.normalize(targetSentence)
        }
        scope.launch {
            var applied = false
            try {
                admit {
                    if (!current() || pendingAnswer !== attempt || !captured.matches(draft()) ||
                        isSubmitted || !clipCompleted || !evidence.grade()) return@admit
                    isCorrect = match
                    isSubmitted = true
                    applied = true
                }
                if (applied && current()) keyboardController?.hide()
            } finally {
                if (pendingAnswer === attempt) pendingAnswer = null
            }
        }
    }

    // Until this exact card and owner are still mounted, never show its draft.
    if (!current()) return

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .responsiveWidth()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (clozeData != null && sentenceTokens.size >= 2) {
                AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuizInputMode.entries.forEach { modeOption ->
                        FilterChip(
                            selected = inputMode == modeOption,
                            enabled = canEdit(),
                            onClick = { edit { inputMode = modeOption } },
                            label = { Text(stringResource(modeOption.labelRes)) },
                        )
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val clipAction = listeningClipActionLabel(
                        hasAsset = bundledAsset != null,
                        preparing = localPlayer.preparing || (clipBusy && !localPlayer.playing),
                        playing = localPlayer.playing, failed = clipFailed, completed = clipCompleted,
                    )
                    if (clipAction != null) {
                        Button(
                            enabled = !isSubmitted && !clipBusy && pendingAnswer == null && current(),
                            onClick = { playClip() },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(clipAction))
                        }
                        if (clipFailed && !clipBusy) Text(stringResource(R.string.listening_clip_retry_hint),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(stringResource(R.string.listening_clip_unavailable),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(stringResource(R.string.listening_local_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)

                    val prompt = clozeData?.first
                    if (inputMode == QuizInputMode.CLOZE) {
                        if (prompt != null) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (prompt.prefix.isNotEmpty()) {
                                    Text(
                                        text = prompt.prefix,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 19.sp,
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                    )
                                }
                                AssessmentKeyboard {
                                    OutlinedTextField(
                                        value = typedInput,
                                        onValueChange = { value -> edit { typedInput = value } },
                                        enabled = canEdit(),
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                        ),
                                        placeholder = { Text("____") },
                                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = { checkAnswer() }),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                        ),
                                        modifier = Modifier
                                            .widthIn(min = 110.dp, max = 220.dp)
                                            .bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = card.entryId)
                                            .padding(horizontal = 4.dp),
                                    )
                                }
                                if (prompt.suffix.isNotEmpty()) {
                                    Text(
                                        text = prompt.suffix,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 19.sp,
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                    )
                                }
                            }
                            if (!prompt.translationTg.isNullOrBlank()) {
                                Text(
                                    text = prompt.translationTg,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            fallbackClue?.let { clue ->
                                Text(
                                    text = clue,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            AssessmentKeyboard {
                                OutlinedTextField(
                                    value = typedInput,
                                    onValueChange = { value -> edit { typedInput = value } },
                                    enabled = canEdit(),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { checkAnswer() }),
                                    label = { Text(stringResource(R.string.loc_learning_type_hear)) },
                                    modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = card.entryId),
                                )
                            }
                        }

                        if (!isSubmitted && !WordGameTypingAdmission.fits(typedInput)) {
                            Text(
                                stringResource(R.string.sentence_check_too_long),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        SpecialCharKeyboardBar(
                            targetLanguage = audioLang,
                            onInsert = { value -> edit { typedInput += value } },
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.loc_learning_tap_order),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            FlowRow(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (pickedTileIndices.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.loc_learning_tap_tiles),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    pickedTileIndices.forEachIndexed { pos, tokIdx ->
                                        val word = sentenceTokens[tokIdx]
                                        val tokenMismatch = isSubmitted &&
                                            pos < sentenceTokens.size &&
                                            !DiagnosticAnswerGrader.normalize(word)
                                                .equals(DiagnosticAnswerGrader.normalize(sentenceTokens[pos]), ignoreCase = true)
                                        FilterChip(
                                            selected = !tokenMismatch,
                                            enabled = canEdit(),
                                            onClick = { edit { if (pos in pickedTileIndices.indices) pickedTileIndices.removeAt(pos) } },
                                            label = {
                                                Text(
                                                    text = word,
                                                    color = if (tokenMismatch) MaterialTheme.colorScheme.error else Color.Unspecified,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            shuffledTiles.forEach { indexed ->
                                val alreadyPicked = indexed.index in pickedTileIndices
                                if (!alreadyPicked) {
                                    FilterChip(
                                        selected = false,
                                        enabled = canEdit(),
                                        onClick = { edit { if (indexed.index !in pickedTileIndices) pickedTileIndices.add(indexed.index) } },
                                        label = { Text(indexed.value) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AppCard(onClick = { if (current()) showConnectedSpeech = !showConnectedSpeech }) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.loc_learning_why_sound),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (showConnectedSpeech) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                        )
                    }
                    AnimatedVisibility(visible = showConnectedSpeech) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            connectedNotes.forEach { note ->
                                Text(
                                    text = "• $note",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedVisibility(
                visible = isSubmitted,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val ext = LocalExtendedColors.current
                val bannerBg = if (isCorrect) ext.successContainer else ext.errorContainer
                val bannerContent = if (isCorrect) ext.success else ext.error

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = bannerBg,
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isCorrect) Icons.Default.Check else Icons.Default.Close,
                                contentDescription = null,
                                tint = bannerContent,
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = stringResource(if (isCorrect) R.string.game_correct else R.string.loc_learning_check_transcript),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = bannerContent,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = targetSentence,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = bannerContent,
                                )
                            }
                        }
                    }
                }
            }

            if (!isSubmitted) {
                val canSubmit = if (inputMode == QuizInputMode.CLOZE) {
                    listeningTypedAnswerAdmitted(typedInput)
                } else {
                    pickedTileIndices.isNotEmpty()
                }
                Button(
                    onClick = { checkAnswer() },
                    enabled = canSubmit && !clipBusy && clipCompleted && evidence.canGrade() && pendingAnswer == null && current(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(text = stringResource(R.string.lu_action_submit), fontSize = 16.sp)
                }
                TextButton(
                    onClick = { if (current()) onNext() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.listening_skip_without_credit))
                }
            } else {
                Button(
                    onClick = { if (current()) onNext() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCorrect) LocalExtendedColors.current.success else MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(text = stringResource(R.string.listening_next_card), fontSize = 16.sp)
                }
            }
        }
    }
}
