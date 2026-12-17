package com.shohlabs.langlearn.ui.study

import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.ads.AdsManager
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.ProgressiveHintTier
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.insertAtCaret
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import org.json.JSONObject
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.AnswerCheckResult
import com.shohlabs.langlearn.domain.model.ChallengeKind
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
import com.shohlabs.langlearn.ui.share.ShareCardButton
import com.shohlabs.langlearn.ui.share.ShareCardsContent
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

private sealed interface CardPhase {
    data object Answering : CardPhase
    data object Revealed : CardPhase
    data class Confirmed(val word: String, val xp: Int, val wasSpellingPractice: Boolean) : CardPhase

    val isFinished: Boolean get() = this is Confirmed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordGameScreen(
    source: GameDeckSource,
    roundSize: Int? = null,
    isStarterRound: Boolean = false,
    priorityCardIds: List<Long> = emptyList(),
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    wordImages: WordImageCatalog = WordImageCatalog.Empty,
    onBack: () -> Unit,
) {
    val mode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val speechRate by settings.speechRate.collectAsStateWithLifecycle(initialValue = 1.0f)
    val fontScale by settings.fontScale.collectAsStateWithLifecycle(initialValue = FontScaleSetting.MEDIUM)
    val dailyGoal by settings.dailyGoal.collectAsStateWithLifecycle(initialValue = 10)
    val placementLevel by settings.placementLevel.collectAsStateWithLifecycle(initialValue = null)
    val placementBaselineWords by settings.placementBaselineWords.collectAsStateWithLifecycle(initialValue = 0)
    val hasCompletedPlacement by settings.hasCompletedPlacement.collectAsStateWithLifecycle(initialValue = false)
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val aiMemoryEnabled by settings.aiMemoryEnabled.collectAsStateWithLifecycle(initialValue = true)
    val analyticsOptIn by settings.analyticsOptIn.collectAsStateWithLifecycle(initialValue = false)
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val dailyStats by userData.dailyStats.collectAsStateWithLifecycle(initialValue = emptyList())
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

    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        TextToSpeech(context) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }
    DisposableEffect(tts) {
        onDispose {
            tts.stop()
            tts.shutdown()
        }
    }

    var isLoading by remember { mutableStateOf(true) }
    var queue by remember { mutableStateOf<List<GameRoundItem>>(emptyList()) }
    var initialCount by remember { mutableIntStateOf(0) }
    var graduatedCount by remember { mutableIntStateOf(0) }
    var roundFinished by remember { mutableStateOf(false) }
    var roundVersion by remember { mutableIntStateOf(0) }
    var roundGeneration by remember { mutableIntStateOf(0) }

    var cardPresentedAtMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var typedField by remember { mutableStateOf(TextFieldValue("")) }
    var selectedChoice by remember { mutableStateOf<String?>(null) }
    var usedHint by remember { mutableStateOf(false) }
    var hintsUsedOnCard by remember { mutableIntStateOf(0) }
    var cardPhase by remember { mutableStateOf<CardPhase>(CardPhase.Answering) }
    var lastAttempt by remember { mutableStateOf("") }
    var lastAttemptWasNearMiss by remember { mutableStateOf(false) }
    var wrongAttemptCountOnCard by remember { mutableIntStateOf(0) }
    var positiveFeedback by remember { mutableStateOf(false) }
    var progressiveHintText by remember { mutableStateOf<String?>(null) }
    var progressiveHintTier by remember { mutableIntStateOf(0) }
    var appealSent by remember { mutableStateOf(false) }
    var consecutiveMisses by remember { mutableIntStateOf(0) }
    var mistakeExplanation by remember { mutableStateOf<String?>(null) }
    var mistakeAiLoading by remember { mutableStateOf(false) }
    var pendingMcGuessWindow by remember { mutableStateOf(false) }
    var showSentenceTranslation by remember { mutableStateOf(false) }
    val roundSessionId = remember { java.util.UUID.randomUUID().toString() }
    var selectedConfidence by remember(queue.firstOrNull()?.card?.entryId) {
        mutableStateOf<UserDataRepository.Confidence?>(null)
    }

    var comboCount by remember { mutableIntStateOf(0) }
    var sessionXp by remember { mutableIntStateOf(0) }
    var firstTryCorrectCount by remember { mutableIntStateOf(0) }
    var totalAttempts by remember { mutableIntStateOf(0) }
    var newlyLearnedInRound by remember { mutableIntStateOf(0) }
    var coinsEarnedInRound by remember { mutableIntStateOf(0) }
    val coinBalance by userData.coinBalance.collectAsStateWithLifecycle(initialValue = 0)
    val weeklyGoalDays by settings.weeklyGoalDays.collectAsStateWithLifecycle(initialValue = 3)

    fun skillForItem(item: GameRoundItem): LearningSkill = when {
        item.clozePrompt != null && item.challengeKind == ChallengeKind.TYPING -> LearningSkill.CONTEXT
        item.challengeKind == ChallengeKind.TYPING || item.challengeKind == ChallengeKind.WORD_BUILDER -> LearningSkill.PRODUCTION
        else -> LearningSkill.RECOGNITION
    }

