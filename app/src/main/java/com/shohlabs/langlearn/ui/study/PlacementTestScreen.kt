package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import com.shohlabs.langlearn.ui.share.ShareCardButton
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.AnswerCheckResult
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.ClozePrompt
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.PlacementAnswer
import com.shohlabs.langlearn.domain.model.PlacementQuestion
import com.shohlabs.langlearn.domain.model.PlacementResult
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.keyboardDismissExempt
import com.shohlabs.langlearn.ui.components.localizedLabel
import com.shohlabs.langlearn.ui.components.localizedTopicName
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import java.util.Locale

@Composable
internal fun cefrTitle(level: CefrLevel): String = when (level) {
    CefrLevel.A0 -> stringResource(R.string.cefr_a0)
    CefrLevel.A1 -> stringResource(R.string.cefr_a1)
    CefrLevel.A2 -> stringResource(R.string.cefr_a2)
    CefrLevel.B1 -> stringResource(R.string.cefr_b1)
    CefrLevel.B2 -> stringResource(R.string.cefr_b2)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacementTestScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
) {
    val mode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val answerFocusRequester = remember { FocusRequester() }
    fun hideKeyboard() {
        focusManager.clearFocus()
        keyboard?.hide()
    }

    var isLoading by remember { mutableStateOf(true) }
    var questions by remember { mutableStateOf<List<PlacementQuestion>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var answers by remember { mutableStateOf<List<PlacementAnswer>>(emptyList()) }
    var selectedChoice by remember { mutableStateOf<String?>(null) }
    var typedAnswer by remember { mutableStateOf("") }
    var checkedOutcome by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var result by remember { mutableStateOf<PlacementResult?>(null) }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var testGeneration by remember { mutableIntStateOf(0) }

    LaunchedEffect(mode, reloadTrigger) {
        testGeneration += 1
        isLoading = true
        currentIndex = 0
        answers = emptyList()
        selectedChoice = null
        typedAnswer = ""
        checkedOutcome = null
        result = null
        val pool = dictionary.placementPool(mode)
        questions = WordGameEngine.buildPlacementQuestions(pool)
        isLoading = false
    }

    fun recordAndAdvance(question: PlacementQuestion, isCorrect: Boolean) {
        val nextAnswers = answers + PlacementAnswer(question, isCorrect)
        answers = nextAnswers
        selectedChoice = null
        typedAnswer = ""
        checkedOutcome = null
        if (currentIndex + 1 < questions.size) {
            currentIndex += 1
        } else {
            val evaluated = WordGameEngine.evaluatePlacement(nextAnswers)
            result = evaluated
            scope.launch {
                settings.applyPlacement(evaluated)
                val byId = questions.associate { it.candidate.entryId to it.candidate }
                userData.applyPlacementAnswers(
                    knownCards = evaluated.knownEntryIds.mapNotNull { byId[it] },
                    focusCards = evaluated.focusEntryIds.mapNotNull { byId[it] },
                )
            }
        }
    }

    fun scheduleAdvanceAfterCheck(question: PlacementQuestion, isCorrect: Boolean) {
        val gen = testGeneration
        scope.launch {
            delay(900L)
            if (testGeneration != gen ||
                currentIndex >= questions.size ||
                questions[currentIndex].candidate.entryId != question.candidate.entryId
            ) {
                return@launch
            }
            recordAndAdvance(question, isCorrect)
        }
    }

    fun submitTypedPlacement(
        input: String,
        target: String,
        acceptedAnswers: List<String>,
        question: PlacementQuestion,
    ) {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || checkedOutcome != null) return
        hideKeyboard()
        val isCorrect = WordGameEngine.checkTypedAnswer(trimmed, target, acceptedAnswers) == AnswerCheckResult.Exact
        checkedOutcome = isCorrect to target
        scheduleAdvanceAfterCheck(question, isCorrect)
    }

    fun skipClozeQuestion(revealedTarget: String, question: PlacementQuestion) {
        if (checkedOutcome != null) return
        hideKeyboard()
        checkedOutcome = false to revealedTarget
        scheduleAdvanceAfterCheck(question, isCorrect = false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { StudyLanguageTitle(stringResource(R.string.placement_title), settings) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        when {
            isLoading -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            result != null -> {
                val res = result!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = LocalExtendedColors.current.success,
                        modifier = Modifier.size(64.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "${res.cefrLevel.code} · ${cefrTitle(res.cefrLevel)}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.placement_score, res.correctCount, res.totalCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SummaryStatTile(
                            value = String.format(Locale.US, "%.1f%%", res.textRecognitionPercent),
                            label = stringResource(R.string.placement_text_recognized),
                            modifier = Modifier.weight(1f),
                        )
                        SummaryStatTile(
                            value = "~${res.estimatedKnownWords}",
                            label = stringResource(R.string.placement_known_words),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(Modifier.height(18.dp))
                    Text(
                        stringResource(R.string.placement_calibrated_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(28.dp))

                    Button(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.placement_start_at_level))
                    }
                    Spacer(Modifier.height(8.dp))
                    val levelTitle = cefrTitle(res.cefrLevel)
                    ShareCardButton(content = { ctx -> ShareCardsContent.placement(ctx, res, levelTitle) })
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { reloadTrigger += 1 },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.placement_retake))
                    }
                }
            }

            currentIndex < questions.size -> {
                val q = questions[currentIndex]
                val tierLabel = when (q.tier) {
                    1 -> stringResource(R.string.placement_tier_core)
                    2 -> stringResource(R.string.placement_tier_everyday)
                    3 -> stringResource(R.string.placement_tier_intermediate)
                    else -> stringResource(R.string.placement_tier_advanced)
                }
                val clozeData = remember(q.candidate.entryId, mode) {
                    WordGameEngine.clozePromptAndAnswers(q.candidate, mode)
                }

                LaunchedEffect(q.candidate.entryId, clozeData != null) {
                    if (clozeData != null && checkedOutcome == null) {
                        delay(80)
                        runCatching { answerFocusRequester.requestFocus() }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { currentIndex.toFloat() / maxOf(1, questions.size).toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "${currentIndex + 1} / ${questions.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                tierLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    if (clozeData != null) {
                        val (prompt, acceptedAnswers) = clozeData
                        val outcome = checkedOutcome

                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    stringResource(R.string.placement_type_prompt),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (prompt.isCollocation) {
                                        PlacementTagPill(
                                            stringResource(R.string.game_tag_collocation),
                                            MaterialTheme.colorScheme.secondary,
                                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                                        )
                                    } else {
                                        q.candidate.pos?.let { pos ->
                                            PlacementTagPill(
                                                pos.localizedLabel(),
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                                MaterialTheme.colorScheme.surfaceVariant,
                                            )
                                        }
                                    }
                                    prompt.hintTag?.takeIf { it.isNotBlank() }?.let { hintTag ->
                                        PlacementTagPill(
                                            hintTag,
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                        )
                                    }
                                    q.candidate.topic?.takeIf { it.isNotBlank() }?.let { topic ->
                                        PlacementTagPill(
                                            localizedTopicName(topic),
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                        )
                                    }
                                }

                                val primaryColor = MaterialTheme.colorScheme.primary
                                val successColor = LocalExtendedColors.current.success
                                val warningColor = LocalExtendedColors.current.warning
                                val sentenceText = buildAnnotatedString {
                                    append(prompt.prefix)
                                    if (outcome != null) {
                                        val isOk = outcome.first
                                        val shown = if (isOk) typedAnswer.trim() else outcome.second
                                        withStyle(
                                            SpanStyle(
                                                fontWeight = FontWeight.Bold,
                                                color = if (isOk) successColor else warningColor,
                                            ),
                                        ) {
                                            append(shown)
                                        }
                                    } else {
                                        withStyle(
                                            SpanStyle(
                                                fontWeight = FontWeight.Bold,
                                                color = primaryColor,
                                                textDecoration = TextDecoration.Underline,
                                            ),
                                        ) {
                                            append(typedAnswer.ifEmpty { "_____" })
                                        }
                                    }
                                    append(prompt.suffix)
                                }
                                Text(
                                    text = sentenceText,
                                    style = MaterialTheme.typography.titleLarge,
                                    lineHeight = MaterialTheme.typography.titleLarge.fontSize * 1.35f,
                                )

                                HorizontalDivider()

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        PlacementLangBadge(q.candidate.language.tag, MaterialTheme.colorScheme.primary)
                                        Text(
                                            q.candidate.headword,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    if (mode == DictionaryMode.TJ_EN) {
                                        val ruWord = prompt.translationRuHighlight?.trim()?.takeIf { it.isNotEmpty() }
                                            ?: q.candidate.previewRu?.trim()?.takeIf { it.isNotEmpty() }
                                        if (ruWord != null) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                PlacementLangBadge("RU", MaterialTheme.colorScheme.secondary)
                                                Text(
                                                    ruWord,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (outcome != null) {
                            val isOk = outcome.first
                            Surface(
                                color = (if (isOk) LocalExtendedColors.current.success else LocalExtendedColors.current.warning).copy(alpha = 0.12f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        if (isOk) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                                        contentDescription = null,
                                        tint = if (isOk) LocalExtendedColors.current.success else LocalExtendedColors.current.warning,
                                    )
                                    Text(
                                        text = if (isOk) {
                                            stringResource(R.string.game_correct)
                                        } else {
                                            stringResource(R.string.placement_answer_reveal, outcome.second)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isOk) LocalExtendedColors.current.success else LocalExtendedColors.current.warning,
                                    )
                                }
                            }
                        } else {
                            val hasInput = typedAnswer.isNotBlank()
                            val placeholder = if (prompt.isCollocation) {
                                stringResource(R.string.game_type_missing_phrase)
                            } else {
                                stringResource(R.string.game_type_missing_word)
                            }
                            OutlinedTextField(
                                value = typedAnswer,
                                onValueChange = { typedAnswer = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(answerFocusRequester)
                                    .keyboardDismissExempt(),
                                placeholder = { Text(placeholder) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (hasInput) {
                                            submitTypedPlacement(typedAnswer, prompt.target, acceptedAnswers, q)
                                        }
                                    },
                                ),
                            )

                            if (hasInput) {
                                Button(
                                    onClick = { submitTypedPlacement(typedAnswer, prompt.target, acceptedAnswers, q) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.game_check))
                                }
                                TextButton(
                                    onClick = { skipClozeQuestion(prompt.target, q) },
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                ) {
                                    Text(
                                        stringResource(R.string.game_dont_know),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { skipClozeQuestion(prompt.target, q) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.game_dont_know))
                                }
                            }
                        }
                    } else {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LanguageTag(q.candidate.language)
                                    q.candidate.pos?.let { pos ->
                                        Text(
                                            pos.localizedLabel(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Text(
                                    q.candidate.headword,
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    stringResource(R.string.placement_choose_meaning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            q.choices.forEach { choice ->
                                val containerColor = when {
                                    selectedChoice == null -> MaterialTheme.colorScheme.surfaceVariant
                                    choice == q.candidate.preview -> LocalExtendedColors.current.success.copy(alpha = 0.2f)
                                    choice == selectedChoice -> MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                }
                                Surface(
                                    color = containerColor,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Button(
                                        onClick = {
                                            if (selectedChoice == null) {
                                                selectedChoice = choice
                                                val isCorrect = choice == q.candidate.preview
                                                val gen = testGeneration
                                                scope.launch {
                                                    delay(250)
                                                    if (testGeneration != gen ||
                                                        currentIndex >= questions.size ||
                                                        questions[currentIndex].candidate.entryId != q.candidate.entryId
                                                    ) {
                                                        return@launch
                                                    }
                                                    recordAndAdvance(q, isCorrect)
                                                }
                                            }
                                        },
                                        enabled = selectedChoice == null,
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            choice,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }

                        TextButton(
                            onClick = { if (selectedChoice == null) recordAndAdvance(q, isCorrect = false) },
                            enabled = selectedChoice == null,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) {
                            Text(
                                stringResource(R.string.game_dont_know),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        stringResource(R.string.game_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onBack) {
                        Text(stringResource(R.string.back))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlacementTagPill(text: String, fg: Color, bg: Color) {
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = fg)
    }
}

@Composable
private fun PlacementLangBadge(code: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(code, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color)
    }
}
