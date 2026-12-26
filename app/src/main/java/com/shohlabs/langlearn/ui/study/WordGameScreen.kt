package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.ui.components.AssessmentKeyboard
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import android.util.Log

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.shohlabs.langlearn.ui.responsive.AdaptiveButtonPair
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import com.shohlabs.langlearn.ui.theme.LocalLanguageColors
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Visibility
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.ProgressiveHintTier
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.insertAtCaret
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.AnswerCheckResult
import com.shohlabs.langlearn.domain.model.ChallengeKind
import com.shohlabs.langlearn.domain.model.RecallAttemptMode
import com.shohlabs.langlearn.domain.model.RecallEvidenceClassifier
import com.shohlabs.langlearn.domain.model.RecallEvidenceKind
import com.shohlabs.langlearn.domain.model.ClozePrompt
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.GameRoundItem
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.WordIllustration
import com.shohlabs.langlearn.ui.components.keyboardDismissExempt
import com.shohlabs.langlearn.ui.components.localizedLabel
import com.shohlabs.langlearn.ui.components.localizedTopicName
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

sealed interface GameDeckSource {
    data object SmartMix : GameDeckSource
    data object WeeklySprint : GameDeckSource
    data object DueReviews : GameDeckSource
    data object WeakWords : GameDeckSource
    data object Saved : GameDeckSource
    data class Topic(val topic: String) : GameDeckSource
    data class ExamPack(val examTag: String, val label: String) : GameDeckSource
}

/** Progressive clues belong to one rendered exercise and never spend currency. */
internal data class WordGameProgressiveHintProgress(val revealedTier: Int = 0) {
    fun canReveal(tier: ProgressiveHintTier): Boolean = tier.tier == revealedTier + 1

    fun reveal(tier: ProgressiveHintTier, clue: String, currentRenderedExercise: Boolean): WordGameProgressiveHintProgress? =
        if (currentRenderedExercise && canReveal(tier) && clue.isNotBlank())
            WordGameProgressiveHintProgress(tier.tier) else null

    fun assistanceForGrade(existingAssistance: Boolean): Boolean = existingAssistance || revealedTier > 0
}

/** Deliberately has no writer, settings, rewards or progress dependencies. */
@Composable
private fun LocalWordPracticePanel(
    practice: LocalWordPractice,
    busy: Boolean,
    applyChange: ((LocalWordPractice) -> LocalWordPractice) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .responsiveWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.wordgame_local_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.wordgame_local_no_credit), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val item = practice.current
        if (item == null) {
            Text(stringResource(R.string.wordgame_local_finished))
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.game_done)) }
        } else {
            var input by remember(item, practice.index) { mutableStateOf(WordGameTypingDraft("")) }
            val prompt = item.clozePrompt
            Text(if (prompt == null) item.card.headword else prompt.prefix + "_____" + prompt.suffix,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            // Use the existing validated direction, sentence and accepted answers.
            when (practice.feedback) {
                LocalWordPractice.Feedback.CORRECT -> Text(stringResource(R.string.game_correct))
                LocalWordPractice.Feedback.INCORRECT -> Text(stringResource(R.string.wordgame_local_incorrect))
                LocalWordPractice.Feedback.REVEALED -> Text(item.buildTarget, fontWeight = FontWeight.Bold)
                null -> Unit
            }
            if (practice.canAdvance) {
                Button(enabled = !busy, onClick = { applyChange { it.advance() } }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.game_continue))
                }
            } else {
                AssessmentKeyboard {
                    OutlinedTextField(keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), value = input.value,
                        onValueChange = { if (!busy) input = input.replace(it) { text -> text } }, enabled = !busy,
                        label = { Text(stringResource(R.string.wordgame_local_answer)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = practice.index))
                }
                if (input.rejected) {
                    Text(stringResource(R.string.wordgame_answer_too_long), color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { input = WordGameTypingDraft("") }) {
                        Text(stringResource(R.string.clear))
                    }
                }
                Button(enabled = !busy && input.submittedText { it } != null, onClick = {
                    val answer = input.submittedText { it }
                    if (!busy && answer != null) applyChange { it.check(answer) }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.game_check)) }
                TextButton(enabled = !busy && !input.rejected, onClick = {
                    if (!busy && !input.rejected) applyChange { it.reveal() }
                }) {
                    Text(stringResource(R.string.game_show_answer))
                }
            }
        }
    }
}

/** Transient input/explanation taps never migrate to a different mounted exercise. */
internal fun admitsWordGameTransientCardAction(
    renderedPhase: Any, currentPhase: Any,
    renderedFrame: Any, currentFrame: Any,
    gradeCurrent: Boolean, mountedCurrent: Boolean,
    gradePending: Boolean, permittedPhase: Boolean,
): Boolean = renderedPhase === currentPhase && renderedFrame === currentFrame &&
    gradeCurrent && mountedCurrent && !gradePending && permittedPhase

/** Rendered mistake text belongs to one actual attempt, not just equal answer bytes. */
internal class WordGameMistakeAttempt(
    private val revision: Any,
    private val exercise: Any?,
    val answer: String,
) {
    fun matches(revision: Any, exercise: Any?, answer: String): Boolean =
        this.revision === revision && this.exercise != null && this.exercise === exercise && this.answer == answer
}

private data class WordGameMistakeExplanation(val attempt: WordGameMistakeAttempt, val text: String)

private sealed interface CardPhase {
    data object Answering : CardPhase
    data object Revealed : CardPhase
    data class Confirmed(val word: String, val xp: Int, val wasSpellingPractice: Boolean) : CardPhase