    fun resetCardInputs() {
        typedField = TextFieldValue("")
        selectedChoice = null
        usedHint = false
        hintsUsedOnCard = 0
        cardPhase = CardPhase.Answering
        lastAttempt = ""
        lastAttemptWasNearMiss = false
        wrongAttemptCountOnCard = 0
        positiveFeedback = false
        progressiveHintText = null
        progressiveHintTier = 0
        appealSent = false
        mistakeExplanation = null
        mistakeAiLoading = false
        pendingMcGuessWindow = false
        showSentenceTranslation = false
        selectedConfidence = null
    }

    LaunchedEffect(source, mode, roundVersion, activeProfile.id, activeProfile.kind) {
        roundGeneration += 1
        isLoading = true
        roundFinished = false
        graduatedCount = 0
        comboCount = 0
        consecutiveMisses = 0
        sessionXp = 0
        firstTryCorrectCount = 0
        totalAttempts = 0
        newlyLearnedInRound = 0
        coinsEarnedInRound = 0
        resetCardInputs()

        val completedRoundsNow = userData.dailyStats.first().sumOf { it.roundsCompleted }
        val resolvedRoundSize = if (roundVersion == 0 && roundSize != null) {
            roundSize
        } else {
            WordGameEngine.recommendedRoundSize(
                completedRounds = completedRoundsNow,
                profileKind = activeProfile.kind,
            )
        }
        val preferStarter = (roundVersion == 0 && isStarterRound) || completedRoundsNow == 0

        val progressEntities = userData.flashcards.first()
        val progressMap = progressEntities.associate { it.entryId to it.toSnapshot() }
        val recurringMap = settings.recurringMistakes.first()
        val focusHeadwords = if (aiMemoryEnabled) {
            SettingsRepository.recurringFocusWords(recurringMap).map { it.lowercase() }.toSet()
        } else {
            emptySet()
        }
        val startOffset = if (hasCompletedPlacement) placementBaselineWords else 0
        val pool: List<WordCardCandidate> = if (priorityCardIds.isNotEmpty()) {
            dictionary.learningCandidates(forEntryIds = priorityCardIds, mode = mode)
        } else {
            when (source) {
                GameDeckSource.SmartMix, GameDeckSource.WeeklySprint -> {
                val studiedOrSkippedIds = progressEntities
                    .filter { it.isKnownSkipped || it.lastReviewedAt != null }
                    .map { it.entryId }
                    .toSet()
                val frontierPool = dictionary.learningCandidates(
                    topic = null,
                    mode = mode,
                    startOffset = startOffset,
                    excludingIds = studiedOrSkippedIds,
                    preferCloze = true,
                    limit = 100,
                )
                val activeIds = progressEntities
                    .filter { !it.isKnownSkipped && it.lastReviewedAt != null }
                    .map { it.entryId }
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
                val favIds = userData.favorites.first().map { it.entryId }
                dictionary.learningCandidates(forEntryIds = favIds, mode = mode, canonicalizeToTajik = true)
            }

                GameDeckSource.DueReviews, GameDeckSource.WeakWords -> {
                    val studiedIds = progressEntities
                        .filter { !it.isKnownSkipped }
                        .map { it.entryId }
                    dictionary.learningCandidates(forEntryIds = studiedIds, mode = mode)
                }
            }
        }
        val distractorPool = if (pool.size >= 8) {
            pool
        } else {
            val extra = dictionary.learningCandidates(topic = null, mode = mode, limit = 150)
            (pool + extra).distinctBy { it.entryId }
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
                    .ifEmpty { pool.take(resolvedRoundSize) }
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
        val rawItems = WordGameEngine.makeRoundItems(
            selected = selected,
            allPool = distractorPool,
            fallbackDistractors = fallback,
            progressById = progressMap,
            studyMode = mode,
        )
        val items = if (activeProfile.isChild) {
            rawItems.map { it.copy(challengeKind = ChallengeKind.MULTIPLE_CHOICE) }
        } else {
            rawItems
        }
        queue = items
        initialCount = items.size
        cardPresentedAtMs = System.currentTimeMillis()
        isLoading = false
    }

    fun speechTextFor(item: GameRoundItem): String =
        item.clozePrompt?.fullSentence?.takeIf { it.isNotBlank() } ?: item.buildTarget

    fun speakSentence(item: GameRoundItem) {
        val text = speechTextFor(item)
        if (!ttsReady || text.isBlank()) return
        val locale = if (mode.partner == Language.RUSSIAN) {
            Locale.forLanguageTag("ru")
        } else {
            Locale.US
        }
        tts.language = locale
        tts.setSpeechRate(speechRate)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "game_${item.card.entryId}")
    }

