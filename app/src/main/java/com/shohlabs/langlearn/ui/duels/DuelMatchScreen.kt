package com.shohlabs.langlearn.ui.duels

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.shohlabs.langlearn.domain.model.hasSpecificDuelTopic
import com.shohlabs.langlearn.domain.model.localPracticePlayerDeadline
import com.shohlabs.langlearn.domain.model.localPracticeTurnDurationMs
import com.shohlabs.langlearn.domain.model.localBotMissOutcome
import com.shohlabs.langlearn.domain.model.validatePlannedPracticeBotReply
import com.shohlabs.langlearn.domain.model.canApplyLocalBotReply
import com.shohlabs.langlearn.domain.model.duelTurnSeconds
import com.shohlabs.langlearn.domain.model.stripSingleTrailingAsciiSpace
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.share.ShareCardContent
import com.shohlabs.langlearn.ui.share.ShareCardDialog
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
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
fun DuelMatchScreen(
    config: DuelLaunchConfig,
    engine: DuelWordEngine,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenEntry: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val favorites by userData.favorites.collectAsStateWithLifecycle(initialValue = emptyList())
    val favIds = remember(favorites) { favorites.map { it.entryId }.toSet() }

    val bot = remember(engine) { OfflinePracticeBotEngine(engine) }
    val chainMoves = remember { mutableStateListOf<BoardChainMove>() }
    val glossCache = remember { mutableStateMapOf<Long, String>() }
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
    var duelShareCard by remember { mutableStateOf<ShareCardContent?>(null) }
    var matchEndedReason by remember { mutableStateOf<String?>(null) }
    var matchWon by remember { mutableStateOf<Boolean?>(null) }
    var disputeBanner by remember { mutableStateOf<String?>(null) }
    var peerReaction by remember { mutableStateOf<String?>(null) }
    var botTurnDeadlineMs by remember { mutableLongStateOf(0L) }
    var botRestartNonce by remember { mutableIntStateOf(0) }

    val duelLanguage = activeMatch?.language ?: config.language
    val matchFormat = activeMatch?.matchFormat ?: config.matchFormat
    val timerPolicy = activeMatch?.timerPolicy ?: config.timerPolicy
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

    val usedLemmaIds = remember(chainMoves.size) {
        chainMoves.mapNotNull { it.lemmaEntryId }.toSet()
    }
    val verifiedPeerTurns = remember { mutableSetOf<Int>() }

    // Fetch local preview glosses for played words
    LaunchedEffect(chainMoves.size, glossMode) {
        if (chainMoves.isNotEmpty()) {
            listState.animateScrollToItem(chainMoves.lastIndex)
        }
        for (mv in chainMoves) {
            val id = mv.lemmaEntryId ?: continue
            if (id > 0L && id !in glossCache) {
                val p = runCatching { dictionary.preview(id, glossMode) }.getOrNull()
                if (!p.isNullOrBlank()) glossCache[id] = p
            }
        }
    }

    // Initialize Offline Practice Bot game OR Online match
    LaunchedEffect(config.isOnline, config.initialMatch?.id, botRestartNonce, needsTopicOpener, duelLanguage.takeUnless { config.isOnline }, topicFilter.takeUnless { config.isOnline }) {
        if (config.isOnline) {
            myInstallId = settings.getOrCreateInstallId()
            mySecret = settings.getOrCreateDuelSessionSecret()
        } else {
            isMyTurn = false
            isBotThinking = false
            botTurnDeadlineMs = 0L
            typedWord = ""
            turnSeq = 0
            requiredLetter = "a"
            minWordLength = 2
            topicOpenerFound = null
            chainMoves.clear()
            verifiedPeerTurns.clear()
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
                        playerLabel = "Practice Bot (${config.botDifficulty.label})",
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
                botTurnDeadlineMs = if (duration > 0L) now + duration else 0L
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
            var verified = true
            if (!isMine && m.turnSeq !in verifiedPeerTurns && match.status == "active") {
                val peerCheck = if (isOpaqueWire && localResolved == null) {
                    PeerVerifyResult.Invalid(com.shohlabs.langlearn.domain.model.DuelRejectReason.NOT_IN_LEXICON.name)
                } else {
                    engine.verifyPeerMove(
                        lang = match.language,
                        submittedText = resolvedNorm,
                        expectedStartLetter = expectedStart,
                        claimedLemmaEntryId = m.lemmaEntryId,
                        claimedNextLetter = m.nextLetter,
                        usedLemmaIds = runningUsed,
                        minLength = if (match.matchFormat == "escalating" && m.turnSeq >= 24) 5
                        else if (match.matchFormat == "escalating" && m.turnSeq >= 12) 4 else 2,
                        topicFilter = match.topicFilter,
                    )
                }
                verifiedPeerTurns.add(m.turnSeq)
                if (peerCheck is PeerVerifyResult.Invalid) {
                    verified = false
                    disputeBanner = "Opponent move failed local lexicon check (${peerCheck.reason}) — reported."
                    scope.launch {
                        SupabaseSyncClient.duelPeerDispute(
                            matchId = match.id,
                            reporterId = myInstallId,
                            secretToken = mySecret,
                            turnSeq = m.turnSeq,
                            reason = peerCheck.reason,
                        )
                    }
                }
            }
            m.lemmaEntryId?.let { runningUsed.add(it) }
            expectedStart = m.nextLetter
            rebuilt.add(
                BoardChainMove(
                    turnSeq = m.turnSeq,
                    isMine = isMine,
                    playerLabel = if (isMine) "You" else "Opponent",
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

    // Online Live/Waiting match synchronization (polls ONLY while screen is visible & waiting/opponent's turn)
    LaunchedEffect(config.isOnline, activeMatch?.id, activeMatch?.status, isMyTurn) {
        if (!config.isOnline) return@LaunchedEffect
        val matchId = activeMatch?.id ?: return@LaunchedEffect
        val initial = SupabaseSyncClient.duelFetchMatchAndMoves(matchId)
        if (initial.first != null) applyRemoteState(initial.first!!, initial.second)

        var waitingElapsedMs = 0L
        while (activeMatch?.status in listOf("waiting", "active")) {
            // Cap waiting lobby sync at 15 minutes (INVITE_TTL_MS) to prevent idle forever-polling
            if (activeMatch?.status == "waiting" && waitingElapsedMs >= 15 * 60_000L) break
            val pollMs = when {
                activeMatch?.status == "waiting" -> 2000L
                isMyTurn -> 4500L
                else -> 1500L
            }
            delay(pollMs)
            if (activeMatch?.status == "waiting") waitingElapsedMs += pollMs
            val (m, mvs) = SupabaseSyncClient.duelFetchMatchAndMoves(matchId)
            if (m != null) applyRemoteState(m, mvs)
        }
    }

    // Live countdown ticker & timeout handling
    LaunchedEffect(turnSeq, isMyTurn, matchEndedReason, activeMatch?.turnDeadlineEpochMs, localOpeningReady) {
        if (!localOpeningReady || matchEndedReason != null) return@LaunchedEffect
        var lastClaimAttemptMs = 0L
        while (matchEndedReason == null) {
            val now = System.currentTimeMillis()
            val deadline = if (config.isOnline) activeMatch?.turnDeadlineEpochMs ?: 0L
                else localPracticePlayerDeadline(botTurnDeadlineMs, isMyTurn, isBotThinking)
            if (deadline > 0L && now > deadline + 850L) {
                if (!config.isOnline) {
                    if (matchFormat == "three_lives") {
                        myLives -= 1
                        if (myLives <= 0) {
                            matchEndedReason = "timeout"
                            matchWon = false
                            showPostMatchSheet = true
                            break
                        } else {
                            localError = "Time's up! Lost 1 life ($myLives left)."
                            val duration = localPracticeTurnDurationMs(matchFormat, timerPolicy, turnSeq)
                            botTurnDeadlineMs = if (duration > 0L) now + duration else 0L
                        }
                    } else {
                        matchEndedReason = "timeout"
                        matchWon = false
                        showPostMatchSheet = true
                        break
                    }
                } else if (!isMyTurn && activeMatch?.status == "active" && now - lastClaimAttemptMs >= 3_000L) {
                    lastClaimAttemptMs = now
                    val m = activeMatch!!
                    val claimed = SupabaseSyncClient.duelFinishOrClaim(m.id, myInstallId, mySecret, "claim_timeout")
                    if (claimed != null) {
                        applyRemoteState(claimed, chainMoves.map {
                            SupabaseSyncClient.RemoteDuelMove(
                                id = "${m.id}:${it.turnSeq}",
                                turnSeq = it.turnSeq,
                                playerId = if (it.isMine) myInstallId else (claimed.player2Id ?: ""),
                                submittedText = it.normWord,
                                canonicalWord = it.displayWord,
                                lemmaEntryId = it.lemmaEntryId,
                                nextLetter = it.nextLetter,
                                accepted = true,
                            )
                        })
                    }
                }
            }
            delay(250L)
        }
    }

    fun submitMove() {
        if (!localOpeningReady || !isMyTurn || isBotThinking || isSubmitting || matchEndedReason != null) return
        val raw = if (duelLanguage == "en") stripSingleTrailingAsciiSpace(typedWord) else typedWord.trim()
        if (raw.isEmpty()) return

        // 1. Always check locally FIRST (< 1 ms). Invalid words NEVER hit Supabase.
        // Offline taps may arrive before a new composition observes the bot's last
        // move. Freeze the actual current chain, never yesterday's rendered set.
        val currentUsed = if (config.isOnline) usedLemmaIds else chainMoves.mapNotNull { it.lemmaEntryId }.toSet()
        when (val check = engine.validateLocalMove(duelLanguage, raw, requiredLetter, currentUsed, minWordLength, topicFilter)) {
            is DuelValidationResult.Rejected -> {
                localError = when (check.reason) {
                    com.shohlabs.langlearn.domain.model.DuelRejectReason.WRONG_START_LETTER ->
                        "Must start with '${requiredLetter.uppercase()}'."
                    com.shohlabs.langlearn.domain.model.DuelRejectReason.BELOW_MIN_LENGTH ->
                        "Escalation active: word needs at least $minWordLength letters."
                    else -> check.reason.message
                }
                return
            }
            is DuelValidationResult.Accepted -> {
                localError = null
                typedWord = ""

                if (!config.isOnline) {
                    val newSeq = turnSeq + 1
                    chainMoves.add(
                        BoardChainMove(
                            turnSeq = newSeq,
                            isMine = true,
                            playerLabel = "You",
                            displayWord = check.displayWord,
                            normWord = check.normWord,
                            startLetter = check.normWord.take(1),
                            nextLetter = check.nextLetter,
                            lemmaEntryId = check.lemmaEntryId,
                        ),
                    )
                    turnSeq = newSeq
                    requiredLetter = check.nextLetter
                    if (matchFormat == "escalating") {
                        minWordLength = when {
                            newSeq >= 24 -> 5
                            newSeq >= 12 -> 4
                            else -> 2
                        }
                    }
                    botTurnDeadlineMs = 0L
                    isMyTurn = false
                    isBotThinking = true
                    val expectedRound = botRestartNonce
                    val expectedPlayerMove = chainMoves.last()
                    val replyLetter = requiredLetter
                    val replyMinLength = minWordLength
                    val replyUsed = currentUsed + check.lemmaEntryId
                    val replyLanguage = duelLanguage
                    val replyTopic = topicFilter
                    val replyTurn = newSeq / 2
                    fun currentBotTurn(): Boolean =
                        canApplyLocalBotReply(expectedRound, botRestartNonce, newSeq, turnSeq,
                            isMyTurn, isBotThinking, matchEndedReason != null,
                            samePlayerMove = chainMoves.lastOrNull() === expectedPlayerMove) &&
                            requiredLetter == replyLetter && minWordLength == replyMinLength

                    scope.launch {
                        // One full wait for each actual bot attempt; no human deadline
                        // until a legal reply returns control. Three-lives misses retry
                        // only while the same original turn and round remain current.
                        while (currentBotTurn()) {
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
                                if (currentBotTurn()) {
                                    isBotThinking = false
                                    matchEndedReason = "bot_reply_unavailable"
                                    matchWon = null
                                    showPostMatchSheet = true
                                }
                                return@launch
                            }
                            if (!currentBotTurn()) return@launch
                            delay(plan.delayMs)
                            if (!currentBotTurn()) return@launch
                            val reply = plan.word
                            if (reply == null) {
                                val missed = localBotMissOutcome(matchFormat, oppLives, plan.exhausted)
                                oppLives = missed.remainingLives
                                if (missed.retry) {
                                    localError = context.getString(R.string.duel_bot_missed_life, oppLives)
                                    continue
                                }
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
                            )
                            if (validated == null) {
                                isBotThinking = false
                                matchEndedReason = "bot_reply_unavailable"
                                matchWon = null
                                showPostMatchSheet = true
                                return@launch
                            }
                            val botSeq = turnSeq + 1
                            // validateLocalMove already resolved the legal fallback
                            // against these frozen round inputs; do not reject or
                            // re-resolve a valid alternate next letter.
                            val botNext = validated.nextLetter
                            chainMoves.add(
                                BoardChainMove(
                                    turnSeq = botSeq,
                                    isMine = false,
                                    playerLabel = "Practice Bot (${config.botDifficulty.label})",
                                    displayWord = validated.displayWord,
                                    normWord = validated.normWord,
                                    startLetter = reply.start,
                                    nextLetter = botNext,
                                    lemmaEntryId = reply.id,
                                ),
                            )
                            turnSeq = botSeq
                            requiredLetter = botNext
                            localError = null
                            val baseDur = localPracticeTurnDurationMs(matchFormat, timerPolicy, botSeq)
                            val now = System.currentTimeMillis()
                            botTurnDeadlineMs = if (baseDur > 0L) now + baseDur else 0L
                            isBotThinking = false
                            isMyTurn = true
                            return@launch
                        }
                    }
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
                        )
                        isSubmitting = false
                        if (res.outcome == "ACCEPTED" && res.match != null) {
                            // Use returned move directly instead of a redundant 2nd network fetch per turn!
                            val nextMoves = chainMoves.map {
                                SupabaseSyncClient.RemoteDuelMove(
                                    id = "${match.id}:${it.turnSeq}",
                                    turnSeq = it.turnSeq,
                                    playerId = if (it.isMine) myInstallId else (res.match.player2Id ?: ""),
                                    submittedText = it.normWord,
                                    canonicalWord = it.displayWord,
                                    lemmaEntryId = it.lemmaEntryId,
                                    nextLetter = it.nextLetter,
                                    accepted = true,
                                )
                            } + listOfNotNull(res.move)
                            applyRemoteState(res.match, nextMoves)
                        } else {
                            localError = "Move rejected (${res.outcome})."
                        }
                    }
                }
            }
        }
    }

    fun toggleSaveWord(move: BoardChainMove) {
        val entryId = move.lemmaEntryId ?: return
        if (entryId <= 0L) return
        scope.launch {
            val shouldSave = entryId !in favIds
            val gloss = glossCache[entryId].orEmpty()
            userData.setFavorite(
                entryId = entryId,
                language = targetLanguageObj,
                headword = move.displayWord,
                preview = gloss,
                favorite = shouldSave,
            )
            if (shouldSave) {
                userData.queueWordForPractice(
                    entryId = entryId,
                    language = targetLanguageObj,
                    headword = move.displayWord,
                    preview = gloss,
                )
            }
            Toast.makeText(
                context,
                if (shouldSave) "Saved '${move.displayWord}' to Words from Duels" else "Removed from saved words",
                Toast.LENGTH_SHORT,
            ).show()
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
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = if (config.isOnline) "1v1 Word-Chain (${duelLanguage.uppercase()})"
                            else "Practice Bot (${duelLanguage.uppercase()})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = buildString {
                                append(matchFormat.replace('_', ' ').replaceFirstChar { it.uppercase() })
                                if (minWordLength > 2) append(" · min $minWordLength letters")
                                if (topicFilter.isNotBlank()) append(" · $topicFilter")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (localOpeningReady) TextButton(onClick = { showUsedWordsSheet = true }) {
                        Icon(Icons.Filled.FormatListBulleted, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Used (${chainMoves.size})")
                    }
                    if (config.isOnline && activeMatch?.status == "active") {
                        IconButton(onClick = {
                            val m = activeMatch ?: return@IconButton
                            scope.launch {
                                val res = SupabaseSyncClient.duelFinishOrClaim(m.id, myInstallId, mySecret, "resign")
                                if (res != null) {
                                    applyRemoteState(res, emptyList())
                                }
                            }
                        }) {
                            Icon(Icons.Filled.Flag, contentDescription = "Resign")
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.local_bot_topic_no_opener))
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
                .padding(padding),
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
                                "${turnSec}s / turn · ${stringResource(R.string.duels_share_link_hint)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (config.friendInviteCode.isNotBlank()) {
                            Button(
                                onClick = {
                                    val inviteUrl = com.shohlabs.langlearn.core.AppLinks.canonicalDuelInviteUrl(
                                        code = config.friendInviteCode,
                                        format = matchFormat,
                                        isAdult = true,
                                    ) ?: "https://jahon.web.app/duel/${config.friendInviteCode}?lang=en&fmt=classic"
                                    val msg = "Challenge me to a Jahon Word-Chain Duel (${turnSec}s/turn)!\n" +
                                        "Join: $inviteUrl\n" +
                                        "Download Jahon: ${AppLinks.downloadUrl()}"
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, msg)
                                    }
                                    context.startActivity(Intent.createChooser(intent, context.getString(R.string.duels_share_link)))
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isMyTurn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = when {
                                        matchEndedReason != null -> "Match Ended"
                                        isBotThinking -> "Bot thinking…"
                                        isMyTurn -> "Your Turn · '${requiredLetter.uppercase()}'"
                                        else -> "Opponent's Turn · '${requiredLetter.uppercase()}'"
                                    },
                                    color = if (isMyTurn) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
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
                                Text(if (showGlosses) "Gloss: On" else "Gloss: Off", style = MaterialTheme.typography.labelSmall)
                            }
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
                    "nice_word" -> "Opponent: Nice word!"
                    "good_game" -> "Opponent: Good game!"
                    "thinking" -> "Opponent: Thinking…"
                    "rematch" -> "Opponent wants a rematch!"
                    else -> peerReaction!!
                }
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = reactionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }

            // Word-Chain Board
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(chainMoves, key = { "${it.turnSeq}_${it.normWord}" }) { move ->
                    val saved = move.lemmaEntryId != null && move.lemmaEntryId in favIds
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
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "#${move.turnSeq} · ${move.playerLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (!move.isMine && move.peerVerified) {
                                            Icon(
                                                Icons.Filled.VerifiedUser,
                                                contentDescription = "Verified locally",
                                                tint = LocalExtendedColors.current.success,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        if ((move.lemmaEntryId ?: -1L) > 0L) {
                                            IconButton(
                                                onClick = { toggleSaveWord(move) },
                                                modifier = Modifier.size(28.dp),
                                            ) {
                                                Icon(
                                                    if (saved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                                    contentDescription = "Save word",
                                                    tint = if (saved) LocalExtendedColors.current.accentAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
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
                        "nice_word" to "Nice word!",
                        "good_game" to "Good game!",
                        "thinking" to "Thinking…",
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val m = activeMatch ?: return@FilterChip
                                scope.launch { SupabaseSyncClient.duelSendReaction(m.id, myInstallId, mySecret, key) }
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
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
                                val minHint = if (minWordLength > 2) " ($minWordLength+ letters)" else ""
                                Text(
                                    text = "Word starting with '${requiredLetter.uppercase()}'$minHint",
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
                            enabled = isMyTurn && typedWord.isNotBlank() && !isBotThinking && !isSubmitting && matchEndedReason == null,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Move", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    // Used Words Board / Sheet (with letter filter pills, search & 1-tap Save)
    if (showUsedWordsSheet) {
        UsedWordsBottomSheet(
            moves = chainMoves,
            favIds = favIds,
            glossCache = glossCache,
            onToggleSave = ::toggleSaveWord,
            onDismiss = { showUsedWordsSheet = false },
        )
    }

    // Post-Match Vocabulary Review & Rematch Sheet
    if (showPostMatchSheet) {
        DuelPostMatchSheet(
            won = matchWon,
            endReason = matchEndedReason.orEmpty(),
            moves = chainMoves,
            favIds = favIds,
            glossCache = glossCache,
            isOnline = config.isOnline,
            opponentId = activeMatch?.let { if (it.player1Id == myInstallId) it.player2Id else it.player1Id },
            onToggleSave = ::toggleSaveWord,
            onReportMissingWord = { word ->
                if (config.isOnline) scope.launch {
                    SupabaseSyncClient.submitContentFeedback(
                        installId = myInstallId,
                        entryId = null,
                        headword = word,
                        feedbackType = "duel_missing_word",
                        payloadJson = JSONObject().put("language", duelLanguage).put("word", word),
                    )
                    Toast.makeText(context, "Word reported for review", Toast.LENGTH_SHORT).show()
                }
            },
            onBlockOpponent = { oppId ->
                scope.launch {
                    SupabaseSyncClient.duelBlockOrReport(myInstallId, mySecret, oppId, "block_and_report", activeMatch?.id, "post_match")
                    Toast.makeText(context, "Player blocked", Toast.LENGTH_SHORT).show()
                }
            },
            onRematch = {
                showPostMatchSheet = false
                if (!config.isOnline) {
                    isMyTurn = false
                    isBotThinking = false
                    botTurnDeadlineMs = 0L
                    botRestartNonce += 1
                } else {
                    val m = activeMatch ?: return@DuelPostMatchSheet
                    scope.launch {
                        val next = SupabaseSyncClient.duelRematch(m.id, myInstallId, mySecret)
                        if (next != null) {
                            verifiedPeerTurns.clear()
                            disputeBanner = null
                            matchEndedReason = null
                            matchWon = null
                            applyRemoteState(next, emptyList())
                        }
                    }
                }
            },
            onShareSummary = {
                val longest = chainMoves.maxByOrNull { it.displayWord.length }?.displayWord.orEmpty()
                val myWordsCount = chainMoves.count { it.isMine }
                val opponentLabel = if (config.isOnline) {
                    context.getString(R.string.share_duel_opponent_live)
                } else {
                    "Bot · ${config.botDifficulty.label}"
                }
                val turnSec = duelTurnSeconds(timerPolicy)
                duelShareCard = ShareCardsContent.duelResult(
                    context = context,
                    won = matchWon,
                    endReason = matchEndedReason.orEmpty(),
                    opponentLabel = opponentLabel,
                    language = duelLanguage,
                    turnSeconds = turnSec,
                    totalWords = chainMoves.size,
                    longestWord = longest,
                    myWordsCount = myWordsCount,
                )
            },
            onDismiss = {
                showPostMatchSheet = false
                onBack()
            },
        )
    }

    duelShareCard?.let { cardContent ->
        ShareCardDialog(
            content = cardContent,
            onDismiss = { duelShareCard = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UsedWordsBottomSheet(
    moves: List<BoardChainMove>,
    favIds: Set<Long>,
    glossCache: Map<Long, String>,
    onToggleSave: (BoardChainMove) -> Unit,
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Used Words Board (${moves.size})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Search used words…",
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
                    label = { Text("All (${moves.size})") },
                )
                letterCounts.forEach { (letter, cnt) ->
                    FilterChip(
                        selected = selectedLetter == letter,
                        onClick = { selectedLetter = letter },
                        label = { Text("$letter ($cnt)") },
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { "${it.turnSeq}_${it.normWord}" }) { mv ->
                    val saved = mv.lemmaEntryId != null && mv.lemmaEntryId in favIds
                    val gloss = mv.lemmaEntryId?.let { glossCache[it] }.orEmpty()
                    AppCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(mv.displayWord, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Surface(
                                        shape = CircleShape,
                                        color = if (mv.isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    ) {
                                        Text(
                                            text = "#${mv.turnSeq} ${if (mv.isMine) "You" else "Opp"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (gloss.isNotBlank()) {
                                    Text(gloss, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if ((mv.lemmaEntryId ?: -1L) > 0L) {
                                IconButton(onClick = { onToggleSave(mv) }) {
                                    Icon(
                                        if (saved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                        contentDescription = "Save to Words from Duels",
                                        tint = if (saved) LocalExtendedColors.current.accentAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DuelPostMatchSheet(
    won: Boolean?,
    endReason: String,
    moves: List<BoardChainMove>,
    favIds: Set<Long>,
    glossCache: Map<Long, String>,
    isOnline: Boolean,
    opponentId: String?,
    onToggleSave: (BoardChainMove) -> Unit,
    onReportMissingWord: (String) -> Unit,
    onBlockOpponent: (String) -> Unit,
    onRematch: () -> Unit,
    onShareSummary: () -> Unit,
    onDismiss: () -> Unit,
) {
    var reportInput by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val title = if (!isOnline && endReason == "bot_reply_unavailable") {
                stringResource(R.string.duel_bot_unavailable_title)
            } else when (won) {
                true -> "Victory!"
                false -> "Defeat"
                null -> if (endReason == "peer_dispute") "Match Voided (Dispute)" else "Match Draw"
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
                text = "Chain length: ${moves.size} words" + if (longest.isNotBlank()) " · Longest: $longest" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onRematch, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rematch")
                }
                OutlinedButton(onClick = onShareSummary, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
            }

            Text("Save Words from This Duel (FSRS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            val oppWords = moves.filter { !it.isMine }
            val myWords = moves.filter { it.isMine }
            val ordered = oppWords + myWords
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(210.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(ordered, key = { "rev_${it.turnSeq}_${it.normWord}" }) { mv ->
                    val saved = mv.lemmaEntryId != null && mv.lemmaEntryId in favIds
                    val gloss = mv.lemmaEntryId?.let { glossCache[it] }.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${mv.displayWord} (${if (mv.isMine) "You" else "Opponent"})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (gloss.isNotBlank()) {
                                Text(gloss, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if ((mv.lemmaEntryId ?: -1L) > 0L) {
                            TextButton(onClick = { onToggleSave(mv) }) {
                                Text(if (saved) "Saved ★" else "Save +")
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }

            if (isOnline) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = reportInput,
                    onValueChange = { reportInput = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Report a missing valid word…",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = reportInput.isNotBlank(),
                    onClick = {
                        onReportMissingWord(reportInput.trim())
                        reportInput = ""
                    },
                ) { Text("Report") }
            }

            if (isOnline && !opponentId.isNullOrBlank()) {
                TextButton(onClick = { onBlockOpponent(opponentId) }) {
                    Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Block & Report Opponent")
                }
            }
            Spacer(Modifier.height(10.dp))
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
    val label = if (remainingSec >= 3600) "${remainingSec / 3600}h" else "${remainingSec}s"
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
