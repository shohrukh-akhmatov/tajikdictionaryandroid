package com.shohlabs.langlearn.ui.study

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.ui.components.TtsSpeaker
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListeningQuizCard(
    card: WordCardCandidate,
    speaker: TtsSpeaker,
    studyMode: DictionaryMode,
    onAnswerEvaluated: (isCorrect: Boolean) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current

    val clozeData = remember(card, studyMode) {
        WordGameEngine.clozePromptAndAnswers(card, studyMode)
    }

    var typedInput by remember(card) { mutableStateOf("") }
    var isSubmitted by remember(card) { mutableStateOf(false) }
    var isCorrect by remember(card) { mutableStateOf(false) }

    val partnerLang = studyMode.translationTarget(card.language)

    // Play sentence audio automatically when card is presented
    LaunchedEffect(card, speaker.isReady) {
        val audioText = clozeData?.first?.translationTg ?: card.preview
        if (speaker.canSpeak(partnerLang, audioText)) {
            speaker.speak(audioText, partnerLang, 1.0f, "quiz_${card.entryId}")
        }
    }

    fun playAudio() {
        val audioText = clozeData?.first?.translationTg ?: card.preview
        speaker.speak(audioText, partnerLang, 1.0f, "quiz_manual_${card.entryId}")
    }

    fun checkAnswer() {
        if (typedInput.isBlank() || isSubmitted) return
        keyboardController?.hide()

        val userAttempt = typedInput.trim().lowercase()
        val acceptedList = clozeData?.second.orEmpty().map { it.trim().lowercase() }
        val targetAnswer = clozeData?.first?.target?.trim()?.lowercase().orEmpty()

        val match = userAttempt in acceptedList || (targetAnswer.isNotEmpty() && userAttempt == targetAnswer)
        isCorrect = match
        isSubmitted = true
        onAnswerEvaluated(match)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Audio Replay Button
                Surface(
                    onClick = { playAudio() },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Listen Sentence Audio",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.listening_mode_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Render sentence with cloze input
                val prompt = clozeData?.first
                if (prompt != null) {
                    
                    // WS-3 Micro-Dictation support
                    BundledSentenceAudioPlayer(
                        audioFileName = "en_sentence_${card.entryId}.mp3", // Assuming mapped filename 
                        autoPlay = true,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (prompt.prefix.isNotEmpty()) {
                            Text(
                                text = prompt.prefix,
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 20.sp,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }

                        OutlinedTextField(
                            value = typedInput,
                            onValueChange = { if (!isSubmitted) typedInput = it },
                            enabled = !isSubmitted,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            ),
                            placeholder = { Text("____", fontSize = 20.sp) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { checkAnswer() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            ),
                            modifier = Modifier
                                .width(140.dp)
                                .padding(horizontal = 4.dp),
                        )

                        if (prompt.suffix.isNotEmpty()) {
                            Text(
                                text = prompt.suffix,
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 20.sp,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }

                    if (!prompt.translationTg.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = prompt.translationTg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    // Fallback preview
                    Text(
                        text = card.preview,
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Feedback Banner & Actions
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
                        .padding(bottom = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = bannerBg,
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isCorrect) Icons.Default.Check else Icons.Default.Close,
                            contentDescription = null,
                            tint = bannerContent,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (isCorrect) "Correct!" else "Incorrect",
                                style = MaterialTheme.typography.titleMedium,
                                color = bannerContent,
                                fontWeight = FontWeight.Bold,
                            )
                            if (!isCorrect && clozeData?.first?.target != null) {
                                Text(
                                    text = "Correct word: ${clozeData.first.target}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = bannerContent,
                                )
                            }
                        }
                    }
                }
            }

            if (!isSubmitted) {
                Button(
                    onClick = { checkAnswer() },
                    enabled = typedInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(text = "Check Answer", fontSize = 17.sp)
                }
            } else {
                Button(
                    onClick = onNext,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCorrect) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(text = "Next Card", fontSize = 17.sp)
                }
            }
        }
    }
}