    fun finishRoundIfQueueEmpty(remaining: List<GameRoundItem>) {
        if (remaining.isEmpty()) {
            roundFinished = true
            if (!activeProfile.isChild) {
                AdsManager.recordFinishedRound()
            }
            scope.launch {
                sessionXp += 20
                userData.recordRoundCompleted(20)
                if (source == GameDeckSource.WeeklySprint) {
                    val week = com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine.weekForLocalDate(java.util.Date())
                    val exactCount = firstTryCorrectCount.coerceIn(0, initialCount)
                    val results = buildList {
                        repeat(exactCount) {
                            add(com.shohlabs.langlearn.domain.model.WeeklyWordResult(
                                com.shohlabs.langlearn.domain.model.WeeklyWordResult.Outcome.EXACT,
                                5_000L,
                            ))
                        }
                        repeat((initialCount - exactCount).coerceAtLeast(0)) {
                            add(com.shohlabs.langlearn.domain.model.WeeklyWordResult(
                                com.shohlabs.langlearn.domain.model.WeeklyWordResult.Outcome.WRONG,
                                5_000L,
                            ))
                        }
                    }
                    val weeklyScore = com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine.scoreWords(
                        results = results,
                        isKid = activeProfile.isChild,
                    )
                    val todayKey = WordGameEngine.dateKey(System.currentTimeMillis())
                    val streakDays = userData.dailyStats.first()
                        .filter { it.wordsReviewed > 0 }
                        .map { it.dateKey }
                        .distinct()
                        .size
                    userData.recordWeeklyAttempt(
                        weekKey = week.key,
                        score = weeklyScore.score,
                        accuracy = weeklyScore.accuracy,
                        streakDays = streakDays,
                        weeklyXp = sessionXp,
                    )
                    if (userData.claimWeeklyQuest(
                            weekKey = week.key,
                            quest = com.shohlabs.langlearn.domain.model.WeeklyQuest.SPRINT,
                        )
                    ) {
                        userData.addBonusXp(20)
                    }
                }
                val todayKey = WordGameEngine.dateKey(System.currentTimeMillis())
                val granted = userData.grantLearningCoins(
                    amount = 5,
                    kind = "earn_learning_round",
                    reason = "Completed practice round",
                    idempotencyKey = "round_${todayKey}_$roundSessionId",
                )
                if (granted) coinsEarnedInRound += 5
                val totalPrompts = settings.incrementReferralPromptCount(initialCount.coerceAtLeast(1))
                val inst = settings.getOrCreateInstallId()
                val refBy = settings.referredByCode.first()
                if (totalPrompts >= 5 && refBy.isNotBlank()) {
                    if (SupabaseSyncClient.activateQualifiedReferral(inst, refBy, totalPrompts)) {
                        userData.grantLearningCoins(30, "earn_referral", "Referral welcome bonus", "ref_welcome_$refBy")
                        coinsEarnedInRound += 30
                    }
                }
                userData.syncPendingCoinTransactions(inst)
                if (analyticsOptIn) {
                    SupabaseSyncClient.logAnonymousFunnelEvent(
                        installId = inst,
                        eventName = "round_completed",
                        props = JSONObject()
                            .put("platform", "android")
                            .put("cards", initialCount)
                            .put("first_try_correct", firstTryCorrectCount),
                    )
                }
            }
        } else {
            cardPresentedAtMs = System.currentTimeMillis()
        }
    }

