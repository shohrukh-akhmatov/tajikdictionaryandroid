package com.shohlabs.langlearn.ui.search

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun localVoiceLanguage(mode: DictionaryMode): String? =
    listOf(mode.partner, mode.base).firstNotNullOfOrNull {
        when (it) {
            Language.ENGLISH -> "en-US"
            Language.RUSSIAN -> "ru-RU"
            Language.UZBEK -> "uz-UZ"
            Language.TAJIK -> null
        }
    }

internal data class LocalVoiceSearchFrame(
    val origin: DictionaryStudyOrigin,
    val practiceFrame: PracticePresentation,
    val revision: Any,
    val query: String,
    val locale: String,
)

/** Invoked inside the actual committed Settings admission, not while waiting
 * for it. Deferred OS results must never reenter this non-suspending action. */
internal fun dispatchCurrentVoiceAction(isCurrent: () -> Boolean, action: () -> Unit): Boolean {
    if (!isCurrent()) return false
    action()
    return true
}

/** Each explicit tap owns one original token; an old result cannot end or publish a successor. */
internal class LocalVoiceAttemptSlot<F> {
    data class Attempt<F>(val frame: F, val token: Any = Any())
    var current: Attempt<F>? by mutableStateOf(null)
        private set
    private var retired = false
    var actionEpoch: Any by mutableStateOf(Any())
        private set

    fun begin(frame: F, renderedEpoch: Any): Attempt<F>? {
        if (retired || current != null || renderedEpoch !== actionEpoch) return null
        actionEpoch = Any()
        return Attempt(frame).also { current = it }
    }

    fun owns(attempt: Attempt<F>, live: F?): Boolean =
        !retired && current === attempt && live == attempt.frame

    fun clear(attempt: Attempt<F>): Boolean {
        if (current !== attempt) return false
        current = null
        actionEpoch = Any()
        return true
    }

    fun invalidateRender() { actionEpoch = Any() }

    fun retire() {
        retired = true
        current = null
        actionEpoch = Any()
    }
}

private class OnDeviceVoiceSession {
    val slot = LocalVoiceAttemptSlot<LocalVoiceSearchFrame>()
    private var recognizer: SpeechRecognizer? = null

    fun clear(attempt: LocalVoiceAttemptSlot.Attempt<LocalVoiceSearchFrame>) {
        if (!slot.clear(attempt)) return
        val old = recognizer
        recognizer = null
        old?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
    }

    fun stop() {
        slot.current?.let(::clear)
        slot.invalidateRender()
    }
    fun retire() { stop(); slot.retire() }

    fun start(
        context: Context,
        attempt: LocalVoiceAttemptSlot.Attempt<LocalVoiceSearchFrame>,
        onResult: (String?) -> Unit,
    ) {
        if (!slot.owns(attempt, attempt.frame)) return
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                onResult(null)
                return
            }
            check(SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
            val local = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer = local
            local.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) = onResult(null)
                override fun onResults(results: Bundle?) {
                    onResult(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
                }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            local.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, attempt.frame.locale)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
        } catch (_: RuntimeException) {
            onResult(null)
        }
    }
}

internal data class LocalVoiceSearchAction(val listening: Boolean, val onClick: () -> Unit, val cancel: () -> Unit)

/** No eager microphone, external activity, default recognizer, or model download.
 * Permission result never starts recording; another explicit current tap is required. */
