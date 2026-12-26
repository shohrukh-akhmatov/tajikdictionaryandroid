package com.shohlabs.langlearn.ui.duels

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.AppLinks
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.BotDifficulty
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.DuelValidationResult
import com.shohlabs.langlearn.domain.model.DuelWordEngine
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.OfflinePracticeBotEngine
import com.shohlabs.langlearn.domain.model.PeerVerifyResult
import com.shohlabs.langlearn.domain.model.adjudicateLocalPlayerDeadline
import com.shohlabs.langlearn.domain.model.ChessDuelClock
import com.shohlabs.langlearn.domain.model.ChessDuelSide
import com.shohlabs.langlearn.domain.model.chessBankMs
import com.shohlabs.langlearn.domain.model.acceptChessMove
import com.shohlabs.langlearn.domain.model.chessVisitAdmits
import com.shohlabs.langlearn.domain.model.hasSpecificDuelTopic
import com.shohlabs.langlearn.domain.model.localPracticePlayerDeadline
import com.shohlabs.langlearn.domain.model.localPracticeTurnDurationMs
import com.shohlabs.langlearn.domain.model.localBotMissOutcome
import com.shohlabs.langlearn.domain.model.validatePlannedPracticeBotReply
import com.shohlabs.langlearn.domain.model.canApplyLocalBotReply
import com.shohlabs.langlearn.domain.model.duelTurnSeconds
import com.shohlabs.langlearn.domain.model.duelMinimumAfterSequence
import com.shohlabs.langlearn.domain.model.duelMinimumForAcceptedEvent
import com.shohlabs.langlearn.domain.model.stripSingleTrailingAsciiSpace
import com.shohlabs.langlearn.ui.study.WordGameTypingAdmission
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.share.Preview
import com.shohlabs.langlearn.ui.share.rememberShareCardGate
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.UUID

data class BoardChainMove(
    val turnSeq: Int,
    val isMine: Boolean,
    val playerLabel: String,
    val displayWord: String,
    val normWord: String,
    val startLetter: String,
    val nextLetter: String,
    val lemmaEntryId: Long?,
    val peerVerified: Boolean = true,
)

// Local presentation evidence only: it cannot prove backend authority or
// authorize an online move. Never trust a sequence number without its exact row.
internal data class DuelObservedHistoryScope(
    val matchId: String,
    val actorId: String,
    val player1Id: String,
    val player2Id: String?,
    val language: String,
    val matchFormat: String,
    val timerPolicy: String,
    val topicFilter: String,
)

internal class DuelObservedHistory {
    private var current: DuelObservedHistoryScope? = null
    private val observed = mutableMapOf<Int, SupabaseSyncClient.RemoteDuelMove>()
    private val retiredMatchIds = mutableSetOf<String>()

    fun reset() {
        current = null
        observed.clear()
        retiredMatchIds.clear()
    }

    fun admits(scope: DuelObservedHistoryScope, turnSeq: Int, moves: List<SupabaseSyncClient.RemoteDuelMove>): Boolean {
        if (scope.matchId.isBlank() || scope.matchId in retiredMatchIds) return false
        val previousScope = current
        val replacing = previousScope != null && previousScope.matchId != scope.matchId
        val p2 = scope.player2Id
        if (scope.player1Id.isBlank() || p2.isNullOrBlank() || scope.player1Id == p2 ||
            (scope.actorId != scope.player1Id && scope.actorId != p2) ||
            (!replacing && previousScope != null && previousScope != scope) || turnSeq < 0 ||
            moves.size != turnSeq || (!replacing && turnSeq < observed.size)
        ) return false
        val observedRowIds = mutableSetOf<String>()
        for ((index, move) in moves.withIndex()) {
            if (!move.accepted || move.id.isBlank() || !observedRowIds.add(move.id) || move.turnSeq != index + 1 ||
                (move.playerId != scope.player1Id && move.playerId != p2)
            ) return false
            val previous = if (replacing) null else observed[move.turnSeq]
            if (previous != null && previous != move) return false
        }
        // Only a complete coherent new match replaces the current evidence.
        // A delayed snapshot of a retired match cannot reopen its observations.
        if (replacing && previousScope != null) {
            retiredMatchIds.add(previousScope.matchId)
            observed.clear()
        }
        current = scope
        for (move in moves) observed.getOrPut(move.turnSeq) { move }
        return true
    }
}

/** Bound a local typed word before trimming, normalization or dictionary validation. */
internal object LocalDuelInputAdmission {
    fun fits(raw: String): Boolean = WordGameTypingAdmission.fits(raw)

    fun canSubmit(raw: String): Boolean = fits(raw) && raw.isNotBlank()

    fun submittedWord(raw: String, language: String): String? {
        if (!fits(raw)) return null
        val input = if (language == "en") stripSingleTrailingAsciiSpace(raw) else raw.trim()
        return input.takeIf { it.isNotEmpty() }
    }
}

/** Exact chain contents, not just count; rematches may replace one opener with another. */
internal fun duelCurrentLemmaIds(ids: List<Long?>): Set<Long> = ids.filterNotNull().toSet()

internal data class DuelGlossRequest(
    val dictionary: Any,
    val mode: DictionaryMode,
    val online: Boolean,
    val localRound: Int,
    val matchId: String?,
    val visibleIds: List<Long>,
) {
    /** A completed local read belongs only to the still-rendered exact direction and chain. */
    fun admits(current: DuelGlossRequest, id: Long): Boolean =
        dictionary === current.dictionary && mode == current.mode && online == current.online &&
            localRound == current.localRound && matchId == current.matchId &&
            visibleIds == current.visibleIds && id > 0L && id in visibleIds
}