    val isFinished: Boolean get() = this is Confirmed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WordGameScreen(
    ticket: WordGameLaunchTicket,
    gradeVisit: UserDataRepository.WordGameGradeVisit,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    wordImages: WordImageCatalog = WordImageCatalog.Empty,
    onBack: () -> Unit,
) {
    val visitState by gradeVisit.state.collectAsStateWithLifecycle()
    if (visitState == UserDataRepository.WordGameGradeVisit.State.AWAITING) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val expected = ticket.snapshot.settings.owner
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = expected)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val dictionaryOrigin by settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = ticket.dictionaryOrigin)
    @Suppress("StateFlowValueCalledInComposition")
    val liveWordGameFrame = settings.practicePresentation.value
    if (visitState !in setOf(UserDataRepository.WordGameGradeVisit.State.ACTIVE,
            UserDataRepository.WordGameGradeVisit.State.SAVE_UNAVAILABLE,
            UserDataRepository.WordGameGradeVisit.State.LOCAL_ONLY) ||
        gradeVisit.receipt !== ticket.snapshot.receipt || gradeVisit.dictionaryOrigin != ticket.dictionaryOrigin ||
        observedOwner != expected || liveWordGameFrame !== frame || !frame.allows(expected) ||
        (ticket.dictionaryOrigin != null && dictionaryOrigin != ticket.dictionaryOrigin)
    ) {
        gradeVisit.revoke()
        Scaffold(topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.wordgame_session_unavailable),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                    }
                })
        }) { padding ->
            EmptyState(
                icon = Icons.Filled.AutoAwesome,
                title = stringResource(R.string.wordgame_session_unavailable),
                message = "",
                modifier = Modifier.padding(padding),
            )
        }
        return
    }
    key(ticket) {
        AdmittedWordGameScreen(ticket, gradeVisit, dictionary, userData, settings, wordImages, onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdmittedWordGameScreen(
    ticket: WordGameLaunchTicket,
    gradeVisit: UserDataRepository.WordGameGradeVisit,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    wordImages: WordImageCatalog,
    onBack: () -> Unit,
) {
    val source = ticket.source
    val roundSize = ticket.roundSize
    val isStarterRound = ticket.starter
    val mode = ticket.snapshot.settings.owner.mode
    var roundSnapshot by remember(ticket) { mutableStateOf(ticket.snapshot) }
    var launchUnavailable by remember(ticket) { mutableStateOf(false) }
    val speechRate by settings.speechRate.collectAsStateWithLifecycle(initialValue = 1.0f)
    val fontScale by settings.fontScale.collectAsStateWithLifecycle(initialValue = FontScaleSetting.MEDIUM)
    val dailyGoal = roundSnapshot.settings.dailyGoal
    val placementLevel = roundSnapshot.settings.placementLevel
    val placementBaselineWords = roundSnapshot.settings.placementStartOffset
    val activeProfile = roundSnapshot.settings.profile
    val flashcards = roundSnapshot.rows.flashcards
    val dailyStats = roundSnapshot.rows.dailyStats
    val lexiconStats by produceState(initialValue = LexiconStats.FALLBACK, dictionary) {
        value = dictionary.lexiconStats()
    }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val answerFocusRequester = remember { FocusRequester() }
    fun hideKeyboard() {
        focusManager.clearFocus()
        keyboard?.hide()
    }

    val speaker = rememberTtsSpeaker()

    var isLoading by remember { mutableStateOf(true) }
    var queue by remember { mutableStateOf<List<GameRoundItem>>(emptyList()) }
    var initialCount by remember { mutableIntStateOf(0) }
    var graduatedCount by remember { mutableIntStateOf(0) }
    var roundFinished by remember { mutableStateOf(false) }
    var terminalGrade by remember { mutableStateOf(false) }
    var roundVersion by remember { mutableIntStateOf(0) }
    var roundGeneration by remember { mutableIntStateOf(0) }
    var gradeRound by remember { mutableStateOf(Any()) }
    var ownedRows by remember { mutableStateOf<Map<Long, FlashcardEntity>>(emptyMap()) }
    var freshRows by remember { mutableStateOf<Map<Long, UserDataRepository.FreshWordGamePreimage>>(emptyMap()) }
    var shownGrade by remember { mutableStateOf<UserDataRepository.WordGameGradeExercise?>(null) }
    var gradePending by remember { mutableStateOf(false) }
    val currentGradeState by gradeVisit.state.collectAsStateWithLifecycle()
    var localPractice by remember(ticket) { mutableStateOf<LocalWordPractice?>(null) }
    var localPending by remember(ticket) { mutableStateOf(false) }

    fun handleLocalAction(action: () -> Unit) {
        if (localPending) return
        localPending = true
        scope.launch {
            try {
                val admitted = userData.withCurrentMountedLocalPractice(gradeVisit, action)
                if (!admitted) gradeVisit.revoke()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                gradeVisit.revoke()
                throw cancelled
            } catch (_: Exception) {
                // Cannot prove the same owner. Do not reopen or replay the grade.
                gradeVisit.revoke()
            } finally {
                localPending = false
            }
        }
    }


    var cardPresentedAtMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var typedDraft by remember { mutableStateOf(WordGameTypingDraft(TextFieldValue(""))) }
    var selectedChoice by remember { mutableStateOf<String?>(null) }
    var usedHint by remember { mutableStateOf(false) }
    var hintsUsedOnCard by remember { mutableIntStateOf(0) }
    var cardPhase by remember { mutableStateOf<CardPhase>(CardPhase.Answering) }
    var lastAttempt by remember { mutableStateOf("") }
    var lastAttemptWasNearMiss by remember { mutableStateOf(false) }
    var wrongAttemptCountOnCard by remember { mutableIntStateOf(0) }
    var positiveFeedback by remember { mutableStateOf(false) }
    var progressiveHintText by remember { mutableStateOf<String?>(null) }
    var progressiveHintProgress by remember { mutableStateOf(WordGameProgressiveHintProgress()) }
    var progressiveHintExercise by remember { mutableStateOf(Any()) }
    var progressiveHintMounted by remember(ticket) { mutableStateOf(false) }
    DisposableEffect(ticket) {
        progressiveHintMounted = true
        onDispose { progressiveHintMounted = false }
    }
    var consecutiveMisses by remember { mutableIntStateOf(0) }
    var mistakeAttemptRevision by remember { mutableStateOf(Any()) }
    var mistakeExplanation by remember { mutableStateOf<WordGameMistakeExplanation?>(null) }
    var showSentenceTranslation by remember { mutableStateOf(false) }
    val roundSessionId = remember(roundVersion) { java.util.UUID.randomUUID().toString() }
    var selectedConfidence by remember(queue.firstOrNull()?.card?.entryId) {
        mutableStateOf<UserDataRepository.Confidence?>(null)
    }

    var comboCount by remember { mutableIntStateOf(0) }
    var sessionXp by remember { mutableIntStateOf(0) }
    var firstTryCorrectCount by remember { mutableIntStateOf(0) }
    var totalAttempts by remember { mutableIntStateOf(0) }
    var newlyLearnedInRound by remember { mutableIntStateOf(0) }
    val weeklyGoalDays = roundSnapshot.settings.weeklyGoalDays

    fun skillForItem(item: GameRoundItem): LearningSkill = when {
        item.clozePrompt != null && item.challengeKind == ChallengeKind.TYPING -> LearningSkill.CONTEXT
        item.challengeKind == ChallengeKind.TYPING || item.challengeKind == ChallengeKind.WORD_BUILDER -> LearningSkill.PRODUCTION
        else -> LearningSkill.RECOGNITION
    }

    fun retireMistakeExplanation() {
        mistakeAttemptRevision = Any()
        mistakeExplanation = null
    }

    fun holdGradeSession() {
        retireMistakeExplanation()
        gradeVisit.revoke()
        gradePending = false
        launchUnavailable = true
        queue = emptyList()
        shownGrade = null
        roundGeneration += 1
    }

    fun resetCardInputs() {
        shownGrade?.let {
            if (!gradeVisit.retireShown(it)) {
                holdGradeSession()
                return
            }
        }
        shownGrade = null
        typedDraft = WordGameTypingDraft(TextFieldValue(""))
        selectedChoice = null
        usedHint = false
        hintsUsedOnCard = 0
        cardPhase = CardPhase.Answering
        lastAttempt = ""
        lastAttemptWasNearMiss = false
        wrongAttemptCountOnCard = 0
        positiveFeedback = false
        progressiveHintText = null
        progressiveHintProgress = WordGameProgressiveHintProgress()
        progressiveHintExercise = Any()
        retireMistakeExplanation()
        showSentenceTranslation = false
        selectedConfidence = null
    }

    fun showNextGradeExercise() {
        val next = queue.firstOrNull() ?: return
        val row = ownedRows[next.card.entryId]
        val exercise = if (row != null) gradeVisit.show(gradeRound, next, row)
            else freshRows[next.card.entryId]?.let { gradeVisit.showFresh(gradeRound, next, it) }
        if (exercise == null) holdGradeSession() else shownGrade = exercise
    }

    fun isCurrentGradeExercise(exercise: UserDataRepository.WordGameGradeExercise?, item: GameRoundItem): Boolean =
        exercise != null && shownGrade === exercise && exercise.round === gradeRound && exercise.item === item &&
            queue.firstOrNull() === item && !launchUnavailable && !isLoading &&
            gradeVisit.isShown(exercise) && settings.practicePresentation.value.allows(ticket.snapshot.settings.owner)

    val currentLaunchTicket by rememberUpdatedState(ticket)
    val currentLaunchVisit by rememberUpdatedState(gradeVisit)
    LaunchedEffect(ticket, roundVersion) {
        if (launchUnavailable || gradeVisit.state.value != UserDataRepository.WordGameGradeVisit.State.ACTIVE) return@LaunchedEffect
        fun denyLaunch(reason: String) {
            Log.w("WordGameLaunch", "Round launch denied: reason=$reason")
            gradeVisit.revoke()
            launchUnavailable = true
            queue = emptyList()
            initialCount = 0
            isLoading = false
            roundGeneration += 1
        }
        val launchingVersion = roundVersion
        val launchingRound = gradeRound
        val launchingFrame = settings.practicePresentation.value
        val launchingWitness = userData.currentLearnStoreWitness()
        var launchingGeneration = roundGeneration
        try {
        // Weekly requires the unimplemented owned round/quest/bonus transaction.
        if (source == GameDeckSource.WeeklySprint) {
            denyLaunch("weekly_unsupported")
            return@LaunchedEffect
        }
        val direction = ticket.dictionaryOrigin
        if (direction != null && !settings.withCurrentDictionaryStudyOrigin(direction) {}) {
            denyLaunch("origin_stale")
            return@LaunchedEffect
        }
        val fresh = userData.readWordGameLaunchSnapshot(
            ticket.snapshot.receipt,
            includeSaved = gradeVisit.allowsFreshCards || ticket.snapshot.rows.savedEntryIds != null,
        )
        val comparableRows = fresh?.rows?.let {
            if (ticket.snapshot.rows.savedFavorites == null) it.copy(savedFavorites = null) else it
        }
        if (fresh == null || (roundVersion == 0 &&
                (comparableRows != ticket.snapshot.rows || fresh.settings != ticket.snapshot.settings ||
                    !ticket.acceptsPriorityIn(fresh)))
        ) {
            denyLaunch("snapshot_mismatch")
            return@LaunchedEffect
        }
        val priorityCardIds = if (roundVersion == 0) ticket.priorityCardIds else emptyList()
        roundGeneration += 1
        launchingGeneration = roundGeneration
        terminalGrade = false
        isLoading = true
        roundFinished = false
        graduatedCount = 0
        comboCount = 0
        consecutiveMisses = 0
        sessionXp = 0
        firstTryCorrectCount = 0
        totalAttempts = 0
        newlyLearnedInRound = 0
        resetCardInputs()

        val completedRoundsNow = WordGameEngine.checkedCompletedRounds(fresh.rows.dailyStats.map { it.toSnapshot() })
        val resolvedRoundSize = if (roundVersion == 0 && roundSize != null) {
            roundSize
        } else {
            WordGameEngine.recommendedRoundSize(
                completedRounds = completedRoundsNow,
                profileKind = fresh.settings.profile.kind,
            )
        }
        val preferStarter = completedRoundsNow != null && ((roundVersion == 0 && isStarterRound) || completedRoundsNow == 0)

        val progressEntities = fresh.rows.flashcards
        val progressMap = progressEntities.associate { it.entryId to it.toSnapshot() }
        val focusHeadwords = fresh.settings.focusHeadwords
        val startOffset = fresh.settings.placementStartOffset
        val storedById = progressEntities.associateBy { it.entryId }
        val rejectionReasons = linkedSetOf<WordGameCandidateRejection>()
        fun candidateHasSafeIdentity(candidate: WordCardCandidate): Boolean {
            val reason = wordGameCandidateRejection(candidate, mode, storedById)
            if (reason != null) {
                rejectionReasons += reason
                return false
            }
            return true
        }
        val rawPool: List<WordCardCandidate> = if (priorityCardIds.isNotEmpty()) {
            dictionary.learningCandidates(forEntryIds = priorityCardIds, mode = mode)
        } else {
            when (source) {
                GameDeckSource.SmartMix, GameDeckSource.WeeklySprint -> {
                val studiedOrSkippedIds = wordGameStudiedOrSkippedIds(progressEntities)
                val frontierPool = dictionary.learningCandidates(
                    topic = null,
                    mode = mode,
                    startOffset = startOffset,
                    excludingIds = studiedOrSkippedIds,
                    preferCloze = true,
                    limit = 100,
                )
                val activeIds = wordGameActiveIds(progressEntities, mode)
                val activeCandidates = dictionary.learningCandidates(forEntryIds = activeIds, mode = mode)
                val seen = HashSet<Long>()
                val merged = ArrayList<WordCardCandidate>(activeCandidates.size + frontierPool.size)
                for (item in activeCandidates + frontierPool) {
                    if (seen.add(item.entryId)) {
                        merged += item
                    }
                }
                merged
            }

            is GameDeckSource.Topic -> dictionary.learningCandidates(
                topic = source.topic,
                mode = mode,
                preferCloze = true,
                limit = 250,
            )

            is GameDeckSource.ExamPack -> dictionary.examPackCandidates(
                examTag = source.examTag,
                mode = mode,
                limit = 150,
            )

            GameDeckSource.Saved -> {
                val favorites = fresh.rows.savedFavorites
                if (favorites == null) {
                    denyLaunch("saved_missing")
                    return@LaunchedEffect
                }
                val canonicalIds = linkedSetOf<Long>()
                for (favorite in favorites) {
                    // Validate what was originally saved, before any canonicalization.
                    // An ambiguous homograph or changed/missing meaning is not a new word.
                    val detail = dictionary.detail(favorite.entryId, mode)
                    if (detail == null || detail.entry.id != favorite.entryId ||
                        detail.entry.language.code != favorite.lang || detail.entry.headword != favorite.headword ||
                        favorite.preview.isBlank() || detail.homographs.isNotEmpty() ||
                        dictionary.preview(favorite.entryId, mode).trim() != favorite.preview.trim()
                    ) {
                        denyLaunch("saved_detail_mismatch")
                        return@LaunchedEffect
                    }
                    val canonical = if (detail.entry.language == mode.base) favorite.entryId else
                        detail.translations[mode.base].orEmpty().map { it.entryId }.distinct().singleOrNull()
                    if (canonical == null || canonical <= 0L) {
                        denyLaunch("saved_canonical_mismatch")
                        return@LaunchedEffect
                    }
                    canonicalIds.add(canonical)
                }
                val savedCandidates = dictionary.learningCandidates(
                    forEntryIds = favorites.map { it.entryId }, mode = mode, canonicalizeToTajik = true,
                )
                if (savedCandidates.map { it.entryId }.toSet() != canonicalIds) {
                    denyLaunch("saved_candidates_mismatch")
                    return@LaunchedEffect
                }
                savedCandidates
            }

                GameDeckSource.DueReviews, GameDeckSource.WeakWords -> {
                    val studiedIds = wordGameDueOrWeakIds(progressEntities, mode)
                    dictionary.learningCandidates(forEntryIds = studiedIds, mode = mode)
                }
            }
        }
        var pool = rawPool.filter(::candidateHasSafeIdentity)
        if (source == GameDeckSource.SmartMix && priorityCardIds.isEmpty() &&
            rejectionReasons.isNotEmpty() && pool.size < resolvedRoundSize
        ) {
            val excludedIds = storedById.keys + rawPool.map { it.entryId }
            val replacement = dictionary.learningCandidates(
                topic = null,
                mode = mode,
                startOffset = startOffset,
                excludingIds = excludedIds,
                preferCloze = true,
                limit = 100,
            ).filter { !excludedIds.contains(it.entryId) && candidateHasSafeIdentity(it) }
            if (replacement.isNotEmpty()) {
                pool = (pool + replacement).distinctBy { it.entryId }
            }
        }
        if ((rawPool.isNotEmpty() && pool.isEmpty()) ||
            (source == GameDeckSource.Saved && pool.size != rawPool.size)
        ) {
            val detail = rejectionReasons.joinToString(",") { it.name }
            val reason = if (source == GameDeckSource.Saved && pool.size != rawPool.size) {
                "saved_pool_filtered:$detail"
            } else {
                "pool_empty_after_filter:$detail"
            }
            denyLaunch(reason)
            return@LaunchedEffect
        }
        if (rejectionReasons.isNotEmpty() && pool.isNotEmpty()) {
            Log.i("WordGameLaunch", "Filtered incompatible candidates: ${rejectionReasons.joinToString(",") { it.name }}")
        }
        val distractorPool = if (pool.size >= 8) {
            pool
        } else {
            val extra = dictionary.learningCandidates(topic = null, mode = mode, limit = 150)
            (pool + extra.filter(::candidateHasSafeIdentity)).distinctBy { it.entryId }
        }
        val fallback = distractorPool
            .mapNotNull { WordGameEngine.primaryTargetWord(it.preview).takeIf(String::isNotBlank) }
            .distinct()
        val selected = when {
            priorityCardIds.isNotEmpty() -> {
                val byId = pool.associateBy { it.entryId }
                priorityCardIds.mapNotNull { byId[it] }
                    .filter { candidate ->
                        val p = progressMap[candidate.entryId]
                        p?.isSuspended != true && p?.isKnownSkipped != true
                    }
                    // Never replace missing persisted comeback IDs with unrelated words.
            }
            source == GameDeckSource.DueReviews -> WordGameEngine.buildDueRoundQueue(
                candidates = pool,
                progressById = progressMap,
                roundSize = resolvedRoundSize,
            )

            source == GameDeckSource.WeakWords -> WordGameEngine.buildWeakRoundQueue(
                candidates = pool,
                progressById = progressMap,
                roundSize = resolvedRoundSize,
            )

            else -> WordGameEngine.buildRoundQueue(
                candidates = pool,
                progressById = progressMap,
                roundSize = resolvedRoundSize,
                targetMaxFrequency = null,
                preferStarterCloze = preferStarter,
                preferClozeCards = (source == GameDeckSource.SmartMix || source == GameDeckSource.WeeklySprint || source is GameDeckSource.Topic || source is GameDeckSource.ExamPack),
                priorityHeadwords = focusHeadwords,
            )
        }
        if (priorityCardIds.isNotEmpty() && selected.map { it.entryId } != priorityCardIds) {
            denyLaunch("priority_mismatch")
            return@LaunchedEffect
        }
        val rawItems = WordGameEngine.makeRoundItems(
            selected = selected,
            allPool = distractorPool,
            fallbackDistractors = fallback,
            progressById = progressMap,
            studyMode = mode,
        )
        val items = if (fresh.settings.profile.isChild) {
            rawItems.map(WordGameEngine::asMultipleChoiceIfReady)
        } else {
            rawItems
        }
        val newPreimages = mutableMapOf<Long, UserDataRepository.FreshWordGamePreimage>()
        for (item in items) {
            val row = storedById[item.card.entryId]
            if (row != null) {
                if (item.card.language != mode.base || row.lang != item.card.language.code ||
                    row.headword != item.card.headword || row.preview != item.card.preview ||
                    row.isSuspended != 0 || row.isKnownSkipped || row.vocabState == "SUSPENDED") {
                    denyLaunch("row_identity_mismatch"); return@LaunchedEffect
                }
            } else {
                if (!gradeVisit.allowsFreshCards || source != GameDeckSource.SmartMix || priorityCardIds.isNotEmpty()) {
                    denyLaunch("fresh_card_disallowed"); return@LaunchedEffect
                }
                val proof = dictionary.qualifyCurrentEntry(item.card.entryId, mode.partner)
                val preimage = proof?.let { UserDataRepository.FreshWordGamePreimage.capture(fresh, item.card, it) }
                if (preimage == null) { denyLaunch("fresh_preimage_unavailable"); return@LaunchedEffect }
                newPreimages[item.card.entryId] = preimage
            }
        }
        // One final admission after dictionary I/O; do not publish a successor's round.
        val published = userData.withUnchangedWordGameLaunchSnapshot(fresh, ticket.dictionaryOrigin) {
            if (gradeVisit.state.value == UserDataRepository.WordGameGradeVisit.State.ACTIVE) {
                roundSnapshot = fresh
                ownedRows = storedById
                freshRows = newPreimages.toMap()
                queue = items
                initialCount = items.size
                cardPresentedAtMs = System.currentTimeMillis()
                isLoading = false
                showNextGradeExercise()
            } else {
                denyLaunch("visit_inactive")
            }
        }
        if (!published) denyLaunch("publish_snapshot_changed")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            // This is only the original keyed launch. Do not retire a successor
            // round or act on a newly attached owner after a failed read.
            fun currentLaunch(): Boolean = launchingWitness != null &&
                currentLaunchTicket === ticket && currentLaunchVisit === gradeVisit &&
                roundVersion == launchingVersion && gradeRound === launchingRound &&
                roundGeneration == launchingGeneration && !launchUnavailable &&
                gradeVisit.state.value == UserDataRepository.WordGameGradeVisit.State.ACTIVE &&
                gradeVisit.receipt === ticket.snapshot.receipt &&
                gradeVisit.dictionaryOrigin == ticket.dictionaryOrigin &&
                userData.isCurrentReaderLibraryMount(gradeVisit.receipt, launchingFrame, launchingWitness)
            if (currentLaunch()) {
                val failOriginal: () -> Unit = { if (currentLaunch()) denyLaunch("dictionary_read_failed") }
                try {
                    val origin = ticket.dictionaryOrigin
                    if (origin == null) {
                        userData.withCurrentLearnOwnerReceipt(gradeVisit.receipt, failOriginal)
                    } else {
                        userData.withCurrentLearnOwnerReceipt(gradeVisit.receipt, origin, failOriginal)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Ownership could not be reconfirmed. Leave the existing
                    // outer owner/visit gate to retire the unavailable route.
                }
            }
        }
    }

    fun speechTextFor(item: GameRoundItem): String =
        item.clozePrompt?.fullSentence?.takeIf { it.isNotBlank() } ?: item.buildTarget

    fun speakSentence(item: GameRoundItem) {
        val text = speechTextFor(item)
        if (text.isBlank()) return
        if (speaker.canSpeak(mode.partner, text)) {
            speaker.speak(text, mode.partner, speechRate, "game_${item.card.entryId}")
        }
    }

    fun finishRoundIfQueueEmpty(remaining: List<GameRoundItem>) {
        if (remaining.isEmpty()) {
            if (terminalGrade && graduatedCount == initialCount && !launchUnavailable) {
                roundFinished = true
            } else holdGradeSession()
        } else {
            cardPresentedAtMs = System.currentTimeMillis()
            showNextGradeExercise()
        }
    }

    fun submitOwnedGrade(
        exercise: UserDataRepository.WordGameGradeExercise?,
        item: GameRoundItem,
        correct: Boolean,
        assisted: Boolean,
        ratingOverride: FsrsRating? = null,
        error: UserDataRepository.OwnedWordGameError? = null,
        afterPublished: () -> Unit = {},
        afterAck: (UserDataRepository.OwnedWordGameGradeOutcome.Committed) -> Unit,
    ) {
        if (exercise == null || gradePending || !isCurrentGradeExercise(exercise, item) ||
            cardPhase != CardPhase.Answering
        ) return
        val request = UserDataRepository.OwnedWordGameGradeRequest(
            receipt = gradeVisit.receipt,
            dictionaryOrigin = gradeVisit.dictionaryOrigin,
            expectedCard = exercise.card,
            candidate = item.card,
            isCorrect = correct,
            usedHintOrNearMiss = assisted,
            responseMs = max(0L, System.currentTimeMillis() - cardPresentedAtMs),
            wasRetriedInRound = item.hadMistakeInRound,
            skill = skillForItem(item),
            assessment = selectedConfidence,
            explicitRatingOverride = ratingOverride,
            error = error,
            lastInQueue = queue.size == 1,
            freshPreimage = exercise.freshPreimage,
        )
        val operation = gradeVisit.begin(exercise, request) ?: return
        gradePending = true
        scope.launch {
            try {
                val result = userData.recordMountedOwnedWordGameGrade(operation)
                if (result !is UserDataRepository.OwnedWordGameGradeOutcome.Committed) {
                    gradePending = false
                    if (gradeVisit.state.value != UserDataRepository.WordGameGradeVisit.State.SAVE_UNAVAILABLE) {
                        holdGradeSession()
                    }
                    return@launch
                }
                var accepted = false
                val published = userData.withCurrentMountedGradeAcknowledgement(operation, result) {
                    if (isCurrentGradeExercise(exercise, item) && gradePending) {
                        ownedRows = ownedRows + (result.savedCard.entryId to result.savedCard)
                        freshRows = freshRows - result.savedCard.entryId
                        result.completedDay?.let { day ->
                            val rows = roundSnapshot.rows
                            roundSnapshot = roundSnapshot.copy(rows = rows.copy(
                                flashcards = ownedRows.values.sortedBy { it.nextReviewAt },
                                dailyStats = rows.dailyStats.filterNot { it.dateKey == day.dateKey } + day,
                            ))
                            terminalGrade = true
                        }
                        gradePending = false
                        sessionXp += result.xp
                        if (result.newlyLearned) newlyLearnedInRound += 1
                        if (result.independentCorrect && item.correctInRound == 0 &&
                            !item.hadMistakeInRound && wrongAttemptCountOnCard == 0
                        ) firstTryCorrectCount += 1
                        afterAck(result)
                        accepted = true
                    }
                }
                if (!published || !accepted) {
                    gradePending = false
                    if (!gradeVisit.suspendWrites(operation)) holdGradeSession()
                } else if (isCurrentGradeExercise(exercise, item)) {
                    speakSentence(item)
                    afterPublished()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // The already-admitted transaction may have committed. Never
                // retry or reuse this visit/request; suppress all offscreen ACK.
                holdGradeSession()
                throw cancelled
            } catch (_: Exception) {
                gradePending = false
                if (!gradeVisit.suspendWrites(operation)) holdGradeSession()
            }
        }
    }

    fun revealAnswer(
        exercise: UserDataRepository.WordGameGradeExercise?,
        item: GameRoundItem,
        alreadyCountedAttempt: Boolean = false,
    ) {
        if (gradePending || !isCurrentGradeExercise(exercise, item) || cardPhase != CardPhase.Answering) return
        if (item.challengeKind != ChallengeKind.MULTIPLE_CHOICE &&
            (typedDraft.rejected || !WordGameTypingAdmission.fits(typedDraft.value.text))) return
        val attemptedText = lastAttempt.ifBlank { selectedChoice.orEmpty() }
        retireMistakeExplanation()
        hideKeyboard()
        submitOwnedGrade(
            exercise, item, correct = false, assisted = false,
            error = UserDataRepository.OwnedWordGameError(roundSessionId, item.buildTarget, attemptedText),
        ) {
            if (!alreadyCountedAttempt) {
                totalAttempts += 1
                comboCount = 0
            }
            consecutiveMisses += 1
            cardPhase = CardPhase.Revealed
            positiveFeedback = false
            if (item.challengeKind != ChallengeKind.MULTIPLE_CHOICE) typedDraft = WordGameTypingDraft(TextFieldValue(""))
        }
    }

    fun advanceAfterConfirmed(wasSpellingPractice: Boolean) {
        if (queue.isEmpty()) return
        val mutable = queue.toMutableList()
        var head = mutable.removeAt(0)
        if (wasSpellingPractice) {
            head = head.copy(
                hadMistakeInRound = true,
                requiredCorrectInRound = 2,
                correctInRound = 0,
            )
            val insertAt = WordGameEngine.reinsertIndex(mutable.size)
            mutable.add(insertAt, head)
        } else {
            head = head.copy(correctInRound = head.correctInRound + 1)
            if (head.correctInRound < head.requiredCorrectInRound) {
                val insertAt = WordGameEngine.reinsertIndex(mutable.size)
                mutable.add(insertAt, head)
            } else {
                graduatedCount += 1
            }
        }
        queue = mutable
        resetCardInputs()
        finishRoundIfQueueEmpty(mutable)
    }

    fun scheduleAdvance(
        exercise: UserDataRepository.WordGameGradeExercise,
        item: GameRoundItem,
        wasSpellingPractice: Boolean,
        immediate: Boolean = false,
    ) {
        scope.launch {
            if (!immediate) delay(if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE) 500L else 1000L)
            if (!isCurrentGradeExercise(exercise, item) || !cardPhase.isFinished || gradePending) return@launch
            val advanced = userData.withCurrentMountedGradeExercise(exercise) {
                if (isCurrentGradeExercise(exercise, item) && cardPhase.isFinished && !gradePending) {
                    advanceAfterConfirmed(wasSpellingPractice)
                }
            }
            if (!advanced && gradeVisit.isShown(exercise)) holdGradeSession()
        }
    }

    fun requeueAfterReveal(exercise: UserDataRepository.WordGameGradeExercise?, item: GameRoundItem) {
        if (exercise == null || !isCurrentGradeExercise(exercise, item) ||
            cardPhase != CardPhase.Revealed || gradePending
        ) return
        scope.launch {
            val admitted = userData.withCurrentMountedGradeExercise(exercise) {
                if (isCurrentGradeExercise(exercise, item) && cardPhase == CardPhase.Revealed && !gradePending) {
                    val mutable = queue.toMutableList()
                    val head = mutable.removeAt(0).copy(
                        hadMistakeInRound = true,
                        requiredCorrectInRound = 2,
                        correctInRound = 0,
                    )
                    val insertAt = WordGameEngine.reinsertIndex(mutable.size)
                    mutable.add(insertAt, head)
                    queue = mutable
                    resetCardInputs()
                    finishRoundIfQueueEmpty(mutable)
                }
            }
            if (!admitted && gradeVisit.isShown(exercise)) holdGradeSession()
        }
    }

    fun completeImmediate(
        exercise: UserDataRepository.WordGameGradeExercise?,
        item: GameRoundItem,
        word: String,
        usedHintOrNearMiss: Boolean,
        ratingOverride: FsrsRating? = null,
    ) {
        if (exercise == null || !isCurrentGradeExercise(exercise, item) || gradePending) return
        retireMistakeExplanation()
        val revealedAssistance = progressiveHintProgress.assistanceForGrade(
            usedHintOrNearMiss || usedHint || wrongAttemptCountOnCard > 0,
        )
        val evidence = RecallEvidenceClassifier.classify(
            mode = when (item.challengeKind) {
                ChallengeKind.TYPING -> RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED
                ChallengeKind.WORD_BUILDER -> RecallAttemptMode.WORD_BUILDER
                ChallengeKind.MULTIPLE_CHOICE -> RecallAttemptMode.MULTIPLE_CHOICE
            },
            usedHint = revealedAssistance,
            isRetry = item.hadMistakeInRound || wrongAttemptCountOnCard > 0,
            blankInput = word.isBlank(),
        )
        val usedAssistance = revealedAssistance || evidence?.kind == RecallEvidenceKind.ASSISTED_PRODUCTION
        val wasGuess = selectedConfidence == UserDataRepository.Confidence.GUESSED
        val reinsertWithoutCredit = ratingOverride == FsrsRating.HARD || wasGuess
        hideKeyboard()
        submitOwnedGrade(
            exercise, item, correct = true, assisted = usedAssistance,
            ratingOverride = ratingOverride,
            afterPublished = { scheduleAdvance(exercise, item, reinsertWithoutCredit) },
        ) { ack ->
            totalAttempts += 1
            if (ack.independentCorrect) {
                comboCount += 1
                consecutiveMisses = 0
            } else {
                comboCount = 0
            }
            lastAttempt = ""
            lastAttemptWasNearMiss = false
            positiveFeedback = true
            cardPhase = CardPhase.Confirmed(word = word, xp = ack.xp, wasSpellingPractice = reinsertWithoutCredit)
        }
    }

    fun submitText(
        input: String,
        item: GameRoundItem,
        exercise: UserDataRepository.WordGameGradeExercise?,
    ) {
        if (!isCurrentGradeExercise(exercise, item) || gradePending || cardPhase != CardPhase.Answering) return
        if (typedDraft.rejected) return
        val trimmed = WordGameTypingAdmission.submittedText(input) ?: return
        when (WordGameEngine.checkTypedAnswer(trimmed, item.buildTarget, item.acceptedAnswers)) {
            AnswerCheckResult.Exact -> completeImmediate(exercise, item, trimmed, usedHintOrNearMiss = false)
            is AnswerCheckResult.TajikLetterNearMiss -> {
                retireMistakeExplanation()
                lastAttempt = trimmed
                lastAttemptWasNearMiss = true
                wrongAttemptCountOnCard += 1
                usedHint = true
            }
            AnswerCheckResult.Wrong -> {
                retireMistakeExplanation()
                lastAttempt = trimmed
                lastAttemptWasNearMiss = false
                wrongAttemptCountOnCard += 1
                totalAttempts += 1
                comboCount = 0
                if (wrongAttemptCountOnCard >= 2) {
                    revealAnswer(exercise, item, alreadyCountedAttempt = true)
                }
            }
        }
    }

    fun submitRevealedSpelling(
        input: String,
        item: GameRoundItem,
        exercise: UserDataRepository.WordGameGradeExercise?,
    ) {
        if (exercise == null || !isCurrentGradeExercise(exercise, item) ||
            cardPhase != CardPhase.Revealed || gradePending
        ) return
        if (typedDraft.rejected) return
        val trimmed = WordGameTypingAdmission.submittedText(input) ?: return
        retireMistakeExplanation()
        if (WordGameEngine.checkTypedAnswer(trimmed, item.buildTarget, item.acceptedAnswers) == AnswerCheckResult.Exact) {
            hideKeyboard()
            var accepted = false
            scope.launch {
                val admitted = userData.withCurrentMountedGradeExercise(exercise) {
                    if (isCurrentGradeExercise(exercise, item) && cardPhase == CardPhase.Revealed && !gradePending) {
                        retireMistakeExplanation()
                        lastAttempt = ""
                        lastAttemptWasNearMiss = false
                        cardPhase = CardPhase.Confirmed(word = item.buildTarget, xp = 0, wasSpellingPractice = true)
                        accepted = true
                    }
                }
                if (admitted && accepted && isCurrentGradeExercise(exercise, item)) {
                    speakSentence(item)
                    scheduleAdvance(exercise, item, wasSpellingPractice = true)
                }
            }
        } else {
            lastAttempt = trimmed
        }
    }

    val title = when (source) {
        GameDeckSource.SmartMix -> stringResource(R.string.game_smart_mix)
        GameDeckSource.WeeklySprint -> stringResource(R.string.weekly_challenge_title)
        GameDeckSource.DueReviews -> stringResource(R.string.game_due_reviews_title)
        GameDeckSource.WeakWords -> stringResource(R.string.game_weak_words)
        GameDeckSource.Saved -> stringResource(R.string.tab_saved)
        is GameDeckSource.Topic -> localizedTopicName(source.topic)
        is GameDeckSource.ExamPack -> source.label
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ReadOnlyStudyLanguageTitle(title, mode) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (currentGradeState == UserDataRepository.WordGameGradeVisit.State.ACTIVE &&
                        !roundFinished && initialCount > 0) {
                        Row(
                            modifier = Modifier.padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (comboCount >= 2) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = LocalExtendedColors.current.accentAmber,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        "${comboCount}×",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = LocalExtendedColors.current.accentAmber,
                                    )
                                }
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    "+$sessionXp XP",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            currentGradeState == UserDataRepository.WordGameGradeVisit.State.SAVE_UNAVAILABLE -> {
                Column(
                    Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.wordgame_local_save_unconfirmed), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.wordgame_local_no_credit))
                    Button(
                        enabled = !gradePending && !localPending && queue.isNotEmpty(),
                        onClick = {
                            handleLocalAction {
                                if (queue.isNotEmpty() && gradeVisit.startLocalPractice()) {
                                    localPractice = LocalWordPractice(queue.toList())
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.wordgame_local_continue)) }
                    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.game_done))
                    }
                }
            }

            currentGradeState == UserDataRepository.WordGameGradeVisit.State.LOCAL_ONLY -> {
                val practice = localPractice
                if (practice == null) {
                    EmptyState(icon = Icons.Filled.AutoAwesome, title = stringResource(R.string.wordgame_session_unavailable),
                        message = "", modifier = Modifier.padding(padding))
                } else {
                    LocalWordPracticePanel(
                        practice = practice, busy = localPending,
                        applyChange = { change ->
                            handleLocalAction {
                                if (localPractice === practice &&
                                    gradeVisit.state.value == UserDataRepository.WordGameGradeVisit.State.LOCAL_ONLY) {
                                    localPractice = change(practice)
                                }
                            }
                        },
                        onBack = onBack, modifier = Modifier.padding(padding),
                    )
                }
            }

            launchUnavailable -> {
                EmptyState(
                    icon = Icons.Filled.AutoAwesome,
                    title = stringResource(R.string.wordgame_session_unavailable),
                    message = "",
                    modifier = Modifier.padding(padding),
                )
            }

            gradePending || isLoading -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            initialCount == 0 -> {
                EmptyState(
                    icon = Icons.Filled.AutoAwesome,
                    title = title,
                    message = stringResource(R.string.game_empty_message),
                    modifier = Modifier.padding(padding),
                )
            }

            roundFinished -> {
                val renderedRound = gradeRound
                val renderedSnapshot = roundSnapshot
                val progress by remember(renderedSnapshot.settings.owner) {
                    settings.milestones(renderedSnapshot.settings.owner)
                }.collectAsStateWithLifecycle(initialValue = null)
                var dismissed by remember(renderedRound) { mutableStateOf(false) }
                val summary = remember(flashcards, dailyStats, dailyGoal, lexiconStats, placementLevel, placementBaselineWords) {
                    WordGameEngine.computeSummary(
                        progress = flashcards.map { it.toSnapshot() },
                        logs = dailyStats.map { it.toSnapshot() },
                        dailyGoal = dailyGoal,
                        lexiconStats = lexiconStats,
                        placementLevel = placementLevel,
                        placementBaselineWords = placementBaselineWords,
                    )
                }
                val completedRoundsNow = remember(dailyStats) {
                    WordGameEngine.checkedCompletedRounds(dailyStats.map { it.toSnapshot() })
                }
                val nextSize = remember(completedRoundsNow, activeProfile.kind) {
                    WordGameEngine.recommendedRoundSize(completedRoundsNow, activeProfile.kind)
                }
                val isStillWarmUp = WordGameEngine.isStarterWarmUp(completedRoundsNow)
                val accuracy = if (totalAttempts > 0) {
                    ((firstTryCorrectCount.toDouble() / totalAttempts.toDouble()) * 100.0).roundToInt()
                } else {
                    100
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ProfileAvatarCircle(
                            avatar = activeProfile.avatar,
                            colorHex = activeProfile.colorHex,
                        )
                        Icon(
                            Icons.Filled.EmojiEvents,
                            contentDescription = null,
                            tint = Color(0xFFFFB300),
                            modifier = Modifier.size(56.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(R.string.profile_round_complete_named, activeProfile.localizedDisplayName()),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.summary_competence_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isStillWarmUp) {
                            stringResource(R.string.game_warmup_complete_sub, nextSize)
                        } else {
                            stringResource(R.string.game_round_complete_sub)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    if (summary != null) {
                        val weeklyHabit = remember(dailyStats, weeklyGoalDays) {
                            ZeroWillpowerEngine.computeWeeklyHabit(dailyStats.map { it.toSnapshot() }, weeklyGoalDays)
                        }
                        Text(
                            stringResource(R.string.weekly_goal_days, weeklyHabit.completedDaysThisWeek, weeklyHabit.goalDays),
                            style = MaterialTheme.typography.labelLarge,
                            color = LocalExtendedColors.current.success,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SummaryStatTile("+$sessionXp", "XP", Modifier.weight(1f).fillMaxHeight())
                        SummaryStatTile("$accuracy%", stringResource(R.string.game_accuracy), Modifier.weight(1f).fillMaxHeight())
                        if (summary != null) {
                            SummaryStatTile(stringResource(R.string.days_short, summary.currentStreakDays),
                                stringResource(R.string.game_streak), Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (summary == null) {
                        Text(stringResource(R.string.progress_snapshot_unavailable),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (summary != null && summary.todayReviewed >= dailyGoal) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = LocalExtendedColors.current.successContainer,
                            ) {
                                Text(
                                    stringResource(R.string.game_daily_goal_met),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = LocalExtendedColors.current.success,
                                )
                            }
                        }
                    }
                    progress?.let { shown ->
                        val today = java.time.LocalDate.now()
                        if (shown.day == today && shown.items.size == 50) {
                            Text(stringResource(R.string.practice_rest))
                        }
                        val target = shown.suggestion(today, dailyGoal)
                        if (!dismissed && target != null) {
                            Spacer(Modifier.height(8.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        if (dismissed || gradeRound !== renderedRound || !roundFinished) return@OutlinedButton
                                        dismissed = true
                                        scope.launch {
                                            try {
                                                settings.acceptPracticeGoal(renderedSnapshot.settings, ticket.dictionaryOrigin, shown, target) {
                                                    gradeRound === renderedRound && roundFinished && !isLoading &&
                                                        gradeVisit.state.value == UserDataRepository.WordGameGradeVisit.State.ACTIVE
                                                }
                                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                // Do not claim a goal change or retry an uncertain acknowledgement.
                                            }
                                        }
                                    },
                                ) { Text(stringResource(R.string.practice_change_goal, target)) }
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { dismissed = true },
                                ) { Text(stringResource(R.string.practice_keep_goal)) }
                            }
                        }
                    }
                    if (newlyLearnedInRound > 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.game_new_started, newlyLearnedInRound),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    Button(
                        onClick = {
                            val next = Any()
                            if (roundFinished && gradeVisit.advanceRound(renderedRound, next)) {
                                gradeRound = next
                                isLoading = true
                                roundFinished = false
                                roundVersion += 1
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (isStillWarmUp) {
                                stringResource(R.string.game_start_next_size_arrow, nextSize)
                            } else {
                                stringResource(R.string.game_play_again)
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.game_done)) }
                }
            }

            queue.isEmpty() -> {
                val emptyText = when (source) {
                    GameDeckSource.DueReviews -> stringResource(R.string.game_empty_due)
                    GameDeckSource.WeakWords -> stringResource(R.string.game_empty_weak)
                    else -> stringResource(R.string.game_empty_message)
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    EmptyState(
                        icon = Icons.Filled.AutoAwesome,
                        title = title,
                        message = emptyText,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = onBack) {
                        Text(stringResource(R.string.game_done))
                    }
                }
            }

            else -> {
                val item = queue.first()
                val renderedGrade = shownGrade
                val renderedPhase = cardPhase
                @Suppress("StateFlowValueCalledInComposition")
                val renderedInteractionFrame = settings.practicePresentation.value
                val renderedWitness = ticket.snapshot.receipt.mountedStore.witness
                fun currentInteraction(permittedPhase: Boolean): Boolean =
                    admitsWordGameTransientCardAction(
                        renderedPhase, cardPhase, renderedInteractionFrame, settings.practicePresentation.value,
                        isCurrentGradeExercise(renderedGrade, item),
                        userData.isCurrentReaderLibraryMount(ticket.snapshot.receipt, renderedInteractionFrame, renderedWitness),
                        gradePending, permittedPhase,
                    )
                fun currentAnswerInput(): Boolean =
                    currentInteraction(renderedPhase == CardPhase.Answering || renderedPhase == CardPhase.Revealed)
                fun currentMistakeAnswer(): String =
                    if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE) selectedChoice.orEmpty() else lastAttempt
                val renderedMistakeAttempt = WordGameMistakeAttempt(
                    mistakeAttemptRevision, renderedGrade, currentMistakeAnswer(),
                )
                fun currentExplanation(): Boolean = progressiveHintMounted &&
                    currentInteraction(renderedPhase == CardPhase.Revealed) &&
                    renderedMistakeAttempt.matches(mistakeAttemptRevision, shownGrade, currentMistakeAnswer())
                fun explainRenderedMistake() {
                    if (!currentExplanation()) return
                    val explanation = WordGameEngine.diagnoseMistake(
                        attempt = renderedMistakeAttempt.answer,
                        target = item.buildTarget,
                        headword = item.card.headword,
                        preview = item.card.preview,
                        posLabel = item.card.pos?.label,
                        hintTag = item.clozePrompt?.hintTag,
                        example = item.clozePrompt?.fullSentence ?: item.card.examplePartner,
                    )
                    if (currentExplanation()) {
                        mistakeExplanation = WordGameMistakeExplanation(renderedMistakeAttempt, explanation)
                    }
                }
                val displayedMistakeExplanation = mistakeExplanation?.takeIf {
                    currentExplanation() &&
                        it.attempt.matches(mistakeAttemptRevision, renderedGrade, renderedMistakeAttempt.answer)
                }?.text
                LaunchedEffect(renderedGrade, renderedPhase) {
                    if (item.challengeKind != ChallengeKind.MULTIPLE_CHOICE && !renderedPhase.isFinished) {
                        delay(80)
                        if (currentAnswerInput()) runCatching { answerFocusRequester.requestFocus() }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .responsiveWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { (graduatedCount.toFloat() / max(1, initialCount).toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.game_learned_progress, graduatedCount, initialCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (queue.size > 1) {
                            Text(
                                stringResource(R.string.game_in_queue, queue.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (isStarterRound && graduatedCount == 0 && wrongAttemptCountOnCard == 0 && cardPhase == CardPhase.Answering && item.challengeKind == ChallengeKind.TYPING) {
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
                                    stringResource(R.string.game_starter_coach_tip),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 3-Miss Cognitive Fatigue Safety Valve (§29.7)
                    if (consecutiveMisses >= 3 && cardPhase == CardPhase.Answering) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    stringResource(R.string.loc_learning_gentler),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    val canOfferChoice = remember(item) { WordGameEngine.canPresentMultipleChoice(item) }
                                    if (item.challengeKind != ChallengeKind.MULTIPLE_CHOICE && canOfferChoice && !typedDraft.rejected) {
                                        TextButton(
                                            onClick = {
                                                if (renderedGrade != null && !typedDraft.rejected &&
                                                    currentInteraction(renderedPhase == CardPhase.Answering)) {
                                                    scope.launch {
                                                        userData.withCurrentMountedGradeExercise(renderedGrade) {
                                                            if (currentInteraction(renderedPhase == CardPhase.Answering) && !typedDraft.rejected &&
                                                                WordGameEngine.canPresentMultipleChoice(item)) {
                                                                val mutable = queue.toMutableList()
                                                                mutable[0] = WordGameEngine.asMultipleChoiceIfReady(mutable[0]).copy(
                                                                    hadMistakeInRound = true,
                                                                    requiredCorrectInRound = max(2, mutable[0].requiredCorrectInRound),
                                                                )
                                                                queue = mutable
                                                                resetCardInputs()
                                                                consecutiveMisses = 0
                                                                showNextGradeExercise()
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                        ) { Text(stringResource(R.string.loc_learning_switch_choice)) }
                                    }
                                    TextButton(
                                        onClick = {
                                            if (currentInteraction(renderedPhase == CardPhase.Answering)) {
                                                // Partial-session completion/award is not yet durable.
                                                // Leave the round normally; never display an artificial error.
                                                holdGradeSession()
                                                hideKeyboard()
                                                onBack()
                                            }
                                        },
                                    ) { Text(stringResource(R.string.game_done)) }
                                }
                            }
                        }
                    }

                    // Lingvist Sentence Card
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val badgeText = when {
                                        item.hadMistakeInRound -> stringResource(
                                            R.string.game_practice_x,
                                            max(1, item.requiredCorrectInRound - item.correctInRound),
                                        )
                                        item.isNewWord -> stringResource(R.string.game_tag_new)
                                        else -> stringResource(R.string.game_badge_review)
                                    }
                                    val ext = LocalExtendedColors.current
                                    val badgeBg = when {
                                        item.hadMistakeInRound -> ext.warningContainer
                                        item.isNewWord -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else -> ext.successContainer
                                    }
                                    val badgeFg = when {
                                        item.hadMistakeInRound -> ext.warning
                                        item.isNewWord -> MaterialTheme.colorScheme.primary
                                        else -> ext.success
                                    }
                                    TagPill(badgeText, badgeFg, badgeBg)

                                    if (item.isCollocation) {
                                        TagPill(
                                            stringResource(R.string.game_tag_collocation),
                                            MaterialTheme.colorScheme.secondary,
                                            MaterialTheme.colorScheme.secondaryContainer,
                                        )
                                    } else {
                                        item.card.pos?.let {
                                            TagPill(
                                                it.localizedLabel(),
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                                MaterialTheme.colorScheme.surfaceVariant,
                                            )
                                        }
                                    }

                                    item.clozePrompt?.hintTag?.takeIf { it.isNotBlank() }?.let { hintTag ->
                                        TagPill(
                                            hintTag,
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                        )
                                    }

                                    item.card.topic?.takeIf { it.isNotBlank() }?.let { topic ->
                                        TagPill(
                                            localizedTopicName(topic),
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                        )
                                    }
                                }

                                val currentSpeechText = speechTextFor(item)
                                if (currentSpeechText.isNotBlank() && speaker.canSpeak(mode.partner, currentSpeechText) && (cardPhase == CardPhase.Revealed || cardPhase.isFinished)) {
                                    IconButton(
                                        onClick = { speakSentence(item) },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = stringResource(R.string.listen))
                                    }
                                }
                            }

                            val prompt = item.clozePrompt
                            if (prompt != null) {
                                val baseSize = MaterialTheme.typography.titleLarge
                                ClozeSentenceDisplay(
                                    prompt = prompt,
                                    typedText = if (typedDraft.rejected) "" else typedDraft.value.text,
                                    phase = cardPhase,
                                    fontScale = fontScale.scale,
                                    baseFontSize = baseSize.fontSize,
                                )
                            } else {
                                val baseSize = MaterialTheme.typography.headlineSmall
                                Text(
                                    text = item.card.headword,
                                    style = baseSize.copy(fontSize = baseSize.fontSize * fontScale.scale),
                                    fontWeight = FontWeight.Bold,
                                )
                                val sourceLangLabel = when (mode.base) {
                                    Language.UZBEK -> stringResource(R.string.lang_uzbek)
                                    Language.RUSSIAN -> stringResource(R.string.lang_russian)
                                    Language.ENGLISH -> stringResource(R.string.lang_english)
                                    Language.TAJIK -> stringResource(R.string.lang_tajik)
                                }
                                val partnerLangLabel = if (mode.partner == Language.ENGLISH) {
                                    stringResource(R.string.lang_english)
                                } else {
                                    stringResource(R.string.lang_russian)
                                }
                                Text(
                                    text = "$sourceLangLabel → $partnerLangLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                item.clozeSentence?.let { cloze ->
                                    Text(
                                        text = cloze,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            HorizontalDivider()

                            val revealedImageKey = if (cardPhase == CardPhase.Revealed || cardPhase.isFinished) {
                                wordImages.imageKeyFor(item.card.language, item.card.headword)
                            } else {
                                null
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // Base-language translation of the missing word/collocation only
                                    val baseBadgeColor = LocalLanguageColors.current.of(mode.base)
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LangCodeBadge(mode.base.tag, baseBadgeColor)
                                        Text(
                                            item.card.headword,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }

                                    // Russian translation of the missing word in TJ_EN / UZ_EN (never spoiling *_RU answers)
                                    if (mode.partner == Language.ENGLISH && mode.base != Language.RUSSIAN) {
                                        val ruWord = prompt?.translationRuHighlight?.trim()?.takeIf { it.isNotEmpty() }
                                            ?: item.previewRu?.trim()?.takeIf { it.isNotEmpty() }
                                        if (ruWord != null) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                LangCodeBadge("RU", LocalLanguageColors.current.russian)
                                                Text(
                                                    ruWord,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }

                                    // Optional / post-reveal full sentence translation to clarify the other words in reused sentences
                                    val fullBaseSentence = when (mode.base) {
                                        Language.UZBEK -> prompt?.translationUz
                                        Language.RUSSIAN -> prompt?.translationRu
                                        else -> prompt?.translationTg
                                    }?.trim()?.takeIf { it.isNotEmpty() }
                                    val fullRuSentence = if (mode.partner == Language.ENGLISH && mode.base != Language.RUSSIAN) {
                                        prompt?.translationRu?.trim()?.takeIf { it.isNotEmpty() }
                                    } else {
                                        null
                                    }
                                    if (fullBaseSentence != null || fullRuSentence != null) {
                                        val revealedOrToggled = showSentenceTranslation ||
                                            cardPhase == CardPhase.Revealed ||
                                            cardPhase.isFinished
                                        if (!revealedOrToggled && cardPhase == CardPhase.Answering) {
                                            TextButton(
                                                onClick = {
                                                    if (currentInteraction(renderedPhase == CardPhase.Answering)) {
                                                        showSentenceTranslation = true
                                                        usedHint = true
                                                    }
                                                },
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                                            ) {
                                                Text(
                                                    stringResource(R.string.game_show_sentence_translation),
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                        if (revealedOrToggled) {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                fullBaseSentence?.let { sent ->
                                                    Text(
                                                        text = sent,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                fullRuSentence?.let { ruSent ->
                                                    Text(
                                                        text = ruSent,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                if (revealedImageKey != null) {
                                    WordIllustration(
                                        imageKey = revealedImageKey,
                                        contentDescription = item.card.headword,
                                        size = 72.dp,
                                        cornerRadius = 12.dp,
                                    )
                                }
                            }
                        }
                    }

                    if (positiveFeedback) {
                        Text(
                            stringResource(R.string.game_correct),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = LocalExtendedColors.current.success,
                        )
                    }

                    if (cardPhase == CardPhase.Answering) {
                        ConfidenceSelector(
                            selected = selectedConfidence,
                            onSelect = {
                                if (currentInteraction(renderedPhase == CardPhase.Answering)) selectedConfidence = it
                            },
                        )
                    }

                    if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item.choices.forEach { choice ->
                                val isPicked = selectedChoice == choice
                                val isRight = choice.equals(item.targetAnswer, ignoreCase = true)
                                val bgColor = when {
                                    cardPhase == CardPhase.Revealed && isRight -> LocalExtendedColors.current.successContainer
                                    selectedChoice == null -> MaterialTheme.colorScheme.surfaceContainerLow
                                    isRight -> LocalExtendedColors.current.successContainer
                                    isPicked -> LocalExtendedColors.current.errorContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
                                }
                                Surface(
                                    color = bgColor,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = selectedChoice == null && cardPhase == CardPhase.Answering && !gradePending) {
                                            if (selectedChoice != null ||
                                                !currentInteraction(renderedPhase == CardPhase.Answering)
                                            ) return@clickable
                                            retireMistakeExplanation()
                                            selectedChoice = choice
                                            if (isRight) {
                                                completeImmediate(renderedGrade, item, choice, usedHintOrNearMiss = false)
                                            } else {
                                                revealAnswer(renderedGrade, item)
                                            }
                                        },
                                ) {
                                    Text(
                                        text = choice,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }

                        if (cardPhase == CardPhase.Revealed) {
                            TextButton(
                                onClick = {
                                    explainRenderedMistake()
                                },
                            ) { Text(stringResource(R.string.loc_learning_why_wrong)) }
                            if (displayedMistakeExplanation != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            displayedMistakeExplanation,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        TextButton(onClick = {}, enabled = false) {
                                            Text(stringResource(R.string.wordgame_session_unavailable))
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = { requeueAfterReveal(renderedGrade, item) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.game_got_it)) }
                        } else {
                            OutlinedButton(
                                onClick = { revealAnswer(renderedGrade, item) },
                                enabled = cardPhase == CardPhase.Answering && !gradePending,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.game_show_answer))
                            }
                        }
                    } else {
                        val confirmed = cardPhase as? CardPhase.Confirmed
                        if (confirmed != null) {
                            Surface(
                                color = LocalExtendedColors.current.successContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        renderedGrade?.let {
                                            scheduleAdvance(it, item, confirmed.wasSpellingPractice, immediate = true)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = LocalExtendedColors.current.success)
                                    Text(
                                        text = when {
                                            confirmed.wasSpellingPractice -> stringResource(R.string.game_spelling_practiced)
                                            confirmed.xp > 0 -> "${stringResource(R.string.game_correct)} +${confirmed.xp} XP"
                                            else -> stringResource(R.string.game_correct)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LocalExtendedColors.current.success,
                                    )
                                }
                            }
                        } else {
                            val hasInput = typedDraft.submittedText { it.text } != null
                            if (cardPhase == CardPhase.Revealed) {
                                Surface(
                                    color = LocalExtendedColors.current.warningContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.game_type_to_practice, item.buildTarget),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = LocalExtendedColors.current.warning,
                                        )
                                        if (lastAttempt.isNotEmpty()) {
                                            Text(
                                                text = buildDiffAnnotatedString(
                                                    lastAttempt, item.buildTarget,
                                                    stringResource(R.string.wordgame_answer_too_long),
                                                    warningColor = LocalExtendedColors.current.warning,
                                                    matchColor = LocalExtendedColors.current.success,
                                                    missColor = LocalExtendedColors.current.error,
                                                ),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            } else if (lastAttempt.isNotEmpty()) {
                                Surface(
                                    color = LocalExtendedColors.current.warningContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = if (lastAttemptWasNearMiss) {
                                                stringResource(R.string.game_almost_check_spelling)
                                            } else {
                                                stringResource(R.string.game_not_quite_fix)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = LocalExtendedColors.current.warning,
                                        )
                                        Text(
                                            text = buildDiffAnnotatedString(
                                                lastAttempt, item.buildTarget,
                                                stringResource(R.string.wordgame_answer_too_long),
                                                warningColor = LocalExtendedColors.current.warning,
                                                matchColor = LocalExtendedColors.current.success,
                                                missColor = LocalExtendedColors.current.error,
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }

                            val placeholderText = if (item.isCollocation) {
                                stringResource(R.string.game_type_missing_phrase)
                            } else {
                                stringResource(R.string.game_type_missing_word)
                            }
                            AssessmentKeyboard {
                                OutlinedTextField(
                                    value = typedDraft.value,
                                    onValueChange = {
                                        if (currentAnswerInput()) typedDraft = typedDraft.replace(it) { field -> field.text }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(answerFocusRequester)
                                        .bringIntoViewOnKeyboard(extraBottomDp = 120.dp, triggerKey = renderedGrade)
                                        .keyboardDismissExempt(),
                                    placeholder = {
                                        Text(
                                            text = placeholderText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.None,
                                        autoCorrectEnabled = false,
                                        imeAction = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            if (currentAnswerInput() && typedDraft.submittedText { it.text } != null) {
                                                if (cardPhase == CardPhase.Revealed) {
                                                    submitRevealedSpelling(typedDraft.value.text, item, renderedGrade)
                                                } else {
                                                    submitText(typedDraft.value.text, item, renderedGrade)
                                                }
                                            }
                                        },
                                    ),
                                )
                            }

                            SpecialCharKeyboardBar(
                                targetLanguage = mode.partner,
                                onInsert = { tok ->
                                    if (currentAnswerInput() && !typedDraft.rejected) {
                                        typedDraft = typedDraft.replace(typedDraft.value.insertAtCaret(tok)) { it.text }
                                    }
                                },
                            )

                            if (typedDraft.rejected) {
                                Text(stringResource(R.string.wordgame_answer_too_long), color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = {
                                    if (currentAnswerInput()) typedDraft = WordGameTypingDraft(TextFieldValue(""))
                                }) { Text(stringResource(R.string.clear)) }
                            }

                            if (progressiveHintText != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        progressiveHintText!!,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }

                            if (cardPhase == CardPhase.Answering) {
                                // Freeze exactly this mounted exercise and its original launch owner.
                                val renderedHintRound = roundGeneration
                                val renderedHintVersion = roundVersion
                                val renderedHintExercise = progressiveHintExercise
                                val renderedHintProgress = progressiveHintProgress
                                val renderedHintSnapshot = roundSnapshot
                                @Suppress("StateFlowValueCalledInComposition")
                                val renderedHintFrame = settings.practicePresentation.value
                                fun isCurrentHintExercise(): Boolean =
                                    progressiveHintMounted && !launchUnavailable && !isLoading && !roundFinished && !gradePending &&
                                        !typedDraft.rejected && WordGameTypingAdmission.fits(typedDraft.value.text) &&
                                        isCurrentGradeExercise(renderedGrade, item) && cardPhase == CardPhase.Answering && roundGeneration == renderedHintRound &&
                                        roundVersion == renderedHintVersion && progressiveHintExercise === renderedHintExercise &&
                                        progressiveHintProgress === renderedHintProgress &&
                                        roundSnapshot === renderedHintSnapshot && queue.firstOrNull() === item &&
                                        settings.practicePresentation.value === renderedHintFrame &&
                                        renderedHintFrame.allows(renderedHintSnapshot.settings.owner)

                                fun revealProgressiveHint(tier: ProgressiveHintTier) {
                                    if (!isCurrentHintExercise() || !progressiveHintProgress.canReveal(tier)) return
                                    scope.launch {
                                        val publishHint: () -> Unit = {
                                            if (isCurrentHintExercise() && progressiveHintProgress.canReveal(tier)) {
                                                val clue = ZeroWillpowerEngine.buildProgressiveHint(
                                                    tier = tier,
                                                    posLabel = item.card.pos?.label,
                                                    topic = item.card.topic,
                                                    contextSentence = item.clozePrompt?.let { "${it.prefix}___${it.suffix}" },
                                                    targetAnswer = item.buildTarget,
                                                )
                                                val next = progressiveHintProgress.reveal(tier, clue, isCurrentHintExercise())
                                                if (next != null) {
                                                    progressiveHintProgress = next
                                                    usedHint = true
                                                    hintsUsedOnCard++
                                                    progressiveHintText = clue
                                                }
                                            }
                                        }
                                        val direction = ticket.dictionaryOrigin
                                        if (direction == null) {
                                            userData.withCurrentLearnOwnerReceipt(renderedHintSnapshot.receipt, publishHint)
                                        } else {
                                            // Dictionary direction has its own epoch. Use the actual combined
                                            // admission fence; refreshing rows is not a new launch or deck.
                                            val fresh = userData.readWordGameLaunchSnapshot(
                                                renderedHintSnapshot.receipt, includeSaved = false,
                                            ) ?: return@launch
                                            if (!isCurrentHintExercise() || fresh.receipt != renderedHintSnapshot.receipt ||
                                                fresh.settings.owner != renderedHintSnapshot.settings.owner
                                            ) return@launch
                                            userData.withUnchangedWordGameLaunchSnapshot(fresh, direction, publishHint)
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        enabled = !typedDraft.rejected && progressiveHintProgress.canReveal(ProgressiveHintTier.CATEGORY),
                                        onClick = { revealProgressiveHint(ProgressiveHintTier.CATEGORY) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    ) { Text(stringResource(R.string.hint_tier_1), style = MaterialTheme.typography.labelSmall, maxLines = 1) }

                                    OutlinedButton(
                                        enabled = !typedDraft.rejected && progressiveHintProgress.canReveal(ProgressiveHintTier.COLLOCATION),
                                        onClick = { revealProgressiveHint(ProgressiveHintTier.COLLOCATION) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    ) { Text(stringResource(R.string.hint_tier_2), style = MaterialTheme.typography.labelSmall, maxLines = 1) }

                                    OutlinedButton(
                                        enabled = !typedDraft.rejected && progressiveHintProgress.canReveal(ProgressiveHintTier.FORM),
                                        onClick = { revealProgressiveHint(ProgressiveHintTier.FORM) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    ) { Text(stringResource(R.string.hint_tier_3), style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                                }
                            }

                            if (cardPhase == CardPhase.Revealed) {
                                TextButton(
                                    onClick = {
                                        if (typedDraft.rejected ||
                                            !WordGameTypingAdmission.fits(renderedMistakeAttempt.answer)) return@TextButton
                                        explainRenderedMistake()
                                    },
                                    enabled = !typedDraft.rejected && WordGameTypingAdmission.fits(lastAttempt),
                                ) { Text(stringResource(R.string.loc_learning_why_wrong)) }
                                if (displayedMistakeExplanation != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                displayedMistakeExplanation,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            TextButton(onClick = {}, enabled = false) {
                                                Text(stringResource(R.string.wordgame_session_unavailable))
                                            }
                                        }
                                    }
                                }
                            }

                            if (lastAttempt.isNotBlank() && cardPhase != CardPhase.Answering) {
                                // No raw report submission or ambient appeal correction
                                // until a separate owned and explicitly consented writer.
                                TextButton(onClick = {}, enabled = false) {
                                    Text(stringResource(R.string.practice_i_was_right))
                                }
                            }

                            val canHint = !typedDraft.rejected && WordGameTypingAdmission.fits(typedDraft.value.text) &&
                                !gradePending && isCurrentGradeExercise(renderedGrade, item) &&
                                cardPhase == CardPhase.Answering && WordGameEngine.canUseHint(
                                currentInput = typedDraft.value.text,
                                target = item.buildTarget,
                                hintsUsed = hintsUsedOnCard,
                            )
                            AdaptiveButtonPair(
                                spacing = 8.dp,
                                first = { mod ->
                                    OutlinedButton(
                                        modifier = mod,
                                        onClick = {
                                            if (canHint && !typedDraft.rejected &&
                                                WordGameTypingAdmission.fits(typedDraft.value.text) && !gradePending &&
                                                isCurrentGradeExercise(renderedGrade, item) && cardPhase == CardPhase.Answering
                                            ) {
                                                val nextHint = WordGameEngine.nextHintText(
                                                    currentInput = typedDraft.value.text,
                                                    target = item.buildTarget,
                                                    hintsUsed = hintsUsedOnCard,
                                                )
                                                if (WordGameTypingAdmission.fits(nextHint)) {
                                                    usedHint = true
                                                    hintsUsedOnCard += 1
                                                    typedDraft = WordGameTypingDraft(TextFieldValue(nextHint, TextRange(nextHint.length)))
                                                }
                                            }
                                        },
                                        enabled = canHint,
                                    ) {
                                        Icon(Icons.Filled.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.game_hint))
                                    }
                                },
                                second = { mod ->
                                    if (cardPhase == CardPhase.Answering && !hasInput && !typedDraft.rejected) {
                                        Button(
                                            onClick = { revealAnswer(renderedGrade, item) },
                                            modifier = mod,
                                        ) {
                                            Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.size(6.dp))
                                            Text(stringResource(R.string.game_learn_word))
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                if (currentAnswerInput() && typedDraft.submittedText { it.text } != null) {
                                                    if (renderedPhase == CardPhase.Revealed) {
                                                        submitRevealedSpelling(typedDraft.value.text, item, renderedGrade)
                                                    } else {
                                                        submitText(typedDraft.value.text, item, renderedGrade)
                                                    }
                                                }
                                            },
                                            enabled = hasInput,
                                            modifier = mod,
                                        ) { Text(stringResource(R.string.game_check)) }
                                    }
                                },
                            )

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (cardPhase == CardPhase.Revealed) {
                                    TextButton(onClick = { requeueAfterReveal(renderedGrade, item) }) {
                                        Text(stringResource(R.string.game_skip_practice_later))
                                    }
                                } else if (hasInput) {
                                    TextButton(onClick = { revealAnswer(renderedGrade, item) }) {
                                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.game_show_answer))
                                    }
                                } else {
                                    Spacer(Modifier.size(1.dp))
                                }

                                if (item.isNewWord && !activeProfile.isChild && cardPhase == CardPhase.Answering && !usedHint && wrongAttemptCountOnCard == 0) {
                                    // The owned mark-known writer is a separate release gate.
                                    TextButton(onClick = {}, enabled = false) {
                                        Text(stringResource(R.string.game_already_know))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClozeSentenceDisplay(
    prompt: ClozePrompt,
    typedText: String,
    phase: CardPhase,
    fontScale: Float,
    baseFontSize: androidx.compose.ui.unit.TextUnit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val annotated = buildAnnotatedString {
        append(prompt.prefix)
        when (phase) {
            CardPhase.Answering -> {
                val blankDisplay = WordGameTypingAdmission.clozeEcho(typedText)
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = primaryColor,
                        textDecoration = TextDecoration.Underline,
                    ),
                ) {
                    append(blankDisplay)
                }
            }
            CardPhase.Revealed -> {
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = LocalExtendedColors.current.warning,
                        textDecoration = TextDecoration.Underline,
                    ),
                ) {
                    append(prompt.target)
                }
            }
            is CardPhase.Confirmed -> {
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = LocalExtendedColors.current.success,
                    ),
                ) {
                    append(phase.word)
                }
            }
        }
        append(prompt.suffix)
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.titleLarge.copy(
            fontSize = baseFontSize * fontScale,
            lineHeight = (baseFontSize * fontScale) * 1.35f,
        ),
    )
}

private fun buildDiffAnnotatedString(
    typed: String,
    correct: String,
    unavailable: String,
    warningColor: Color,
    matchColor: Color,
    missColor: Color,
): androidx.compose.ui.text.AnnotatedString {
    if (!WordGameTypingAdmission.fits(typed) || !WordGameTypingAdmission.fits(correct)) {
        return androidx.compose.ui.text.AnnotatedString(unavailable)
    }
    if (!WordGameTypingAdmission.shouldRenderDetailedDiff(typed, correct)) {
        return buildAnnotatedString {
            withStyle(SpanStyle(color = warningColor)) { append(typed) }
        }
    }
    val cells = WordGameEngine.diffCharacters(typed, correct)
    return buildAnnotatedString {
        for (cell in cells) {
            withStyle(SpanStyle(color = if (cell.isMatch) matchColor else missColor)) {
                append(cell.char)
            }
        }
    }
}

@Composable
private fun TagPill(text: String, fg: Color, bg: Color) {
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = fg)
    }
}

@Composable
private fun LangCodeBadge(code: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(code, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
internal fun SummaryStatTile(value: String, label: String, modifier: Modifier = Modifier) {
    ElevatedCard(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ConfidenceSelector(
    selected: UserDataRepository.Confidence?,
    onSelect: (UserDataRepository.Confidence) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.loc_learning_confidence),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AdaptiveChipRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            listOf(
                UserDataRepository.Confidence.GUESSED to R.string.grammar_conf_guessed,
                UserDataRepository.Confidence.UNSURE to R.string.grammar_conf_unsure,
                UserDataRepository.Confidence.CERTAIN to R.string.grammar_conf_certain,
            ).forEach { (conf, labelRes) ->
                FilterChip(
                    selected = selected == conf,
                    onClick = { onSelect(conf) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
    }
}