@Composable
internal fun rememberLocalVoiceSearchAction(
    context: Context,
    viewModel: SearchViewModel,
    renderedMode: DictionaryMode,
    renderedQuery: String,
    exploreVisible: Boolean,
    isExploreVisible: () -> Boolean,
): LocalVoiceSearchAction? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val resultHandler = remember { Handler(Looper.getMainLooper()) }
    val session = remember(viewModel, lifecycle, context) { OnDeviceVoiceSession() }
    val origin by viewModel.voiceDictionaryOrigin.collectAsStateWithLifecycle()
    val practiceFrame by viewModel.voicePracticeFrame.collectAsStateWithLifecycle()
    val revision by viewModel.voiceRevision.collectAsStateWithLifecycle()
    val frame = origin?.takeIf { exploreVisible && it.dictionaryMode == renderedMode &&
        (it.owner.registered || it.owner.admitsAdultFeature) && practiceFrame.allows(it.owner) }?.let { current ->
        localVoiceLanguage(renderedMode)?.let { LocalVoiceSearchFrame(current, practiceFrame, revision, renderedQuery, it) }
    }
    val liveFrame by rememberUpdatedState(frame)
    val availableNow = { lifecycle.currentState == Lifecycle.State.RESUMED && isExploreVisible() }
    val notifyUnavailable = { Toast.makeText(context, R.string.local_voice_search_unavailable, Toast.LENGTH_SHORT).show() }
    var permissionPending by remember(session) { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionPending = false
        // No recording or query change from a delayed permission callback.
    }
    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) session.stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            session.retire()
            lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(session, frame) {
        session.slot.current?.let { if (!session.slot.owns(it, liveFrame)) session.clear(it) }
    }
    val currentAttempt = session.slot.current
    val renderedEpoch = session.slot.actionEpoch
    // Bounded one-shot watchdog, canceled with the attempt or mounted screen.
    LaunchedEffect(session, currentAttempt) {
        if (currentAttempt != null) {
            delay(20_000)
            if (session.slot.owns(currentAttempt, liveFrame) && availableNow() &&
                viewModel.voiceFrameCurrent(currentAttempt.frame)) notifyUnavailable()
            session.clear(currentAttempt)
        }
    }
    if (!exploreVisible) return null
    return LocalVoiceSearchAction(listening = currentAttempt != null, cancel = session::stop, onClick = {
        val captured = frame
        if (currentAttempt != null) {
            session.clear(currentAttempt)
        } else if (availableNow() && captured != null && liveFrame == captured && viewModel.voiceFrameCurrent(captured)) {
            val attempt = session.slot.begin(captured, renderedEpoch)
            if (attempt != null) {
                fun owns() = availableNow() && session.slot.owns(attempt, liveFrame) && viewModel.voiceFrameCurrent(captured)
                scope.launch {
                    try {
                        val dispatched = viewModel.withCurrentVoiceSearchAction(captured, ::owns) action@{
                            // Check provider and permission immediately before the
                            // actual OS action while the same owner origin is admitted.
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                                !runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)) {
                                if (owns()) notifyUnavailable()
                                session.clear(attempt)
                                return@action
                            }
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                if (owns() && !permissionPending) {
                                    permissionPending = true
                                    Toast.makeText(context, R.string.local_voice_search_permission, Toast.LENGTH_SHORT).show()
                                    try { if (owns()) permission.launch(Manifest.permission.RECORD_AUDIO) else permissionPending = false }
                                    catch (_: RuntimeException) {
                                        permissionPending = false
                                        if (owns()) notifyUnavailable()
                                    }
                                }
                                session.clear(attempt)
                                return@action
                            }
                            if (!owns()) { session.clear(attempt); return@action }
                            session.start(context, attempt) { spoken ->
                                // Some provider failures are synchronous. Always
                                // post completion outside the Settings fence.
                                resultHandler.post {
                                    if (owns()) scope.launch {
                                        try {
                                            if (spoken.isNullOrBlank() ||
                                                !viewModel.acceptVoiceSearch(captured, spoken, ::owns)) {
                                                if (owns()) notifyUnavailable()
                                            }
                                        } finally { session.clear(attempt) }
                                    } else session.clear(attempt)
                                }
                            }
                        }
                        if (!dispatched) session.clear(attempt)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        session.clear(attempt)
                        throw cancelled
                    } catch (_: RuntimeException) {
                        if (owns()) notifyUnavailable()
                        session.clear(attempt)
                    } catch (_: java.io.IOException) {
                        if (owns()) notifyUnavailable()
                        session.clear(attempt)
                    }
                }
            }
        } else if (availableNow() && liveFrame == captured) {
            notifyUnavailable()
        }
    })
}