data class DuelLaunchConfig(
    val isOnline: Boolean,
    val language: String,
    val matchFormat: String,
    val timerPolicy: String,
    val topicFilter: String = "",
    val botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
    val initialMatch: SupabaseSyncClient.RemoteDuelMatch? = null,
    val friendInviteCode: String = "",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DuelMatchScreen(
    config: DuelLaunchConfig,
    engine: DuelWordEngine,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenEntry: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onlineEvents: PublicDuelMatchEventAdapter? = null,
    originalOnlineLaunch: PublicDuelOriginalLaunch? = null,
    originalOnlineLaunchCurrent: (PublicDuelOriginalLaunch) -> Boolean = { false },
) {
    // Until a verified current participation provider is mounted, online launches
    // use the existing read-only admission path, never a synthetic active match.
    if (config.isOnline) {
        PublicDuelMatchObservationScreen(
            config, onlineEvents, originalOnlineLaunch, originalOnlineLaunchCurrent,
            userData, settings, onBack, modifier,
        )
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)

    val bot = remember(engine) { OfflinePracticeBotEngine(engine) }
    val chainMoves = remember { mutableStateListOf<BoardChainMove>() }
    val listState = rememberLazyListState()

    var myInstallId by remember { mutableStateOf("") }
    var mySecret by remember { mutableStateOf("") }
    var activeMatch by remember { mutableStateOf(config.initialMatch) }
    var requiredLetter by remember { mutableStateOf(config.initialMatch?.requiredLetter ?: "a") }
    var minWordLength by remember { mutableIntStateOf(config.initialMatch?.minWordLength ?: 2) }
    var turnSeq by remember { mutableIntStateOf(config.initialMatch?.turnSeq ?: 0) }
    var isMyTurn by remember { mutableStateOf(false) }
    var isBotThinking by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var myLives by remember { mutableIntStateOf(3) }
    var oppLives by remember { mutableIntStateOf(3) }

    var typedWord by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var showGlosses by remember { mutableStateOf(true) }
    var showUsedWordsSheet by remember { mutableStateOf(false) }
    var showPostMatchSheet by remember { mutableStateOf(false) }
    val shareGate = rememberShareCardGate()
    var matchEndedReason by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    var matchWon by remember { mutableStateOf<Boolean?>(null) }
    var disputeBanner by remember { mutableStateOf<String?>(null) }
    var peerReaction by remember { mutableStateOf<String?>(null) }
    var botTurnDeadlineMs by remember { mutableLongStateOf(0L) }
    var chessClock by remember { mutableStateOf<ChessDuelClock?>(null) }
    var chessNow by remember { mutableLongStateOf(0L) }
    var chessBotVisit by remember { mutableStateOf<Any?>(null) }
    var botTask by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var botRestartNonce by remember { mutableIntStateOf(0) }

    val duelLanguage = activeMatch?.language ?: config.language
    val matchFormat = activeMatch?.matchFormat ?: config.matchFormat
    val timerPolicy = activeMatch?.timerPolicy ?: config.timerPolicy
    val usesChessClock = chessBankMs(timerPolicy) != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val observedChessFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val roundChessFrame = remember(config, botRestartNonce) { observedChessFrame }
    var chessVisit by remember(lifecycle, config) { mutableStateOf<Any?>(null) }
    DisposableEffect(lifecycle, config, usesChessClock) {
        fun resume() {
            if (usesChessClock && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && chessVisit == null) {
                chessVisit = Any()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resume()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    chessVisit = null
                    if (usesChessClock) botTask?.cancel()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        resume()
        onDispose { lifecycle.removeObserver(observer); chessVisit = null; if (usesChessClock) botTask?.cancel() }
    }
    val renderedChessVisit = chessVisit
    fun chessVisitCurrent(expected: Any?): Boolean = chessVisitAdmits(expected, chessVisit,
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        settings.practicePresentation.value === roundChessFrame)
    val topicFilter = activeMatch?.topicFilter ?: config.topicFilter
    val needsTopicOpener = !config.isOnline && hasSpecificDuelTopic(topicFilter)
    var topicOpenerFound by remember(config.isOnline, duelLanguage, topicFilter, botRestartNonce) {
        mutableStateOf<Boolean?>(null)
    }
    val localOpeningReady = config.isOnline || topicOpenerFound == true
    val targetLanguageObj = if (duelLanguage == "ru") Language.RUSSIAN else Language.ENGLISH
    val glossMode = remember(duelLanguage, studyMode) {
        val target = targetLanguageObj
        val base = studyMode.base
        if (base == target) {
            // Same language as the duel target: fall back to a pairing that still yields a gloss.
            if (target == Language.RUSSIAN) DictionaryMode.RU_EN else DictionaryMode.TJ_EN
        } else {
            DictionaryMode.entries.firstOrNull { it.base == base && it.partner == target }
                ?: when (target) {
                    Language.RUSSIAN -> if (base == Language.UZBEK) DictionaryMode.UZ_RU else DictionaryMode.TJ_RU
                    else -> when (base) {
                        Language.RUSSIAN -> DictionaryMode.RU_EN
                        Language.UZBEK -> DictionaryMode.UZ_EN
                        else -> DictionaryMode.TJ_EN
                    }
                }
        }
    }

    // A same-size replacement changes the visible lemma IDs (and the exact
    // used-word set), even when the old and new chains have the same count.
    val chainLemmaIds by remember {
        derivedStateOf { chainMoves.map { it.lemmaEntryId } }
    }
    val usedLemmaIds = remember(chainLemmaIds, botRestartNonce, activeMatch?.id) {
        duelCurrentLemmaIds(chainLemmaIds)
    }
    val glossIds = remember(chainLemmaIds) { chainLemmaIds.filterNotNull().filter { it > 0L }.distinct() }
    val glossRequest = DuelGlossRequest(dictionary, glossMode, config.isOnline,
        botRestartNonce, activeMatch?.id, glossIds)
    val latestGlossRequest by rememberUpdatedState(glossRequest)
    val glossCache = remember(dictionary, glossMode, config.isOnline, botRestartNonce, activeMatch?.id) {
        mutableStateMapOf<Long, String>()
    }
    val observedHistory = remember { DuelObservedHistory() }

    LaunchedEffect(chainMoves.size) {
        if (chainMoves.isNotEmpty()) listState.animateScrollToItem(chainMoves.lastIndex)
    }
    // One local READONLY dictionary lookup per id/direction/round. Empty
    // successful previews are cached too; cancellation or failure is not a
    // negative result. Removed IDs cannot accumulate across the visible chain.
    LaunchedEffect(glossRequest) {
        if (glossRequest.visibleIds != latestGlossRequest.visibleIds) return@LaunchedEffect
        val visible = glossRequest.visibleIds.toSet()
        glossCache.keys.toList().filterNot { it in visible }.forEach { glossCache.remove(it) }
        for (id in glossRequest.visibleIds) {
            if (!glossRequest.admits(latestGlossRequest, id)) return@LaunchedEffect
            if (id in glossCache) continue
            val preview = try {
                dictionary.preview(id, glossRequest.mode)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            currentCoroutineContext().ensureActive()
            if (!glossRequest.admits(latestGlossRequest, id)) return@LaunchedEffect
            glossCache[id] = preview
        }
    }

    // Initialize Offline Practice Bot game OR Online match
    var onlineServerRevision by remember { mutableStateOf(1L) }
    LaunchedEffect(config.isOnline, config.initialMatch?.id, botRestartNonce, needsTopicOpener, duelLanguage.takeUnless { config.isOnline }, topicFilter.takeUnless { config.isOnline }) {
        if (config.isOnline) {
            myInstallId = com.shohlabs.langlearn.data.cloud.FirebaseAuthSession.trustedMountedUid()
                ?: settings.getOrCreateInstallId()
            mySecret = ""
            config.initialMatch?.let { initial ->
                activeMatch = initial
                requiredLetter = initial.requiredLetter
                minWordLength = initial.minWordLength
                turnSeq = initial.turnSeq
                isMyTurn = initial.status == "active" && initial.currentTurnPlayer == myInstallId
                myLives = if (initial.player1Id == myInstallId) initial.p1Lives else initial.p2Lives
                oppLives = if (initial.player1Id == myInstallId) initial.p2Lives else initial.p1Lives
            }
        } else {
            isMyTurn = false
            isBotThinking = false
            botTurnDeadlineMs = 0L
            chessClock = null
            chessBotVisit = null
            typedWord = ""
            turnSeq = 0
            requiredLetter = "a"
            minWordLength = 2
            topicOpenerFound = null
            chainMoves.clear()
            observedHistory.reset()
            matchEndedReason = null
            matchWon = null
            showPostMatchSheet = false
            disputeBanner = null
            localError = null
            myLives = 3
            oppLives = 3
            val opener = bot.pickOpeningWord(duelLanguage, config.botDifficulty, topicFilter)
            val openingValid = opener?.let {
                val check = engine.validateLocalMove(duelLanguage, it.norm, it.start, emptySet(), 3, topicFilter)
                check is DuelValidationResult.Accepted && check.lemmaEntryId == it.id
            } == true
            if (opener == null || !openingValid) {
                topicOpenerFound = false
            } else {
                val (nxt, _) = engine.pickFallbackNextLetter(duelLanguage, opener.next, setOf(opener.id), 2, topicFilter)
                chainMoves.add(
                    BoardChainMove(
                        turnSeq = 1,
                        isMine = false,
                        playerLabel = context.getString(R.string.duel_bot_difficulty_name, context.getString(config.botDifficulty.labelRes())),
                        displayWord = opener.display,
                        normWord = opener.norm,
                        startLetter = opener.start,
                        nextLetter = nxt,
                        lemmaEntryId = opener.id,
                    ),
                )
                requiredLetter = nxt
                turnSeq = 1
                minWordLength = 2
                val duration = localPracticeTurnDurationMs(matchFormat, timerPolicy, turnSeq)
                val now = System.currentTimeMillis()
                botTurnDeadlineMs = if (!usesChessClock && duration > 0L) now + duration else 0L
                if (usesChessClock) {
                    chessNow = SystemClock.elapsedRealtime()
                    chessClock = ChessDuelClock.start(chessNow, timerPolicy)
                }
                isMyTurn = true
                topicOpenerFound = true
            }
        }
    }

    fun applyRemoteState(match: SupabaseSyncClient.RemoteDuelMatch, moves: List<SupabaseSyncClient.RemoteDuelMove>) {
        activeMatch = match
        requiredLetter = match.requiredLetter
        turnSeq = match.turnSeq
        minWordLength = match.minWordLength
        val amP1 = match.player1Id == myInstallId
        myLives = if (amP1) match.p1Lives else match.p2Lives
        oppLives = if (amP1) match.p2Lives else match.p1Lives
        isMyTurn = match.status == "active" && match.currentTurnPlayer == myInstallId
        peerReaction = if (amP1) match.p2Reaction else match.p1Reaction

        val historyScope = DuelObservedHistoryScope(
            match.id, myInstallId, match.player1Id, match.player2Id,
            match.language, match.matchFormat, match.timerPolicy, match.topicFilter,
        )
        var chainVerified = observedHistory.admits(historyScope, match.turnSeq, moves)
        if (!chainVerified && (moves.isNotEmpty() || match.turnSeq > 0)) {
            disputeBanner = context.getString(R.string.private_match_unavailable) + " " +
                context.getString(R.string.diagnostic_reporting_unavailable)
        }
        val runningUsed = mutableSetOf<Long>()
        var expectedStart = ""
        val rebuilt = mutableListOf<BoardChainMove>()
        for (m in moves) {
            val isMine = m.playerId == myInstallId
            // §30.18.2: Resolve opaque ID-only wire payloads (`en:w:<id>` / `en:i:<id>:<idx>`) locally through approved lexicon.
            val isOpaqueWire = ':' in m.submittedText || m.submittedText.isBlank()
            val localResolved = engine.resolveApprovedForm(match.language, m.submittedText, m.lemmaEntryId)
            val resolvedNorm = localResolved?.first ?: m.submittedText
            val resolvedDisplay = if (isOpaqueWire || ':' in m.canonicalWord || m.canonicalWord.isBlank()) {
                localResolved?.second ?: m.canonicalWord
            } else {
                m.canonicalWord
            }
            // Receiver peer-verification on opponent moves
            var verified = chainVerified
            // Recheck the actual peer row in both active and terminal snapshots.
            // A conflicting or incomplete history cannot become verified merely
            // because the same sequence number was seen earlier.
            if (!isMine && chainVerified) {
                val peerCheck = if (m.turnSeq <= 0 || (isOpaqueWire && localResolved == null)) {
                    PeerVerifyResult.Invalid(com.shohlabs.langlearn.domain.model.DuelRejectReason.NOT_IN_LEXICON.name)
                } else {
                    engine.verifyPeerMove(
                        lang = match.language,
                        submittedText = resolvedNorm,
                        expectedStartLetter = expectedStart,
                        claimedLemmaEntryId = m.lemmaEntryId,
                        claimedNextLetter = m.nextLetter,
                        usedLemmaIds = runningUsed,
                        minLength = duelMinimumForAcceptedEvent(match.matchFormat, m.turnSeq),
                        topicFilter = match.topicFilter,
                    )
                }
                if (peerCheck is PeerVerifyResult.Invalid) {
                    verified = false
                    chainVerified = false
                    // Local verification is not a report receipt. Never auto-send.
                    disputeBanner = context.getString(R.string.private_match_unavailable) + " " +
                        context.getString(R.string.diagnostic_reporting_unavailable)
                }
            }
            m.lemmaEntryId?.let { runningUsed.add(it) }
            expectedStart = m.nextLetter
            rebuilt.add(
                BoardChainMove(
                    turnSeq = m.turnSeq,
                    isMine = isMine,
                    playerLabel = if (isMine) context.getString(R.string.duel_you) else context.getString(R.string.duel_opponent),
                    displayWord = resolvedDisplay,
                    normWord = resolvedNorm.lowercase(),
                    startLetter = resolvedDisplay.take(1).lowercase(),
                    nextLetter = m.nextLetter,
                    lemmaEntryId = m.lemmaEntryId,
                    peerVerified = verified,
                ),
            )
        }
        chainMoves.clear()
        chainMoves.addAll(rebuilt)

        if (match.status == "finished" || match.status == "voided") {
            matchEndedReason = match.endReason ?: match.status
            matchWon = match.winnerId?.let { it == myInstallId }
            showPostMatchSheet = true
        }
    }

    LaunchedEffect(config.isOnline, config.initialMatch?.id) {
        if (!config.isOnline) return@LaunchedEffect
        val matchId = config.initialMatch?.id?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val moveCache = linkedMapOf<Int, SupabaseSyncClient.RemoteDuelMove>()
        while (true) {
            val env = SupabaseSyncClient.duelFetchMatchStateEnvelope(matchId)
            val m = env.match
            val rev = env.serverRevision
            if (m != null && rev != null && rev != onlineServerRevision) {
                onlineServerRevision = rev
                env.lastMove?.let { move -> moveCache[move.turnSeq] = move }
                val ordered = moveCache.values.sortedBy { it.turnSeq }
                applyRemoteState(m, ordered)
                if (m.status == "finished" || m.status == "voided") break
            } else if (m != null && (m.status == "finished" || m.status == "voided")) {
                applyRemoteState(m, moveCache.values.sortedBy { it.turnSeq })
                break
            }
            delay(1200L)
        }
    }

    // Capture only the rendered round/turn identities, not a stale deadline.
    // Both admissions below read the live Compose state on the main thread.
    val renderedDeadlineRound = botRestartNonce
    val renderedDeadlineTurn = turnSeq
    val renderedPlayerDeadline = botTurnDeadlineMs
    val renderedPlayerLives = myLives
    val renderedChessClock = chessClock

    fun publishChessTimeout(clock: ChessDuelClock) {
        val loser = clock.timedOut ?: return
        chessClock = clock
        isMyTurn = false
        isBotThinking = false
        matchEndedReason = if (loser == ChessDuelSide.PLAYER) "timeout" else "bot_timeout"
        matchWon = loser == ChessDuelSide.BOT
        showPostMatchSheet = true
    }

    fun consumeChessDeadline(expected: ChessDuelClock?): Boolean {
        if (!usesChessClock) return false
        if (!chessVisitCurrent(renderedChessVisit) || !localOpeningReady || matchEndedReason != null || expected == null || chessClock !== expected) return true
        chessNow = SystemClock.elapsedRealtime()
        val expired = expected.expire(chessNow)
        if (expired.timedOut != null) {
            publishChessTimeout(expired)
            return true
        }
        return false
    }

    fun switchChessClock(expected: ChessDuelClock?, side: ChessDuelSide): Boolean {
        if (!usesChessClock) return true
        if (consumeChessDeadline(expected)) return false
        chessNow = SystemClock.elapsedRealtime()
        val switched = acceptChessMove(chessClock, expected, side, chessNow) ?: return false
        if (switched.timedOut != null) {
            publishChessTimeout(switched)
            return false
        }
        chessClock = switched
        return true
    }

    fun finishChessClock(expected: ChessDuelClock?): Boolean {
        if (!usesChessClock) return true
        if (consumeChessDeadline(expected)) return false
        chessNow = SystemClock.elapsedRealtime()
        val current = expected ?: return false
        val expired = current.expire(chessNow)
        if (expired.timedOut != null) {
            publishChessTimeout(expired)
            return false
        }
        chessClock = current.freeze(chessNow)
        return true
    }

    fun consumeLocalPlayerDeadline(nowMs: Long): Boolean {
        // A stale callback must never consume a replacement round's deadline.
        if (renderedDeadlineRound != botRestartNonce) return true
        if (usesChessClock) return consumeChessDeadline(renderedChessClock)
        val timeout = adjudicateLocalPlayerDeadline(
            nowMs = nowMs,
            deadlineMs = botTurnDeadlineMs,
            isOnline = config.isOnline,
            openingReady = localOpeningReady,
            isMyTurn = isMyTurn,
            isBotThinking = isBotThinking,
            ended = matchEndedReason != null,
            matchFormat = matchFormat,
            nextDurationMs = localPracticeTurnDurationMs(matchFormat, timerPolicy, turnSeq),
            remainingLives = myLives,
        ) ?: return false
        // Consume the expired epoch first. A following tick/tap sees only the
        // new deadline or terminal state; no suspension between loss and update.
        botTurnDeadlineMs = timeout.nextDeadlineMs
        myLives = timeout.remainingLives
        if (timeout.ended) {
            matchEndedReason = "timeout"
            matchWon = false
            showPostMatchSheet = true
        } else {
            localError = context.getString(R.string.duel_life_lost, myLives)
        }
        return true
    }

    // Public online synchronization is exclusively the route-owned event
    // adapter above, never a periodic match-state callable. The local
    // adjudicator is idle during bot thinking and untimed rounds. A timed
    // player turn runs immediately, then on the existing 250ms cadence;
    // renewing a three-lives deadline does not restart the same turn loop.
    fun tickerEligible(): Boolean = !usesChessClock && localPlayerDeadlineTickerEligible(
        isOnline = config.isOnline,
        openingReady = localOpeningReady,
        isMyTurn = isMyTurn,
        isBotThinking = isBotThinking,
        ended = matchEndedReason != null,
        deadlineMs = botTurnDeadlineMs,
        durationMs = localPracticeTurnDurationMs(matchFormat, timerPolicy, turnSeq),
    )
    val timerArmed = tickerEligible()
    LaunchedEffect(botRestartNonce, turnSeq, timerArmed) {
        if (!timerArmed) return@LaunchedEffect
        while (renderedDeadlineRound == botRestartNonce && renderedDeadlineTurn == turnSeq && tickerEligible()) {
            consumeLocalPlayerDeadline(System.currentTimeMillis())
            if (!tickerEligible()) break
            delay(250L)
        }
    }

    fun launchLocalBotReply() {
        if (!isBotThinking || isMyTurn || matchEndedReason != null ||
            (usesChessClock && (!chessVisitCurrent(renderedChessVisit) ||
                chessClock?.active != ChessDuelSide.BOT))) return
        val expectedRound = botRestartNonce
        val expectedBotClock = chessClock
        val expectedBotVisit = renderedChessVisit
        val expectedPlayerMove = chainMoves.lastOrNull()?.takeIf { it.isMine } ?: run {
            if (usesChessClock && finishChessClock(expectedBotClock)) {
                isBotThinking = false
                matchWon = null
                matchEndedReason = "bot_reply_unavailable"
                showPostMatchSheet = true
            }
            return
        }
        chessBotVisit = expectedBotVisit
        val replyLetter = requiredLetter
        val replyMinLength = minWordLength
        val newSeq = turnSeq
        val expectedBotSeq = newSeq + 1
        val nextBotMinimum = duelMinimumAfterSequence(matchFormat, expectedBotSeq)
        val replyUsed = chainMoves.mapNotNull { it.lemmaEntryId }.toSet()
        val replyLanguage = duelLanguage
        val replyTopic = topicFilter
        val replyTurn = newSeq / 2
        fun currentBotTurn(): Boolean =
            canApplyLocalBotReply(expectedRound, botRestartNonce, newSeq, turnSeq,
                isMyTurn, isBotThinking, matchEndedReason != null,
                samePlayerMove = chainMoves.lastOrNull() === expectedPlayerMove) &&
                requiredLetter == replyLetter && minWordLength == replyMinLength &&
                (!usesChessClock || (chessClock === expectedBotClock && chessVisitCurrent(expectedBotVisit)))

        if (usesChessClock) botTask?.cancel()
        botTask = scope.launch {
            // One full wait for each actual bot attempt; no human deadline
            // until a legal reply returns control. Three-lives misses retry
            // only while the same original turn and round remain current.
            while (currentBotTurn()) {
                if (consumeChessDeadline(expectedBotClock)) return@launch
                val plan = try {
                    withContext(Dispatchers.Default) {
                        bot.planTurn(
                            lang = replyLanguage, requiredLetter = replyLetter,
                            usedLemmaIds = replyUsed, difficulty = config.botDifficulty,
                            minLength = replyMinLength, topicFilter = replyTopic, turn = replyTurn,
                        )
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    if (currentBotTurn() && !consumeChessDeadline(expectedBotClock)) {
                        if (!finishChessClock(expectedBotClock)) return@launch
                        isBotThinking = false
                        matchEndedReason = "bot_reply_unavailable"
                        matchWon = null
                        showPostMatchSheet = true
                    }
                    return@launch
                }
                if (!currentBotTurn() || consumeChessDeadline(expectedBotClock)) return@launch
                delay(plan.delayMs)
                if (!currentBotTurn() || consumeChessDeadline(expectedBotClock)) return@launch
                val reply = plan.word
                if (reply == null) {
                    // A chess-clock bot hesitation consumes its actual time;
                    // it isn't an invented per-turn timeout or fresh bank.
                    if (usesChessClock && !plan.exhausted) continue
                    val missed = localBotMissOutcome(matchFormat, oppLives, plan.exhausted)
                    oppLives = missed.remainingLives
                    if (missed.retry) {
                        localError = context.getString(R.string.duel_bot_missed_life, oppLives)
                        continue
                    }
                    if (!finishChessClock(expectedBotClock)) return@launch
                    isBotThinking = false
                    matchEndedReason = missed.endReason
                    matchWon = true
                    showPostMatchSheet = true
                    return@launch
                }
                // Do not turn a malformed candidate or unexpected mapping
                // into an invented accepted word or a false lexical win.
                val validated = if (plan.exhausted) null else validatePlannedPracticeBotReply(
                    engine, replyLanguage, reply, replyLetter, replyUsed, replyMinLength, replyTopic,
                    nextMinLength = nextBotMinimum,
                )
                if (consumeChessDeadline(expectedBotClock)) return@launch
                if (validated == null) {
                    if (!finishChessClock(expectedBotClock)) return@launch
                    isBotThinking = false
                    matchEndedReason = "bot_reply_unavailable"
                    matchWon = null
                    showPostMatchSheet = true
                    return@launch
                }
                if (!switchChessClock(expectedBotClock, ChessDuelSide.BOT)) return@launch
                val botSeq = expectedBotSeq
                // validateLocalMove already resolved the legal fallback
                // against these frozen round inputs; do not reject or
                // re-resolve a valid alternate next letter.
                val botNext = validated.nextLetter
                chainMoves.add(
                    BoardChainMove(
                        turnSeq = botSeq,
                        isMine = false,
                        playerLabel = context.getString(R.string.duel_bot_difficulty_name, context.getString(config.botDifficulty.labelRes())),
                        displayWord = validated.displayWord,
                        normWord = validated.normWord,
                        startLetter = reply.start,
                        nextLetter = botNext,
                        lemmaEntryId = reply.id,
                    ),
                )
                turnSeq = botSeq
                minWordLength = nextBotMinimum
                requiredLetter = botNext
                localError = null
                val baseDur = localPracticeTurnDurationMs(matchFormat, timerPolicy, botSeq)
                val now = System.currentTimeMillis()
                botTurnDeadlineMs = if (!usesChessClock && baseDur > 0L) now + baseDur else 0L
                isBotThinking = false
                isMyTurn = true
                return@launch
            }
        }
    }

    LaunchedEffect(botRestartNonce, renderedChessClock, usesChessClock, localOpeningReady, renderedChessVisit, observedChessFrame) {
        if (!usesChessClock || !localOpeningReady || renderedChessClock?.active == null) return@LaunchedEffect
        if (settings.practicePresentation.value !== roundChessFrame) {
            botTask?.cancel()
            chessNow = SystemClock.elapsedRealtime()
            chessClock = renderedChessClock.freeze(chessNow)
            isBotThinking = false
            isMyTurn = false
            matchWon = null
            matchEndedReason = "bot_reply_unavailable"
            showPostMatchSheet = true
            return@LaunchedEffect
        }
        if (!chessVisitCurrent(renderedChessVisit)) return@LaunchedEffect
        if (isBotThinking && chessBotVisit !== renderedChessVisit &&
            !consumeChessDeadline(renderedChessClock)) {
            // Replan only the same still-active chess turn under this fresh
            // visit; the retired task cannot commit. Neither bank is reset.
            launchLocalBotReply()
        }
        while (renderedDeadlineRound == botRestartNonce && chessClock === renderedChessClock &&
            chessVisitCurrent(renderedChessVisit) && matchEndedReason == null) {
            if (consumeChessDeadline(renderedChessClock)) break
            delay(250L)
        }
    }

    fun submitMove() {
        if (!localOpeningReady || !isMyTurn || isBotThinking || isSubmitting || matchEndedReason != null ||
            (usesChessClock && !chessVisitCurrent(renderedChessVisit))) return
        // A tap from a retired turn or life must not become a move on its replacement.
        if (renderedDeadlineRound != botRestartNonce || renderedDeadlineTurn != turnSeq ||
            renderedPlayerDeadline != botTurnDeadlineMs || renderedPlayerLives != myLives
        ) return
        val raw = LocalDuelInputAdmission.submittedWord(typedWord, duelLanguage) ?: return
        // An expired original tap is never reinterpreted as a submission for
        // the next life, even when adjudication renews the player's deadline.
        if (consumeLocalPlayerDeadline(System.currentTimeMillis())) return

        // 1. Always check locally FIRST (< 1 ms). Invalid words NEVER hit Supabase.
        // Offline taps may arrive before a new composition observes the bot's last
        // move. Freeze the actual current chain, never yesterday's rendered set.
        val currentUsed = if (config.isOnline) usedLemmaIds else chainMoves.mapNotNull { it.lemmaEntryId }.toSet()
        // The submitted word uses the current minimum; only the next local
        // player's fallback letter must have a legal candidate at the new minimum.
        val acceptedSeq = turnSeq + 1
        val nextLocalMinimum = if (config.isOnline) minWordLength
            else duelMinimumAfterSequence(matchFormat, acceptedSeq)
        when (val check = engine.validateLocalMove(
            duelLanguage, raw, requiredLetter, currentUsed, minWordLength, topicFilter, nextLocalMinimum,
        )) {
            is DuelValidationResult.Rejected -> {
                localError = when (check.reason) {
                    com.shohlabs.langlearn.domain.model.DuelRejectReason.WRONG_START_LETTER ->
                        context.getString(R.string.duel_wrong_start, requiredLetter.uppercase())
                    com.shohlabs.langlearn.domain.model.DuelRejectReason.BELOW_MIN_LENGTH ->
                        context.getString(R.string.duel_min_word, minWordLength)
                    else -> context.getString(when (check.reason.name) {
                        "INVALID_SCRIPT" -> R.string.duel_invalid_script
                        "TOO_SHORT" -> R.string.duel_too_short
                        "NOT_IN_LEXICON" -> R.string.duel_not_in_lexicon
                        "ALREADY_USED_LEMMA" -> R.string.duel_already_used
                        "OUT_OF_TOPIC" -> R.string.duel_out_of_topic
                        else -> R.string.duel_unsupported_language
                    })
                }
                return
            }
            is DuelValidationResult.Accepted -> {
                if (!config.isOnline && !switchChessClock(renderedChessClock, ChessDuelSide.PLAYER)) return
                localError = null
                typedWord = ""

                if (!config.isOnline) {
                    val newSeq = acceptedSeq
                    chainMoves.add(
                        BoardChainMove(
                            turnSeq = newSeq,
                            isMine = true,
                            playerLabel = context.getString(R.string.duel_you),
                            displayWord = check.displayWord,
                            normWord = check.normWord,
                            startLetter = check.normWord.take(1),
                            nextLetter = check.nextLetter,
                            lemmaEntryId = check.lemmaEntryId,
                        ),
                    )
                    turnSeq = newSeq
                    requiredLetter = check.nextLetter
                    minWordLength = nextLocalMinimum
                    botTurnDeadlineMs = 0L
                    isMyTurn = false
                    isBotThinking = true
                    launchLocalBotReply()
                } else {
                    val match = activeMatch ?: return
                    val wireFormId = engine.opaqueFormId(
                        lang = match.language,
                        normWord = check.normWord,
                        lemmaEntryId = check.lemmaEntryId,
                        isInflectedForm = check.isInflectedForm,
                    )
                    isSubmitting = true
                    scope.launch {
                        val res = SupabaseSyncClient.duelSubmitMove(
                            matchId = match.id,
                            playerId = myInstallId,
                            secretToken = mySecret,
                            expectedTurnSeq = match.turnSeq,
                            submittedText = raw,
                            normWord = check.normWord,
                            displayWord = check.displayWord,
                            lemmaEntryId = check.lemmaEntryId,
                            nextLetter = check.nextLetter,
                            idempotencyKey = UUID.randomUUID().toString(),
                            language = match.language,
                            formId = wireFormId,
                            generation = match.id,
                            lexiconVersion = engine.lexiconVersion,
                        )
                        isSubmitting = false
                        if (res.outcome == "ACCEPTED" && res.match != null) {
                            val nextMoves = chainMoves.map {
                                SupabaseSyncClient.RemoteDuelMove(
                                    id = "${match.id}:${it.turnSeq}",
                                    turnSeq = it.turnSeq,
                                    playerId = if (it.isMine) myInstallId else (if (res.match.player1Id == myInstallId) res.match.player2Id ?: "" else res.match.player1Id),
                                    submittedText = it.normWord,
                                    canonicalWord = it.displayWord,
                                    lemmaEntryId = it.lemmaEntryId,
                                    nextLetter = it.nextLetter,
                                    accepted = true,
                                )
                            } + listOfNotNull(res.move)
                            applyRemoteState(res.match, nextMoves)
                        } else {
                            localError = res.outcome.ifBlank { context.getString(R.string.duel_move_rejected) }
                        }
                    }
                }
            }
        }
    }

    val deadlineMs = if (config.isOnline) activeMatch?.turnDeadlineEpochMs ?: 0L
        else localPracticePlayerDeadline(botTurnDeadlineMs, isMyTurn, isBotThinking)
    val totalWindowSec = if (timerPolicy.startsWith("async_")) {
        24 * 3600
    } else {
        (localPracticeTurnDurationMs(matchFormat, timerPolicy, turnSeq) / 1000L).toInt().coerceAtLeast(1)
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = {
                    Column {
                        Text(
                            text = if (config.isOnline) stringResource(R.string.duel_online_title, duelLanguage.uppercase())
                            else stringResource(R.string.duel_practice_title, duelLanguage.uppercase()),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(when (matchFormat) {
                                "escalating" -> R.string.duel_format_escalating
                                "three_lives" -> R.string.duel_format_three_lives
                                else -> R.string.duel_format_classic
                            }) + (if (minWordLength > 2) " · " + stringResource(R.string.duel_min_word, minWordLength) else "") +
                                (if (topicFilter.isNotBlank()) " · $topicFilter" else ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (localOpeningReady) TextButton(onClick = { showUsedWordsSheet = true }) {
                        Icon(Icons.Filled.FormatListBulleted, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.duel_used_count, chainMoves.size))
                    }
                    if (config.isOnline && activeMatch?.status == "active") {
                        IconButton(onClick = {
                            val m = activeMatch ?: return@IconButton
                            scope.launch {
                                val res = SupabaseSyncClient.duelFinishOrClaim(
                                    matchId = m.id,
                                    actorId = myInstallId,
                                    secretToken = mySecret,
                                    action = "resign",
                                    generation = m.id,
                                    expectedTurnSeq = turnSeq,
                                )
                                if (res != null) {
                                    applyRemoteState(res, emptyList())
                                }
                            }
                        }) {
                            Icon(Icons.Filled.Flag, contentDescription = stringResource(R.string.duel_resign))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (!localOpeningReady) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (topicOpenerFound == false) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            stringResource(R.string.local_bot_topic_no_opener),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                    }
                } else {
                    androidx.compose.material3.CircularProgressIndicator()
                }
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            // Waiting for friend banner (link-only, no invite code shown)
            if (config.isOnline && activeMatch?.status == "waiting") {
                val turnSec = duelTurnSeconds(timerPolicy)
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.duels_waiting_friend), fontWeight = FontWeight.Bold)
                            Text(
                                (if (usesChessClock) stringResource(R.string.duel_chess_policy_label, turnSec)
                                    else stringResource(R.string.duel_seconds_per_turn, turnSec)) + " · " + stringResource(R.string.duels_share_link_hint),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (config.friendInviteCode.isNotBlank() && shareGate.canPresent) {
                            Button(
                                onClick = {
                                    shareGate.performAction {
                                        val inviteUrl = com.shohlabs.langlearn.core.AppLinks.canonicalDuelInviteUrl(
                                            code = config.friendInviteCode,
                                            format = matchFormat,
                                            isAdult = true,
                                        ) ?: "https://jahon.web.app/duel/${config.friendInviteCode}?lang=en&fmt=classic"
                                        val msg = if (usesChessClock) context.getString(R.string.duel_chess_policy_label, turnSec) + "\n" + inviteUrl + "\n" + AppLinks.downloadUrl()
                                        else context.getString(R.string.duel_invite_message, turnSec, inviteUrl, AppLinks.downloadUrl())
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, msg)
                                        }
                                        context.startActivity(Intent.createChooser(intent, context.getString(R.string.duels_share_link)))
                                    }
                                },
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.duels_share_link))
                            }
                        }
                    }
                }
            }

            // Status bar: Turn + Countdown + 3 Lives
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isMyTurn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = when {
                                        matchEndedReason != null -> stringResource(R.string.duel_ended)
                                        isBotThinking -> stringResource(R.string.duel_bot_thinking)
                                        isMyTurn -> stringResource(R.string.duel_your_turn, requiredLetter.uppercase())
                                        else -> stringResource(R.string.duel_opponent_turn, requiredLetter.uppercase())
                                    },
                                    color = if (isMyTurn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                            if (matchFormat == "three_lives") {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    repeat(3) { idx ->
                                        Icon(
                                            if (idx < myLives) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                            contentDescription = null,
                                            tint = if (idx < myLives) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (deadlineMs > 0L && matchEndedReason == null) {
                                DuelCountdownText(deadlineMs = deadlineMs)
                            }
                            TextButton(onClick = { showGlosses = !showGlosses }) {
                                Text(if (showGlosses) stringResource(R.string.duel_gloss_on) else stringResource(R.string.duel_gloss_off), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    if (usesChessClock) chessClock?.let { clock ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.duel_chess_you_time,
                                ((clock.remaining(ChessDuelSide.PLAYER, chessNow) + 999L) / 1000L).toInt()),
                                fontWeight = if (clock.active == ChessDuelSide.PLAYER) FontWeight.Bold else FontWeight.Normal)
                            Text(stringResource(R.string.duel_chess_bot_time,
                                ((clock.remaining(ChessDuelSide.BOT, chessNow) + 999L) / 1000L).toInt()),
                                fontWeight = if (clock.active == ChessDuelSide.BOT) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                    if (deadlineMs > 0L && matchEndedReason == null && !timerPolicy.startsWith("async_")) {
                        Spacer(Modifier.height(6.dp))
                        DuelCountdownProgress(deadlineMs = deadlineMs, totalWindowSec = totalWindowSec)
                    }
                }
            }

            if (disputeBanner != null) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = disputeBanner!!,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (peerReaction != null) {
                val reactionLabel = when (peerReaction) {
                    "nice_word" -> stringResource(R.string.duel_peer_reaction, stringResource(R.string.duel_nice_word))
                    "good_game" -> stringResource(R.string.duel_peer_reaction, stringResource(R.string.duel_good_game))
                    "thinking" -> stringResource(R.string.duel_peer_reaction, stringResource(R.string.duel_thinking))
                    "rematch" -> stringResource(R.string.duel_rematch_received)
                    else -> stringResource(R.string.duel_peer_reaction_unknown)
                }
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = reactionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }

            // Duel words are public dictionary entries, but the retained match does not
            // have qualified learner/sense authority for direct save or remove.
            Text(
                text = stringResource(R.string.duel_direct_save_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            // Word-Chain Board
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().responsiveWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(chainMoves, key = { "${it.turnSeq}_${it.normWord}" }) { move ->
                    val gloss = move.lemmaEntryId?.let { glossCache[it] }.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (move.isMine) Arrangement.End else Arrangement.Start,
                    ) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (move.isMine) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                            border = if (!move.peerVerified) BorderStroke(1.dp, MaterialTheme.colorScheme.error) else null,
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .clickable(enabled = (move.lemmaEntryId ?: -1L) > 0L && (!config.isOnline || matchEndedReason != null)) {
                                    move.lemmaEntryId?.takeIf { it > 0L }?.let(onOpenEntry)
                                },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "#${move.turnSeq} · ${move.playerLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (!move.isMine && move.peerVerified) {
                                            Icon(
                                                Icons.Filled.VerifiedUser,
                                                contentDescription = stringResource(R.string.duel_verified_local),
                                                tint = LocalExtendedColors.current.success,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }

                                // Highlight start & terminal linking letters
                                val wordText = move.displayWord
                                val linkIdx = wordText.lowercase().lastIndexOf(move.nextLetter.lowercase())
                                Text(
                                    text = buildAnnotatedString {
                                        if (wordText.isNotEmpty()) {
                                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold)) {
                                                append(wordText.first())
                                            }
                                            if (wordText.length > 1) {
                                                val midEnd = if (linkIdx > 0) linkIdx else wordText.length - 1
                                                append(wordText.substring(1, midEnd))
                                                withStyle(SpanStyle(color = LocalExtendedColors.current.accentAmber, fontWeight = FontWeight.ExtraBold)) {
                                                    append(wordText.substring(midEnd))
                                                }
                                            }
                                        }
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )

                                if (showGlosses && gloss.isNotBlank()) {
                                    Text(
                                        text = gloss,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Local validation error banner (< 1 ms, never hits server)
            if (localError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = localError!!,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // Quick preset reactions for online play
            if (config.isOnline && activeMatch?.status == "active") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "nice_word" to stringResource(R.string.duel_nice_word),
                        "good_game" to stringResource(R.string.duel_good_game),
                        "thinking" to stringResource(R.string.duel_thinking),
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val m = activeMatch ?: return@FilterChip
                                scope.launch {
                                    SupabaseSyncClient.duelSendReaction(
                                        matchId = m.id,
                                        actorId = myInstallId,
                                        secretToken = mySecret,
                                        reaction = key,
                                        generation = m.id,
                                        expectedRevision = onlineServerRevision,
                                    )
                                }
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                    val m = activeMatch
                    val deadline = m?.turnDeadlineEpochMs ?: 0L
                    if (m != null && !isMyTurn && deadline > 0L && System.currentTimeMillis() > deadline + 1000L) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                scope.launch {
                                    val res = SupabaseSyncClient.duelFinishOrClaim(
                                        matchId = m.id,
                                        actorId = myInstallId,
                                        secretToken = mySecret,
                                        action = "claim_timeout",
                                        generation = m.id,
                                        expectedTurnSeq = turnSeq,
                                    )
                                    if (res != null) applyRemoteState(res, emptyList())
                                }
                            },
                            label = { Text("Claim Timeout", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            // Input bar + SpecialCharKeyboardBar
            Surface(
                tonalElevation = 2.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!LocalDuelInputAdmission.fits(typedWord)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.sentence_check_too_long),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = {
                                if (renderedDeadlineRound == botRestartNonce && renderedDeadlineTurn == turnSeq &&
                                    renderedPlayerDeadline == botTurnDeadlineMs && renderedPlayerLives == myLives &&
                                    isMyTurn && !isBotThinking && !isSubmitting && matchEndedReason == null
                                ) typedWord = ""
                            }) { Text(stringResource(R.string.clear)) }
                        }
                    }
                    SpecialCharKeyboardBar(
                        targetLanguage = targetLanguageObj,
                        onInsert = { tok -> typedWord += tok },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = typedWord,
                            onValueChange = {
                                typedWord = it
                                localError = null
                            },
                            enabled = isMyTurn && !isBotThinking && !isSubmitting && matchEndedReason == null,
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = if (minWordLength > 2) stringResource(R.string.duel_word_start_min, requiredLetter.uppercase(), minWordLength) else stringResource(R.string.duel_word_start, requiredLetter.uppercase()),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = if (duelLanguage == "en") KeyboardType.Password else KeyboardType.Text,
                                imeAction = ImeAction.Send,
                            ),
                            keyboardActions = KeyboardActions(onSend = { submitMove() }),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = { submitMove() },
                            enabled = isMyTurn && LocalDuelInputAdmission.canSubmit(typedWord) && !isBotThinking && !isSubmitting && matchEndedReason == null,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.duel_send_move), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    // Used Words Board / Sheet (with letter filter pills and search)
    if (showUsedWordsSheet) {
        UsedWordsBottomSheet(
            moves = chainMoves,
            glossCache = glossCache,
            onDismiss = { showUsedWordsSheet = false },
        )
    }

    // Post-Match Vocabulary Review & Rematch Sheet
    if (showPostMatchSheet) {
        DuelPostMatchSheet(
            won = matchWon,
            endReason = matchEndedReason.orEmpty(),
            moves = chainMoves,
            glossCache = glossCache,
            isOnline = config.isOnline,
            // No participant/owner-bound feedback acknowledgment is available.
            // The sheet exposes local draft only, with external actions held.
            onRematch = {
                showPostMatchSheet = false
                if (!config.isOnline) {
                    isMyTurn = false
                    isBotThinking = false
                    botTurnDeadlineMs = 0L
                    chessClock = null
                    chessBotVisit = null
                    botRestartNonce += 1
                } else {
                    val m = activeMatch ?: return@DuelPostMatchSheet
                    scope.launch {
                        val next = SupabaseSyncClient.duelRematch(m.id, myInstallId, mySecret)
                        if (next != null) {
                            disputeBanner = null
                            matchEndedReason = null
                            matchWon = null
                            applyRemoteState(next, emptyList())
                        }
                    }
                }
            },
            canShareSummary = shareGate.canPresent,
            onShareSummary = {
                shareGate.present {
                    val longest = chainMoves.maxByOrNull { it.displayWord.length }?.displayWord.orEmpty()
                    val myWordsCount = chainMoves.count { it.isMine }
                    val opponentLabel = if (config.isOnline) {
                        context.getString(R.string.share_duel_opponent_live)
                    } else {
                        context.getString(R.string.duel_bot_difficulty_name, context.getString(config.botDifficulty.labelRes()))
                    }
                    val turnSec = duelTurnSeconds(timerPolicy)
                    ShareCardsContent.duelResult(
                        context = context,
                        won = matchWon,
                        endReason = matchEndedReason.orEmpty(),
                        opponentLabel = opponentLabel,
                        language = duelLanguage,
                        turnSeconds = turnSec,
                        usesChessBank = usesChessClock,
                        totalWords = chainMoves.size,
                        longestWord = longest,
                        myWordsCount = myWordsCount,
                    )
                }
            },
            onDismiss = {
                showPostMatchSheet = false
                onBack()
            },
        )
    }

    shareGate.Preview()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UsedWordsBottomSheet(
    moves: List<BoardChainMove>,
    glossCache: Map<Long, String>,
    onDismiss: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var selectedLetter by remember { mutableStateOf("ALL") }
    val letterCounts = remember(moves.size) {
        moves.groupingBy { it.startLetter.uppercase() }.eachCount().toSortedMap()
    }
    val filtered = remember(moves.size, search, selectedLetter) {
        val q = search.trim().lowercase()
        moves.filter { mv ->
            (selectedLetter == "ALL" || mv.startLetter.equals(selectedLetter, ignoreCase = true)) &&
                (q.isEmpty() || mv.displayWord.lowercase().contains(q) || mv.normWord.contains(q))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.duel_used_board, moves.size),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.duel_direct_save_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.duel_search_used),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = selectedLetter == "ALL",
                    onClick = { selectedLetter = "ALL" },
                    label = { Text(stringResource(R.string.duel_all_count, moves.size)) },
                )
                letterCounts.forEach { (letter, cnt) ->
                    FilterChip(
                        selected = selectedLetter == letter,
                        onClick = { selectedLetter = letter },
                        label = { Text("$letter ($cnt)") },
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filtered.forEach { mv ->
                    val gloss = mv.lemmaEntryId?.let { glossCache[it] }.orEmpty()
                    AppCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        mv.displayWord,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = if (mv.isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = "#${mv.turnSeq} ${if (mv.isMine) stringResource(R.string.duel_you) else stringResource(R.string.duel_opponent)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (gloss.isNotBlank()) {
                                    Text(gloss, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DuelPostMatchSheet(
    won: Boolean?,
    endReason: String,
    moves: List<BoardChainMove>,
    glossCache: Map<Long, String>,
    isOnline: Boolean,
    onRematch: () -> Unit,
    canShareSummary: Boolean,
    onShareSummary: () -> Unit,
    onDismiss: () -> Unit,
) {
    var reportInput by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val title = if (!isOnline && endReason == "bot_reply_unavailable") {
                stringResource(R.string.duel_bot_unavailable_title)
            } else when (won) {
                true -> stringResource(R.string.duel_share_victory)
                false -> stringResource(R.string.duel_defeat)
                null -> if (endReason == "peer_dispute") stringResource(R.string.duel_share_voided) else stringResource(R.string.duel_share_draw)
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            val botReason = if (!isOnline) when (endReason) {
                "bot_out_of_words" -> R.string.duel_bot_exhausted_result
                "bot_timeout" -> R.string.duel_bot_missed_result
                "bot_reply_unavailable" -> R.string.duel_bot_unavailable_result
                else -> null
            } else null
            botReason?.let { reason ->
                Text(stringResource(reason), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val longest = moves.maxByOrNull { it.displayWord.length }?.displayWord.orEmpty()
            Text(
                text = stringResource(R.string.duel_chain_length, moves.size) + if (longest.isNotBlank()) " · " + stringResource(R.string.duel_longest, longest) else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onRematch, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.duel_rematch))
                }
                OutlinedButton(onClick = onShareSummary, enabled = canShareSummary, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.share))
                }
            }

            Text(stringResource(R.string.duel_used_board, moves.size), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (!isOnline) Text(stringResource(R.string.duel_direct_save_unavailable),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val oppWords = moves.filter { !it.isMine }
            val myWords = moves.filter { it.isMine }
            val ordered = oppWords + myWords
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ordered.forEach { mv ->
                    val gloss = mv.lemmaEntryId?.let { glossCache[it] }.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${mv.displayWord} (${if (mv.isMine) stringResource(R.string.duel_you) else stringResource(R.string.duel_opponent)})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (gloss.isNotBlank()) {
                                Text(gloss, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }

            if (isOnline) {
                Text(
                    stringResource(R.string.duel_post_match_feedback_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Draft stays local and unchanged; no provider or owner-bound
                    // acknowledgment is available to authorize sending it.
                    OutlinedTextField(
                        value = reportInput,
                        onValueChange = { reportInput = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.report_missing_word), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(enabled = false, onClick = {}, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.report_missing_word))
                    }
                }
            }
        }
    }
}

@Composable
private fun DuelCountdownText(deadlineMs: Long) {
    var nowMs by remember(deadlineMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadlineMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= deadlineMs) break
            delay(500L)
        }
    }
    val remainingSec = ((deadlineMs - nowMs).coerceAtLeast(0L) / 1000L).toInt()
    val label = if (remainingSec >= 3600) stringResource(R.string.duel_hours, remainingSec / 3600) else stringResource(R.string.duel_seconds, remainingSec)
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = if (remainingSec <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun DuelCountdownProgress(deadlineMs: Long, totalWindowSec: Int) {
    var nowMs by remember(deadlineMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadlineMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= deadlineMs) break
            delay(500L)
        }
    }
    val remainingSec = ((deadlineMs - nowMs).coerceAtLeast(0L) / 1000L).toInt()
    val frac = (remainingSec.toFloat() / totalWindowSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    LinearProgressIndicator(
        progress = { frac },
        color = if (remainingSec <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
    )
}

/** Scheduling eligibility only; the existing deadline reducer retains all
 * clock/grace/life authority. No clock is paused or renewed by this gate. */
internal fun localPlayerDeadlineTickerEligible(
    isOnline: Boolean,
    openingReady: Boolean,
    isMyTurn: Boolean,
    isBotThinking: Boolean,
    ended: Boolean,
    deadlineMs: Long,
    durationMs: Long,
): Boolean = !isOnline && openingReady && isMyTurn && !isBotThinking && !ended &&
    deadlineMs > 0L && durationMs > 0L

internal fun BotDifficulty.labelRes(): Int = when (this) {
    BotDifficulty.EASY -> R.string.duel_difficulty_easy
    BotDifficulty.MEDIUM -> R.string.duel_difficulty_medium
    BotDifficulty.HARD -> R.string.duel_difficulty_hard
    BotDifficulty.EXPERT -> R.string.duel_difficulty_expert
}
