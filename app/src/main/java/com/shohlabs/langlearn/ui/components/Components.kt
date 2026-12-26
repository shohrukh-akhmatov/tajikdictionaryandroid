package com.shohlabs.langlearn.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.UUID
import java.util.concurrent.Executors
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.core.audio.SentenceAudioPlayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.ui.res.stringResource
import com.shohlabs.langlearn.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.ui.theme.LocalLanguageColors
import java.util.Locale

/** Unified rounded surface card matching the 16-20dp Material 3 design language. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.5.dp,
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.5.dp,
        ) {
            Column(content = content)
        }
    }
}

/** Consistent section header on an 8-point grid. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Small colored chip: TJ / RU / EN. */
@Composable
fun LanguageTag(language: Language, modifier: Modifier = Modifier) {
    val color = LocalLanguageColors.current.of(language)
    val languageDescription = localizedLangName(language)
    Box(
        modifier = modifier
            .background(color.copy(alpha = 0.13f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
            .semantics { contentDescription = languageDescription },
    ) {
        Text(
            text = language.tag,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Subtle part-of-speech pill (noun, verb, adj.). */
@Composable
fun PosBadge(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun localizedLangName(lang: Language): String = when (lang) {
    Language.TAJIK -> stringResource(R.string.lang_tajik)
    Language.RUSSIAN -> stringResource(R.string.lang_russian)
    Language.ENGLISH -> stringResource(R.string.lang_english)
    Language.UZBEK -> stringResource(R.string.lang_uzbek)
}

/** Compact flag + short-code trigger that opens a spacious language-pair bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeSwitcher(
    mode: DictionaryMode,
    onModeChange: (DictionaryMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val pickerLabel = stringResource(R.string.dictionary_language_title)
    val currentValue = "${localizedLangName(mode.base)} ⇄ ${localizedLangName(mode.partner)}"
    Box(modifier = modifier.wrapContentWidth()) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            modifier = Modifier.semantics {
                contentDescription = "$pickerLabel: $currentValue"
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = mode.base.flag,
                    fontSize = 13.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = mode.compactTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = mode.partner.flag,
                    fontSize = 13.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (expanded) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { expanded = false },
                sheetState = sheetState,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 24.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        Text(
                            text = pickerLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.dictionary_language_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val ordered = DictionaryMode.entries
                    ordered.forEachIndexed { index, item ->
                        if (index > 0 && ordered[index - 1].base != item.base) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                        }
                        val selected = item == mode
                        Surface(
                            onClick = {
                                expanded = false
                                if (item != mode) onModeChange(item)
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 58.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = item.flagPair,
                                    fontSize = 20.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "${localizedLangName(item.base)} ⇄ ${localizedLangName(item.partner)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                Icon(
                                    imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Sleek quick-insert keycap row for Tajik letters missing on Russian keyboards. */
@Composable
fun TajikLettersRow(onLetter: (Char) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .keyboardDismissExempt()
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TAJIK_LETTERS.forEach { letter ->
            Surface(
                onClick = { onLetter(letter) },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 36.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

val TAJIK_LETTERS = listOf('ғ', 'ӣ', 'қ', 'ӯ', 'ҳ', 'ҷ')
val UZBEK_LETTERS = listOf("oʻ", "gʻ", "ʼ", "sh", "ch")
val RUSSIAN_LETTERS = listOf('ё', 'ъ', 'ь')

@Composable
fun SpecialCharKeyboardBar(
    targetLanguage: Language,
    onInsert: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keys = when (targetLanguage) {
        Language.TAJIK -> TAJIK_LETTERS.map { it.toString() }
        Language.UZBEK -> UZBEK_LETTERS
        Language.RUSSIAN -> RUSSIAN_LETTERS.map { it.toString() }
        Language.ENGLISH -> emptyList()
    }
    if (keys.isEmpty()) return
    Row(
        modifier = modifier
            .keyboardDismissExempt()
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        keys.forEach { token ->
            Surface(
                onClick = { onInsert(token) },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 40.dp)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = token,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
fun ParentGateDialog(
    onSuccess: () -> Unit,
    onDismiss: () -> Unit,
) {
    val a = remember { (3..9).random() }
    val b = remember { (4..9).random() }
    var answer by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidx.compose.ui.res.stringResource(com.shohlabs.langlearn.R.string.parent_gate_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(androidx.compose.ui.res.stringResource(com.shohlabs.langlearn.R.string.parent_gate_prompt, a, b))
                androidx.compose.material3.OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it.filter { ch -> ch.isDigit() }; wrong = false },
                    singleLine = true,
                    isError = wrong,
                    label = { Text("?") },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (answer.toIntOrNull() == a + b) onSuccess() else wrong = true
                },
            ) {
                Text(androidx.compose.ui.res.stringResource(com.shohlabs.langlearn.R.string.continue_learning))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(androidx.compose.ui.res.stringResource(com.shohlabs.langlearn.R.string.cancel))
            }
        },
    )
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shape = RoundedCornerShape(12.dp)) {
                Text(actionLabel)
            }
        }
    }
}

/** Metadata from the Android engine, not an instruction to fetch a voice. */
internal data class InstalledTtsVoice<T>(
    val native: T,
    val name: String,
    val locale: Locale,
    val networkRequired: Boolean,
    val installed: Boolean,
)

internal fun <T> chooseInstalledOfflineVoice(
    preferred: Locale, voices: Iterable<InstalledTtsVoice<T>>,
): InstalledTtsVoice<T>? =
    voices.asSequence()
        .filter { it.installed && !it.networkRequired && it.name.isNotBlank() &&
            preferred.language.isNotBlank() && it.locale.language == preferred.language }
        .minWithOrNull(compareBy<InstalledTtsVoice<T>>(
            { if (it.locale == preferred) 0 else 1 },
            { it.locale.toLanguageTag() }, { it.name },
        ))

internal fun <T> confirmsInstalledOfflineVoice(
    expected: InstalledTtsVoice<T>, observed: InstalledTtsVoice<T>?, preferred: Locale,
): Boolean = observed != null &&
    expected.installed && !expected.networkRequired && expected.name.isNotBlank() &&
    observed.installed && !observed.networkRequired &&
    preferred.language.isNotBlank() && observed.locale.language == preferred.language &&
    observed.name == expected.name && observed.locale == expected.locale

private val ttsInitExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "TtsSpeakerInit").apply { isDaemon = true }
}

/** A resumed surface earns a fresh local visit. Retirement is permanent;
 * callbacks carrying an old visit cannot use a resumed replacement. */
@Stable
internal class TtsPlaybackSurface(initiallyActive: Boolean) {
    private val visitState = mutableStateOf<Any?>(if (initiallyActive) Any() else null)
    @Volatile private var retired = false

    fun current(): Any? = visitState.value.takeUnless { retired }
    fun admits(expected: Any?): Boolean = expected != null && current() === expected
    @Synchronized fun resume() {
        if (!retired && visitState.value == null) visitState.value = Any()
    }
    @Synchronized fun pause(): Any? = visitState.value.also { visitState.value = null }
    @Synchronized fun retire(): Any? {
        retired = true
        return pause()
    }
}

/** Main-looper gate for the shared engine and bundled player. A stop belongs
 * only to the surface/visit that successfully acquired playback. */
internal class TtsPlaybackOwnership {
    class Receipt(val surface: TtsPlaybackSurface, val visit: Any)
    private var active: Receipt? = null

    fun acquire(surface: TtsPlaybackSurface, visit: Any): Receipt? {
        if (!surface.admits(visit)) return null
        return Receipt(surface, visit).also { active = it }
    }

    fun current(receipt: Receipt): Boolean =
        active === receipt && receipt.surface.admits(receipt.visit)

    fun release(surface: TtsPlaybackSurface, visit: Any): Boolean {
        val held = active ?: return false
        if (held.surface !== surface || held.visit !== visit) return false
        active = null
        return true
    }

    fun clear() { active = null }
}

/** Lightweight per-surface facade over one retained native TTS engine. */
@Stable
class TtsSpeaker private constructor(
    private val core: TtsSpeakerCore,
    private val surface: TtsPlaybackSurface,
    private val ownsCore: Boolean,
) {
    constructor(context: Context, audioPlayer: SentenceAudioPlayer? = null) :
        this(TtsSpeakerCore(context, audioPlayer), TtsPlaybackSurface(true), true)

    internal fun surfaceHandle(initiallyActive: Boolean): TtsSpeaker =
        TtsSpeaker(core, TtsPlaybackSurface(initiallyActive), false)

    val isReady: Boolean get() = surface.current() != null && core.isReady
    val hasTajikVoice: Boolean get() = surface.current() != null && core.hasTajikVoice
    val hasUzbekVoice: Boolean get() = surface.current() != null && core.hasUzbekVoice

    fun canSpeak(language: Language, text: String = ""): Boolean =
        surface.current() != null && core.canSpeak(language, text)

    fun speak(text: String, language: Language, speechRate: Float = 1.0f, utteranceId: String = "utterance") {
        val visit = surface.current() ?: return
        core.speak(surface, visit, text, language, speechRate, utteranceId)
    }

    fun stop() {
        val visit = surface.current() ?: return
        core.stop(surface, visit)
    }

    internal fun resumeSurface() = surface.resume()
    internal fun pauseSurface() { surface.pause()?.let { core.stop(surface, it) } }

    fun shutdown() {
        val visit = surface.retire()
        if (ownsCore) core.shutdown()
        else if (visit != null) core.stop(surface, visit)
    }
}

private class TtsSpeakerCore(
    context: Context,
    private val audioPlayer: SentenceAudioPlayer? = null,
) {
    private val appContext = context.applicationContext
    var isReady by mutableStateOf(false)
        private set
    private var offlineLanguages by mutableStateOf<Set<Language>>(emptySet())
    val hasTajikVoice: Boolean get() = Language.TAJIK in offlineLanguages
    val hasUzbekVoice: Boolean get() = Language.UZBEK in offlineLanguages

    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val speakerId = UUID.randomUUID().toString()
    private var focusRequest: AudioFocusRequest? = null
    private var speakToken = 0L
    private val playbackOwnership = TtsPlaybackOwnership()
    private var activeUtteranceId: String? = null
    private val ttsLock = Any()
    @Volatile private var isShutDown = false
    @Volatile private var tts: TextToSpeech? = null

    init {
        ttsInitExecutor.execute {
            if (isShutDown) return@execute
            val created = try {
                TextToSpeech(appContext) { status -> onEngineInit(status) }
            } catch (_: RuntimeException) { null }
            val shouldShutdown = synchronized(ttsLock) {
                if (isShutDown) {
                    true
                } else {
                    tts = created
                    false
                }
            }
            if (shouldShutdown) {
                try { created?.shutdown() } catch (_: RuntimeException) { }
            }
        }
    }

    private fun onEngineInit(status: Int) {
        // The engine can finish initializing after disposal. Keep listener setup
        // and Binder voice enumeration off the main thread.
        ttsInitExecutor.execute {
            if (isShutDown) return@execute
            val engine = synchronized(ttsLock) { tts } ?: return@execute
            if (status != TextToSpeech.SUCCESS) {
                mainHandler.post { if (!isShutDown) isReady = false }
                return@execute
            }
            val listenerInstalled = try {
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { finishTts(utteranceId) }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { finishTts(utteranceId) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finishTts(utteranceId, failed = true) }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        finishTts(utteranceId, failed = true, errorCode = errorCode)
                    }
                }) == TextToSpeech.SUCCESS
            } catch (_: RuntimeException) { false }
            if (listenerInstalled) {
                val voices = readVoiceCatalog(engine)
                mainHandler.post {
                    if (!isShutDown) {
                        updateOfflineLanguages(voices)
                        isReady = true
                    }
                }
            } else {
                mainHandler.post { if (!isShutDown) isReady = false }
            }
        }
    }

    // Engine callbacks may arrive on arbitrary threads, including after a
    // queue flush. Only the exact current utterance can release its focus.
    private fun finishTts(utteranceId: String?, failed: Boolean = false, errorCode: Int? = null) {
        mainHandler.post {
            if (isShutDown || utteranceId == null || activeUtteranceId != utteranceId) return@post
            if (failed) {
                if (errorCode == null) Log.w("TtsSpeaker", "TTS utterance error")
                else Log.w("TtsSpeaker", "TTS utterance error code=$errorCode")
            }
            retireTtsFocus()
        }
    }

    private fun requestTtsFocus(): Boolean {
        val am = audioManager ?: return true
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun retireTtsFocus() {
        val hadUtterance = activeUtteranceId != null
        activeUtteranceId = null
        if (!hadUtterance) return
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: RuntimeException) { }
    }

    private val ttsInstance: TextToSpeech? get() = tts

    private fun preferredLocale(language: Language): Locale = when (language) {
        Language.RUSSIAN -> Locale.forLanguageTag("ru")
        Language.ENGLISH -> Locale.US
        Language.TAJIK -> Locale.forLanguageTag("tg")
        Language.UZBEK -> Locale.forLanguageTag("uz")
    }

    private fun observeVoice(voice: Voice?): InstalledTtsVoice<Voice>? = try {
        if (voice == null) null else {
            val name = voice.name
            val locale = voice.locale
            val features = voice.features
            if (name == null || locale == null || features == null) null else InstalledTtsVoice(
                voice, name, locale, voice.isNetworkConnectionRequired,
                // setVoice/setLanguage can initiate a download when this flag is
                // present. Never select it, even if marked non-network.
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features,
            )
        }
    } catch (_: RuntimeException) { null }

    private fun readVoiceCatalog(engine: TextToSpeech): List<InstalledTtsVoice<Voice>> =
        try { engine.voices?.mapNotNull(::observeVoice).orEmpty() }
        catch (_: RuntimeException) { emptyList() }

    private fun updateOfflineLanguages(voices: List<InstalledTtsVoice<Voice>>) {
        offlineLanguages = Language.entries.filterTo(mutableSetOf()) {
            chooseInstalledOfflineVoice(preferredLocale(it), voices) != null
        }
    }

    private fun canSpeakWithTts(language: Language): Boolean =
        isReady && !isShutDown && language in offlineLanguages

    fun canSpeak(language: Language, text: String = ""): Boolean {
        if (isShutDown) return false
        if (text.isNotBlank() && audioPlayer?.hasAudioFor(language, text) == true) return true
        return canSpeakWithTts(language)
    }

    private fun speakWithTts(text: String, language: Language, speechRate: Float, token: Long,
                             owner: TtsPlaybackOwnership.Receipt) {
        val engine = ttsInstance ?: return
        if (isShutDown || speakToken != token || !playbackOwnership.current(owner) || !isReady || text.isBlank()) return
        audioPlayer?.stop()
        val locale = preferredLocale(language)
        // Re-enumerate at the actual action: availability may have changed
        // since the speaker button was rendered. No network/default-language fallback.
        val voices = readVoiceCatalog(engine)
        updateOfflineLanguages(voices)
        val selected = chooseInstalledOfflineVoice(locale, voices) ?: return
        val configured = try {
            engine.setVoice(selected.native) == TextToSpeech.SUCCESS &&
                confirmsInstalledOfflineVoice(selected, observeVoice(engine.voice), locale)
        } catch (_: RuntimeException) { false }
        if (!configured) {
            offlineLanguages = offlineLanguages - language
            return
        }
        if (isShutDown || speakToken != token || !playbackOwnership.current(owner)) return
        val focused = try { requestTtsFocus() } catch (_: RuntimeException) { false }
        if (!focused) return
        // Do not use caller-provided IDs (some contain the spoken word).
        val nativeId = "$speakerId:$token"
        activeUtteranceId = nativeId
        val result = try {
            if (engine.setSpeechRate(speechRate) == TextToSpeech.SUCCESS &&
                confirmsInstalledOfflineVoice(selected, observeVoice(engine.voice), locale) &&
                !isShutDown && speakToken == token && playbackOwnership.current(owner)) {
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, nativeId)
            } else TextToSpeech.ERROR
        } catch (_: RuntimeException) { TextToSpeech.ERROR }
        if (result != TextToSpeech.SUCCESS) {
            Log.w("TtsSpeaker", "TTS speak rejected result=$result")
            offlineLanguages = offlineLanguages - language
            if (activeUtteranceId == nativeId) retireTtsFocus()
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun speak(surface: TtsPlaybackSurface, visit: Any, text: String, language: Language,
              speechRate: Float, utteranceId: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            // Capture the actual visit now, never obtain a replacement on delivery.
            mainHandler.post { speak(surface, visit, text, language, speechRate, utteranceId) }
            return
        }
        if (isShutDown) return
        val owner = playbackOwnership.acquire(surface, visit) ?: return
        speakToken += 1
        val token = speakToken
        retireTtsFocus()
        try { tts?.stop() } catch (_: RuntimeException) { }
        audioPlayer?.stop()
        if (text.isNotBlank() && audioPlayer?.hasAudioFor(language, text) == true &&
            !isShutDown && speakToken == token && playbackOwnership.current(owner)) {
            if (audioPlayer.playSentence(
                    language,
                    text,
                    speechRate,
                    onFailure = { speakWithTts(text, language, speechRate, token, owner) },
                    admitPlayback = { !isShutDown && speakToken == token && playbackOwnership.current(owner) },
                )
            ) {
                return
            }
        }
        speakWithTts(text, language, speechRate, token, owner)
    }

    fun stop(surface: TtsPlaybackSurface, visit: Any) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { stop(surface, visit) }
            return
        }
        if (isShutDown || !playbackOwnership.release(surface, visit)) return
        speakToken += 1
        retireTtsFocus()
        try { tts?.stop() } catch (_: RuntimeException) { }
        audioPlayer?.stop()
    }

    fun shutdown() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { shutdown() }
            return
        }
        val engine = synchronized(ttsLock) {
            if (isShutDown) return
            isShutDown = true
            val existing = tts
            tts = null
            existing
        }
        playbackOwnership.clear()
        speakToken += 1
        retireTtsFocus()
        isReady = false
        try { engine?.stop() } catch (_: RuntimeException) { }
        offlineLanguages = emptySet()
        try { engine?.shutdown() } catch (_: RuntimeException) { }
        audioPlayer?.stop()
    }

}

@Composable
fun rememberTtsSpeaker(): TtsSpeaker {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val appContainer = (context.applicationContext as? TajikDictionaryApp)?.container
    val speaker = remember(context, appContainer, lifecycle) {
        val active = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        appContainer?.sharedTtsSpeaker?.surfaceHandle(active)
            ?: TtsSpeaker(context, null).also { if (!active) it.pauseSurface() }
    }
    DisposableEffect(speaker, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> speaker.resumeSurface()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> speaker.pauseSurface()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) speaker.resumeSurface()
        else speaker.pauseSurface()
        onDispose {
            lifecycle.removeObserver(observer)
            // Shared handles retire only their own exact visit; the retained
            // app-wide native engine and a successor surface remain alive.
            speaker.shutdown()
        }
    }
    return speaker
}