    fun revealAnswer(item: GameRoundItem, alreadyCountedAttempt: Boolean = false) {
        if (cardPhase == CardPhase.Revealed) return
        if (!alreadyCountedAttempt) {
            totalAttempts += 1
            comboCount = 0
        }
        consecutiveMisses += 1
        cardPhase = CardPhase.Revealed
        positiveFeedback = false
        speakSentence(item)
        val elapsed = max(0L, System.currentTimeMillis() - cardPresentedAtMs)
        scope.launch {
            if (aiMemoryEnabled) {
                settings.recordMistakeWord(item.card.headword)
            }
            userData.recordErrorEvent(
                category = "vocab:${item.card.topic ?: item.card.pos?.code ?: "general"}",
                source = "word_game",
                itemId = item.card.entryId.toString(),
                sessionId = roundSessionId,
                expectedText = item.buildTarget,
                actualText = lastAttempt.ifBlank { selectedChoice.orEmpty() },
            )
            userData.recordGameReview(
                card = item.card,
                isCorrect = false,
                usedHintOrNearMiss = false,
                responseMs = elapsed,
                wasRetriedInRound = item.hadMistakeInRound,
                skill = skillForItem(item),
                assessment = selectedConfidence,
            )
        }
        if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE) {
            hideKeyboard()
        } else {
            typedField = TextFieldValue("")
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

    fun requeueAfterReveal() {
        if (queue.isEmpty()) return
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
        cardPresentedAtMs = System.currentTimeMillis()
    }

    fun completeImmediate(
        isCorrect: Boolean,
        usedHintOrNearMiss: Boolean,
        ratingOverride: FsrsRating? = null,
    ) {
        val current = queue.firstOrNull() ?: return
        val elapsed = max(0L, System.currentTimeMillis() - cardPresentedAtMs)
        totalAttempts += 1
        if (!current.hadMistakeInRound && isCorrect) firstTryCorrectCount += 1
        if (isCorrect) {
            comboCount += 1
            if (!usedHintOrNearMiss) consecutiveMisses = 0
            itemLoopCount@ run { }
        } else {
            comboCount = 0
        }

        val mutable = queue.toMutableList()
        var item = mutable.removeAt(0)
        if (isCorrect) {
            if (ratingOverride == FsrsRating.HARD) {
                item = item.copy(
                    hadMistakeInRound = true,
                    requiredCorrectInRound = max(2, item.requiredCorrectInRound),
                )
            } else {
                item = item.copy(correctInRound = item.correctInRound + 1)
            }
        }
        if (item.correctInRound < item.requiredCorrectInRound) {
            val insertAt = WordGameEngine.reinsertIndex(mutable.size)
            mutable.add(insertAt, item)
        } else {
            graduatedCount += 1
        }
        queue = mutable
        resetCardInputs()
        scope.launch {
            val (xp, newly) = userData.recordGameReview(
                card = item.card,
                isCorrect = isCorrect,
                usedHintOrNearMiss = usedHintOrNearMiss,
                responseMs = elapsed,
                wasRetriedInRound = item.hadMistakeInRound,
                skill = skillForItem(item),
                explicitRatingOverride = ratingOverride,
                assessment = selectedConfidence,
            )
            sessionXp += xp
            if (newly) newlyLearnedInRound += 1
        }
        finishRoundIfQueueEmpty(mutable)
    }

    fun submitText(input: String, item: GameRoundItem) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        when (WordGameEngine.checkTypedAnswer(trimmed, item.buildTarget, item.acceptedAnswers)) {
            AnswerCheckResult.Exact -> {
                hideKeyboard()
                val elapsed = max(0L, System.currentTimeMillis() - cardPresentedAtMs)
                val usedAssistance = usedHint || wrongAttemptCountOnCard > 0
                totalAttempts += 1
                if (!item.hadMistakeInRound && wrongAttemptCountOnCard == 0) {
                    firstTryCorrectCount += 1
                }
                if (!usedAssistance && !item.hadMistakeInRound) {
                    consecutiveMisses = 0
                }
                comboCount += 1
                lastAttempt = ""
                lastAttemptWasNearMiss = false
                cardPhase = CardPhase.Confirmed(word = trimmed, xp = 0, wasSpellingPractice = false)
                speakSentence(item)
                val gen = roundGeneration
                val expectedId = item.card.entryId
                scope.launch {
                    val (xp, newly) = userData.recordGameReview(
                        card = item.card,
                        isCorrect = true,
                        usedHintOrNearMiss = usedAssistance,
                        responseMs = elapsed,
                        wasRetriedInRound = item.hadMistakeInRound,
                        skill = skillForItem(item),
                        assessment = selectedConfidence,
                    )
                    sessionXp += xp
                    if (newly) newlyLearnedInRound += 1
                    val currentPhase = cardPhase
                    if (roundGeneration == gen &&
                        queue.firstOrNull()?.card?.entryId == expectedId &&
                        currentPhase is CardPhase.Confirmed &&
                        !currentPhase.wasSpellingPractice
                    ) {
                        cardPhase = currentPhase.copy(xp = xp)
                    }
                }
                scope.launch {
                    delay(1000L)
                    if (roundGeneration != gen ||
                        queue.firstOrNull()?.card?.entryId != expectedId ||
                        !cardPhase.isFinished
                    ) {
                        return@launch
                    }
                    advanceAfterConfirmed(wasSpellingPractice = false)
                }
            }

            is AnswerCheckResult.TajikLetterNearMiss -> {
                lastAttempt = trimmed
                lastAttemptWasNearMiss = true
                wrongAttemptCountOnCard += 1
                usedHint = true
            }

            AnswerCheckResult.Wrong -> {
                lastAttempt = trimmed
                lastAttemptWasNearMiss = false
                wrongAttemptCountOnCard += 1
                totalAttempts += 1
                comboCount = 0
                if (wrongAttemptCountOnCard >= 2) {
                    revealAnswer(item, alreadyCountedAttempt = true)
                }
            }
        }
    }

