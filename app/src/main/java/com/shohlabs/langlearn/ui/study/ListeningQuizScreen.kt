package com.shohlabs.langlearn.ui.study

import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.domain.model.DiagnosticAnswerGrader
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayer
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.TtsSpeaker
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class QuizInputMode(val label: String) {
    CLOZE("Cloze Blank"),
    TILES("Word Tiles"),
}

private fun analyzeConnectedSpeechNotes(sentence: String): List<String> {
    val notes = ArrayList<String>()
    val lower = sentence.lowercase()
    if (Regex("\\b\\w+'(t|s|re|ve|ll|d|m)\\b").containsMatchIn(lower)) {
        notes += "Contractions merge two words smoothly without a pause (e.g. don't, I'm, it's)."
    }
    val weakForms = listOf("to", "for", "of", "the", "and", "a", "an", "at")
        .filter { Regex("\\b$it\\b").containsMatchIn(lower) }
    if (weakForms.isNotEmpty()) {
        notes += "Weak forms (${weakForms.take(4).joinToString(", ")}) often compress to a quick schwa /ə/ in connected speech."
    }
    if (Regex("[bcdfghjklmnpqrstvwxyz]\\s+[aeiou]").containsMatchIn(lower)) {
        notes += "Consonant-to-vowel linking connects a final consonant directly onto the next vowel."
    }
    if (notes.isEmpty()) {
        notes += "Listen for content-word stress (nouns, main verbs, adjectives) while function words stay light."
    }
    return notes
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListeningQuizCard(
    card: WordCardCandidate,
    speaker: TtsSpeaker,
    studyMode: DictionaryMode,
    onAnswerEvaluated: (isCorrect: Boolean, isAppeal: Boolean) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    audioCatalog: PrebundledAudioCatalog = PrebundledAudioCatalog.Empty,
    installId: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    val clozeData = remember(card, studyMode) {
        WordGameEngine.clozePromptAndAnswers(card, studyMode)
    }

    val partnerLang = studyMode.partner
    val targetSentence = remember(card, clozeData, studyMode) {
        clozeData?.first?.fullSentence?.takeIf { it.isNotBlank() }
            ?: card.examplePartner?.takeIf { it.isNotBlank() }
            ?: WordGameEngine.primaryTargetWord(card.preview).ifEmpty { card.headword }
    }
    val audioLang = remember(card, clozeData, partnerLang) {
        if (clozeData != null || !card.examplePartner.isNullOrBlank()) partnerLang else card.language
    }
    val bundledAsset = remember(card.entryId, targetSentence, audioLang, audioCatalog) {
        audioCatalog.audioAssetFor(audioLang, targetSentence)
            ?: audioCatalog.audioAssetForEntry(card.entryId)
    }

    val sentenceTokens = remember(targetSentence) {
        targetSentence.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    val shuffledTiles = remember(card.entryId, sentenceTokens) {
        sentenceTokens.withIndex().shuffled()
    }
    val pickedTileIndices = remember(card.entryId) { mutableStateListOf<Int>() }

    var inputMode by remember(card.entryId) {
        mutableStateOf(
            if (clozeData != null) QuizInputMode.CLOZE
            else if (sentenceTokens.size >= 2) QuizInputMode.TILES
            else QuizInputMode.CLOZE,
        )
    }
    var typedInput by remember(card.entryId) { mutableStateOf("") }
    var playbackRate by remember(card.entryId) { mutableFloatStateOf(1.0f) }
    var isSubmitted by remember(card.entryId) { mutableStateOf(false) }
    var isCorrect by remember(card.entryId) { mutableStateOf(false) }
    var appealSent by remember(card.entryId) { mutableStateOf(false) }
    var showConnectedSpeech by remember(card.entryId) { mutableStateOf(false) }
    val connectedNotes = remember(targetSentence) { analyzeConnectedSpeechNotes(targetSentence) }

    LaunchedEffect(card.entryId, speaker.isReady, bundledAsset) {
        if (bundledAsset == null && speaker.canSpeak(audioLang, targetSentence)) {
            speaker.speak(targetSentence, audioLang, playbackRate, "quiz_${card.entryId}")
        }
    }

    fun playTts() {
        if (speaker.canSpeak(audioLang, targetSentence)) {
            speaker.speak(targetSentence, audioLang, playbackRate, "quiz_manual_${card.entryId}")
        } else {
            Toast.makeText(context, "TTS unavailable for this language on device", Toast.LENGTH_SHORT).show()
        }
    }

    fun checkAnswer() {
        if (isSubmitted) return
        keyboardController?.hide()
        val match = when (inputMode) {
            QuizInputMode.CLOZE -> {
                val accepted = clozeData?.second ?: listOf(WordGameEngine.primaryTargetWord(card.preview).ifEmpty { card.headword })
                DiagnosticAnswerGrader.gradeBlank(typedInput, accepted, typoTolerance = true)
            }
            QuizInputMode.TILES -> {
                val assembled = pickedTileIndices.mapNotNull { idx -> sentenceTokens.getOrNull(idx) }.joinToString(" ")
                DiagnosticAnswerGrader.normalize(assembled) == DiagnosticAnswerGrader.normalize(targetSentence)
            }
        }
        isCorrect = match
        isSubmitted = true
        onAnswerEvaluated(match, false)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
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
                            enabled = !isSubmitted,
                            onClick = { inputMode = modeOption },
                            label = { Text(modeOption.label) },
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
                    if (bundledAsset != null) {
                        BundledSentenceAudioPlayer(
                            audioFileName = bundledAsset,
                            autoPlay = true,
                        )
                    } else {
                        Surface(
                            onClick = { playTts() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(68.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Listen Sentence Audio",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                        AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.75f to "0.75x", 1.0f to "1.0x", 1.15f to "1.15x").forEach { (rate, label) ->
                                FilterChip(
                                    selected = playbackRate == rate,
                                    onClick = {
                                        playbackRate = rate
                                        playTts()
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.listening_mode_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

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
                                OutlinedTextField(
                                    value = typedInput,
                                    onValueChange = { if (!isSubmitted) typedInput = it },
                                    enabled = !isSubmitted,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                    ),
                                    placeholder = { Text("____") },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { checkAnswer() }),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                    ),
                                    modifier = Modifier
                                        .width(150.dp)
                                        .padding(horizontal = 4.dp),
                                )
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
                            Text(
                                text = card.preview,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            OutlinedTextField(
                                value = typedInput,
                                onValueChange = { if (!isSubmitted) typedInput = it },
                                enabled = !isSubmitted,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { checkAnswer() }),
                                label = { Text("Type what you hear") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        SpecialCharKeyboardBar(
                            targetLanguage = audioLang,
                            onInsert = { if (!isSubmitted) typedInput += it },
                        )
                    } else {
                        Text(
                            text = "Tap the words in order:",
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
                                        text = "Tap tiles below…",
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
                                            enabled = !isSubmitted,
                                            onClick = { pickedTileIndices.removeAt(pos) },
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
                                        enabled = !isSubmitted,
                                        onClick = { pickedTileIndices.add(indexed.index) },
                                        label = { Text(indexed.value) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AppCard(onClick = { showConnectedSpeech = !showConnectedSpeech }) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Why did it sound like that?",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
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
                val bannerBg = if (isCorrect) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                val bannerContent = if (isCorrect) Color(0xFF2E7D32) else Color(0xFFC62828)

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
                                    text = if (isCorrect) "Correct!" else "Check transcript",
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
                        if (!isCorrect && !appealSent && inputMode == QuizInputMode.CLOZE) {
                            TextButton(
                                onClick = {
                                    appealSent = true
                                    scope.launch {
                                        SupabaseSyncClient.submitContentFeedback(
                                            installId = installId.ifBlank { null },
                                            entryId = card.entryId,
                                            headword = card.headword,
                                            feedbackType = "listening_appeal",
                                            payloadJson = JSONObject()
                                                .put("typed", typedInput)
                                                .put("sentence", targetSentence),
                                        )
                                        onAnswerEvaluated(true, true)
                                        isCorrect = true
                                        Toast.makeText(context, "Marked accepted & feedback sent", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            ) {
                                Text("I was right")
                            }
                        }
                    }
                }
            }

            if (!isSubmitted) {
                val canSubmit = if (inputMode == QuizInputMode.CLOZE) {
                    typedInput.isNotBlank()
                } else {
                    pickedTileIndices.isNotEmpty()
                }
                Button(
                    onClick = { checkAnswer() },
                    enabled = canSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(text = "Check Answer", fontSize = 16.sp)
                }
                TextButton(
                    onClick = onNext,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Can't listen right now — skip")
                }
            } else {
                Button(
                    onClick = onNext,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCorrect) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(text = "Next Card", fontSize = 16.sp)
                }
            }
        }
    }
}