    fun submitRevealedSpelling(input: String, item: GameRoundItem) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        if (WordGameEngine.checkTypedAnswer(trimmed, item.buildTarget, item.acceptedAnswers) == AnswerCheckResult.Exact) {
            hideKeyboard()
            lastAttempt = ""
            lastAttemptWasNearMiss = false
            cardPhase = CardPhase.Confirmed(word = item.buildTarget, xp = 0, wasSpellingPractice = true)
            speakSentence(item)
            val gen = roundGeneration
            val expectedId = item.card.entryId
            scope.launch {
                delay(1000L)
                if (roundGeneration != gen ||
                    queue.firstOrNull()?.card?.entryId != expectedId ||
                    !cardPhase.isFinished
                ) {
                    return@launch
                }
                advanceAfterConfirmed(wasSpellingPractice = true)
            }
        } else {
            lastAttempt = trimmed
        }
    }

    fun markAlreadyKnown(item: GameRoundItem) {
        scope.launch { userData.markWordKnown(item.card) }
        if (queue.isNotEmpty()) {
            val mutable = queue.toMutableList()
            mutable.removeAt(0)
            graduatedCount += 1
            queue = mutable
            resetCardInputs()
            finishRoundIfQueueEmpty(mutable)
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
                title = { StudyLanguageTitle(title, settings) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (!roundFinished && initialCount > 0) {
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
            isLoading -> {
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
                val completedRoundsNow = remember(dailyStats) { dailyStats.sumOf { it.roundsCompleted } }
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
                    val weeklyHabit = remember(dailyStats, weeklyGoalDays) {
                        ZeroWillpowerEngine.computeWeeklyHabit(dailyStats.map { it.toSnapshot() }, weeklyGoalDays)
                    }
                    Text(
                        stringResource(R.string.weekly_goal_days, weeklyHabit.completedDaysThisWeek, weeklyHabit.goalDays) +
                            if (coinsEarnedInRound > 0) " · +$coinsEarnedInRound coins" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = LocalExtendedColors.current.success,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SummaryStatTile("+$sessionXp", "XP", Modifier.weight(1f))
                        SummaryStatTile("$accuracy%", stringResource(R.string.game_accuracy), Modifier.weight(1f))
                        SummaryStatTile(stringResource(R.string.days_short, summary.currentStreakDays), stringResource(R.string.game_streak), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                "${summary.cefrLevel.code} · ${"%.1f".format(Locale.US, summary.textRecognitionPercent)}%",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (summary.todayReviewed >= dailyGoal) {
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
                        onClick = { roundVersion += 1 },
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
                    ShareCardButton(content = { ctx ->
                        ShareCardsContent.round(
                            ctx,
                            xp = sessionXp,
                            accuracy = accuracy,
                            newWords = graduatedCount,
                            streakDays = summary.currentStreakDays,
                            cefr = summary.cefrLevel.code,
                        )
                    })
                    Spacer(Modifier.height(8.dp))
                    val activity = LocalActivity.current
                    OutlinedButton(
                        onClick = {
                            if (activeProfile.isChild) {
                                onBack()
                            } else {
                                AdsManager.showInterstitialIfDue(activity) { onBack() }
                            }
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
                LaunchedEffect(item.card.entryId, cardPhase) {
                    if (item.challengeKind != ChallengeKind.MULTIPLE_CHOICE && !cardPhase.isFinished) {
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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { (graduatedCount.toFloat() / max(1, initialCount).toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(R.string.game_learned_progress, graduatedCount, initialCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    "Tricky stretch — want a gentler step?",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (item.challengeKind != ChallengeKind.MULTIPLE_CHOICE) {
                                        TextButton(
                                            onClick = {
                                                val mutable = queue.toMutableList()
                                                if (mutable.isNotEmpty()) {
                                                    mutable[0] = mutable[0].copy(challengeKind = ChallengeKind.MULTIPLE_CHOICE)
                                                    queue = mutable
                                                }
                                                consecutiveMisses = 0
                                            },
                                        ) { Text("Switch to Multiple Choice") }
                                    }
                                    TextButton(
                                        onClick = {
                                            consecutiveMisses = 0
                                            roundFinished = true
                                        },
                                    ) { Text("End round & save") }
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
                                    val badgeBg = when {
                                        item.hadMistakeInRound -> Color(0xFFFF6D00).copy(alpha = 0.14f)
                                        item.isNewWord -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else -> Color(0xFF2E7D32).copy(alpha = 0.14f)
                                    }
                                    val badgeFg = when {
                                        item.hadMistakeInRound -> Color(0xFFE65100)
                                        item.isNewWord -> MaterialTheme.colorScheme.primary
                                        else -> Color(0xFF2E7D32)
                                    }
                                    TagPill(badgeText, badgeFg, badgeBg)

                                    if (item.isCollocation) {
                                        TagPill(
                                            stringResource(R.string.game_tag_collocation),
                                            Color(0xFF7B1FA2),
                                            Color(0xFF7B1FA2).copy(alpha = 0.12f),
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

                                if (ttsReady && (cardPhase == CardPhase.Revealed || cardPhase.isFinished) && speechTextFor(item).isNotBlank()) {
                                    IconButton(
                                        onClick = { speakSentence(item) },
                                        modifier = Modifier.size(34.dp),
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
                                    typedText = typedField.text,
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
                                    val baseBadgeColor = when (mode.base) {
                                        Language.UZBEK -> Color(0xFFB45309)
                                        Language.RUSSIAN -> Color(0xFF2459C7)
                                        Language.ENGLISH -> Color(0xFF1D4ED8)
                                        Language.TAJIK -> Color(0xFF087653)
                                    }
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
                                                LangCodeBadge("RU", Color(0xFF2459C7))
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
                                                onClick = { showSentenceTranslation = true },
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.game_correct),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF2E7D32),
                            )
                            if (pendingMcGuessWindow && !activeProfile.isChild) {
                                TextButton(
                                    onClick = {
                                        pendingMcGuessWindow = false
                                        positiveFeedback = false
                                        consecutiveMisses = 0
                                        Toast.makeText(
                                            context,
                                            "Noted — we'll revisit this word once more.",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        completeImmediate(
                                            isCorrect = true,
                                            usedHintOrNearMiss = true,
                                            ratingOverride = FsrsRating.HARD,
                                        )
                                    },
                                ) { Text("I guessed") }
                            }
                        }
                    }

                    if (cardPhase == CardPhase.Answering) {
                        ConfidenceSelector(
                            selected = selectedConfidence,
                            onSelect = { selectedConfidence = it },
                        )
                    }

                    if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item.choices.forEach { choice ->
                                val isPicked = selectedChoice == choice
                                val isRight = choice.equals(item.targetAnswer, ignoreCase = true)
                                val bgColor = when {
                                    cardPhase == CardPhase.Revealed && isRight -> Color(0xFF2E7D32).copy(alpha = 0.22f)
                                    selectedChoice == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    isRight -> Color(0xFF2E7D32).copy(alpha = 0.22f)
                                    isPicked -> MaterialTheme.colorScheme.error.copy(alpha = 0.22f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                }
                                Surface(
                                    color = bgColor,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = selectedChoice == null && cardPhase != CardPhase.Revealed) {
                                            selectedChoice = choice
                                            if (isRight) {
                                                positiveFeedback = true
                                                speakSentence(item)
                                                val gen = roundGeneration
                                                val expectedId = item.card.entryId
                                                val allowGuessWindow = !activeProfile.isChild
                                                if (allowGuessWindow) pendingMcGuessWindow = true
                                                scope.launch {
                                                    delay(if (allowGuessWindow) 850L else 300L)
                                                    if (roundGeneration != gen ||
                                                        queue.firstOrNull()?.card?.entryId != expectedId ||
                                                        (allowGuessWindow && !pendingMcGuessWindow)
                                                    ) {
                                                        return@launch
                                                    }
                                                    pendingMcGuessWindow = false
                                                    completeImmediate(isCorrect = true, usedHintOrNearMiss = false)
                                                }
                                            } else {
                                                revealAnswer(item)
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
                                    mistakeExplanation = WordGameEngine.diagnoseMistake(
                                        attempt = selectedChoice.orEmpty(),
                                        target = item.buildTarget,
                                        headword = item.card.headword,
                                        preview = item.card.preview,
                                        posLabel = item.card.pos?.label,
                                        hintTag = item.clozePrompt?.hintTag,
                                        example = item.clozePrompt?.fullSentence ?: item.card.examplePartner,
                                    )
                                },
                            ) { Text("Why was this wrong?") }
                            if (mistakeExplanation != null) {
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
                                            mistakeExplanation!!,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        TextButton(
                                            enabled = !mistakeAiLoading,
                                            onClick = {
                                                mistakeAiLoading = true
                                                scope.launch {
                                                    val resp = SupabaseSyncClient.askAiAssistant(
                                                        action = "explain_mistake",
                                                        headword = item.card.headword,
                                                        targetLang = mode.partner.code,
                                                        baseLang = appLanguage,
                                                        pos = item.card.pos?.label,
                                                        translations = listOf(item.card.preview),
                                                        example = item.clozePrompt?.fullSentence ?: item.card.examplePartner,
                                                        learnerLevel = placementLevel?.code ?: "A2",
                                                        learnerGoal = "everyday",
                                                        userInput = selectedChoice.orEmpty(),
                                                        compareWith = item.buildTarget,
                                                    )
                                                    mistakeExplanation = resp.text
                                                    mistakeAiLoading = false
                                                }
                                            },
                                        ) {
                                            Text(if (mistakeAiLoading) "Checking..." else "Ask AI for deeper contrast")
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = ::requeueAfterReveal,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.game_got_it)) }
                        } else {
                            OutlinedButton(
                                onClick = { revealAnswer(item) },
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
                                color = Color(0xFF2E7D32).copy(alpha = 0.12f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { advanceAfterConfirmed(confirmed.wasSpellingPractice) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF2E7D32))
                                    Text(
                                        text = when {
                                            confirmed.wasSpellingPractice -> stringResource(R.string.game_spelling_practiced)
                                            confirmed.xp > 0 -> "${stringResource(R.string.game_correct)} +${confirmed.xp} XP"
                                            else -> stringResource(R.string.game_correct)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF2E7D32),
                                    )
                                }
                            }
                        } else {
                            val hasInput = typedField.text.isNotBlank()
                            if (cardPhase == CardPhase.Revealed) {
                                Surface(
                                    color = Color(0xFFFF6D00).copy(alpha = 0.12f),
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
                                            color = Color(0xFFE65100),
                                        )
                                        if (lastAttempt.isNotEmpty()) {
                                            Text(
                                                text = buildDiffAnnotatedString(lastAttempt, item.buildTarget),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            } else if (lastAttempt.isNotEmpty()) {
                                Surface(
                                    color = Color(0xFFFF6D00).copy(alpha = 0.10f),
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
                                            color = Color(0xFFE65100),
                                        )
                                        Text(
                                            text = buildDiffAnnotatedString(lastAttempt, item.buildTarget),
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
                            if (cardPhase == CardPhase.Answering) {
                                ConfidenceSelector(
                                    selected = selectedConfidence,
                                    onSelect = { selectedConfidence = it },
                                )
                            }
                            OutlinedTextField(
                                value = typedField,
                                onValueChange = { typedField = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(answerFocusRequester)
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
                                        if (hasInput) {
                                            if (cardPhase == CardPhase.Revealed) {
                                                submitRevealedSpelling(typedField.text, item)
                                            } else {
                                                submitText(typedField.text, item)
                                            }
                                        }
                                    },
                                ),
                            )

                            SpecialCharKeyboardBar(
                                targetLanguage = mode.partner,
                                onInsert = { tok -> typedField = typedField.insertAtCaret(tok) },
                            )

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
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        enabled = progressiveHintTier < 1,
                                        onClick = {
                                            usedHint = true
                                            if (progressiveHintTier < 1) hintsUsedOnCard++
                                            progressiveHintTier = 1
                                            progressiveHintText = ZeroWillpowerEngine.buildProgressiveHint(
                                                tier = ProgressiveHintTier.CATEGORY,
                                                posLabel = item.card.pos?.label,
                                                topic = item.card.topic,
                                                contextSentence = item.clozePrompt?.let { "${it.prefix}___${it.suffix}" },
                                                targetAnswer = item.buildTarget,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    ) { Text(if (progressiveHintTier >= 1) "Unlocked" else stringResource(R.string.hint_tier_1), style = MaterialTheme.typography.labelSmall, maxLines = 1) }

                                    OutlinedButton(
                                        enabled = progressiveHintTier >= 2 || coinBalance >= 5,
                                        onClick = {
                                            scope.launch {
                                                val hintCost = com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.cachedConfig.hintCostCoins.coerceAtLeast(0)
                                                if (progressiveHintTier >= 2 || userData.spendCoins(hintCost, "spend_hint_2", "Context hint")) {
                                                    usedHint = true
                                                    if (progressiveHintTier < 2) hintsUsedOnCard++
                                                    progressiveHintTier = maxOf(progressiveHintTier, 2)
                                                    progressiveHintText = ZeroWillpowerEngine.buildProgressiveHint(
                                                        tier = ProgressiveHintTier.COLLOCATION,
                                                        posLabel = item.card.pos?.label,
                                                        topic = item.card.topic,
                                                        contextSentence = item.clozePrompt?.let { "${it.prefix}___${it.suffix}" },
                                                        targetAnswer = item.buildTarget,
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    ) { Text(if (progressiveHintTier >= 2) "Unlocked" else stringResource(R.string.hint_tier_2), style = MaterialTheme.typography.labelSmall, maxLines = 1) }

                                    OutlinedButton(
                                        enabled = progressiveHintTier >= 3 || coinBalance >= 5,
                                        onClick = {
                                            scope.launch {
                                                val hintCost = com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.cachedConfig.hintCostCoins.coerceAtLeast(0)
                                                if (progressiveHintTier >= 3 || userData.spendCoins(hintCost, "spend_hint_3", "Letter hint")) {
                                                    usedHint = true
                                                    if (progressiveHintTier < 3) hintsUsedOnCard++
                                                    progressiveHintTier = maxOf(progressiveHintTier, 3)
                                                    progressiveHintText = ZeroWillpowerEngine.buildProgressiveHint(
                                                        tier = ProgressiveHintTier.FORM,
                                                        posLabel = item.card.pos?.label,
                                                        topic = item.card.topic,
                                                        contextSentence = item.clozePrompt?.let { "${it.prefix}___${it.suffix}" },
                                                        targetAnswer = item.buildTarget,
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    ) { Text(if (progressiveHintTier >= 3) "Unlocked" else stringResource(R.string.hint_tier_3), style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                                }
                            }

                            if (cardPhase == CardPhase.Revealed) {
                                TextButton(
                                    onClick = {
                                        mistakeExplanation = WordGameEngine.diagnoseMistake(
                                            attempt = lastAttempt,
                                            target = item.buildTarget,
                                            headword = item.card.headword,
                                            preview = item.card.preview,
                                            posLabel = item.card.pos?.label,
                                            hintTag = item.clozePrompt?.hintTag,
                                            example = item.clozePrompt?.fullSentence ?: item.card.examplePartner,
                                        )
                                    },
                                ) { Text("Why was this wrong?") }
                                if (mistakeExplanation != null) {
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
                                                mistakeExplanation!!,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            TextButton(
                                                enabled = !mistakeAiLoading,
                                                onClick = {
                                                    mistakeAiLoading = true
                                                    scope.launch {
                                                        val resp = SupabaseSyncClient.askAiAssistant(
                                                            action = "explain_mistake",
                                                            headword = item.card.headword,
                                                            targetLang = mode.partner.code,
                                                            baseLang = appLanguage,
                                                            pos = item.card.pos?.label,
                                                            translations = listOf(item.card.preview),
                                                            example = item.clozePrompt?.fullSentence ?: item.card.examplePartner,
                                                            learnerLevel = placementLevel?.code ?: "A2",
                                                            learnerGoal = "everyday",
                                                            userInput = lastAttempt,
                                                            compareWith = item.buildTarget,
                                                        )
                                                        mistakeExplanation = resp.text
                                                        mistakeAiLoading = false
                                                    }
                                                },
                                            ) {
                                                Text(if (mistakeAiLoading) "Checking..." else "Ask AI for deeper contrast")
                                            }
                                        }
                                    }
                                }
                            }

                            if (lastAttempt.isNotBlank() && cardPhase != CardPhase.Answering && !appealSent) {
                                TextButton(
                                    onClick = {
                                        appealSent = true
                                        val appealedInput = lastAttempt
                                        scope.launch {
                                            val inst = settings.getOrCreateInstallId()
                                            SupabaseSyncClient.submitContentFeedback(
                                                installId = inst,
                                                entryId = item.card.entryId,
                                                headword = item.card.headword,
                                                feedbackType = "answer_appeal",
                                                payloadJson = JSONObject()
                                                    .put("typed", appealedInput)
                                                    .put("expected", item.buildTarget),
                                            )
                                            userData.recordAppealCorrection(
                                                card = item.card,
                                                skill = skillForItem(item),
                                            )
                                        }
                                        Toast.makeText(context, context.getString(R.string.practice_appeal_sent), Toast.LENGTH_SHORT).show()
                                    },
                                ) { Text(stringResource(R.string.practice_i_was_right)) }
                            }

                            val canHint = cardPhase == CardPhase.Answering && WordGameEngine.canUseHint(
                                currentInput = typedField.text,
                                target = item.buildTarget,
                                hintsUsed = hintsUsedOnCard,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (canHint) {
                                            usedHint = true
                                            val nextHint = WordGameEngine.nextHintText(
                                                currentInput = typedField.text,
                                                target = item.buildTarget,
                                                hintsUsed = hintsUsedOnCard,
                                            )
                                            hintsUsedOnCard += 1
                                            typedField = TextFieldValue(nextHint, TextRange(nextHint.length))
                                        }
                                    },
                                    enabled = canHint,
                                ) {
                                    Icon(Icons.Filled.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.game_hint))
                                }
                                if (cardPhase == CardPhase.Answering && !hasInput) {
                                    Button(
                                        onClick = { revealAnswer(item) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.game_learn_word))
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            if (cardPhase == CardPhase.Revealed) {
                                                submitRevealedSpelling(typedField.text, item)
                                            } else {
                                                submitText(typedField.text, item)
                                            }
                                        },
                                        enabled = hasInput,
                                        modifier = Modifier.weight(1f),
                                    ) { Text(stringResource(R.string.game_check)) }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (cardPhase == CardPhase.Revealed) {
                                    TextButton(onClick = ::requeueAfterReveal) {
                                        Text(stringResource(R.string.game_skip_practice_later))
                                    }
                                } else if (hasInput) {
                                    TextButton(onClick = { revealAnswer(item) }) {
                                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.game_show_answer))
                                    }
                                } else {
                                    Spacer(Modifier.size(1.dp))
                                }

                                if (item.isNewWord && !activeProfile.isChild && cardPhase == CardPhase.Answering && !usedHint && wrongAttemptCountOnCard == 0) {
                                    TextButton(onClick = { markAlreadyKnown(item) }) {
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
                val blankDisplay = typedText.ifEmpty { "_____" }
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
                        color = Color(0xFFE65100),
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
                        color = Color(0xFF2E7D32),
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

private fun buildDiffAnnotatedString(typed: String, correct: String): androidx.compose.ui.text.AnnotatedString {
    val cells = WordGameEngine.diffCharacters(typed, correct)
    return buildAnnotatedString {
        for (cell in cells) {
            withStyle(SpanStyle(color = if (cell.isMatch) Color(0xFF2E7D32) else Color(0xFFC62828))) {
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
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            text = "How confident are you?",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AdaptiveChipRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            listOf(
                UserDataRepository.Confidence.GUESSED to "Guessed",
                UserDataRepository.Confidence.UNSURE to "Unsure",
                UserDataRepository.Confidence.CERTAIN to "Certain",
            ).forEach { (conf, label) ->
                FilterChip(
                    selected = selected == conf,
                    onClick = { onSelect(conf) },
                    label = { Text(label) },
                )
            }
        }
    }
}
