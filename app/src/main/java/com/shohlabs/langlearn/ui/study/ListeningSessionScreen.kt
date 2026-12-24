package com.shohlabs.langlearn.ui.study

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.data.settings.PaidWritingEntitlement
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.ui.components.StudyGateCard

enum class ListeningModeTab {
    HANDS_FREE,
    FILL_IN_BLANK_QUIZ,
}

/** Main-thread fence for an exact mounted visit and its cancellable playback generation. */
internal class HandsFreeVisitFence {
    private var currentVisit: Any? = null
    private var currentPlayback: Any? = null

    fun open(): Any = Any().also {
        currentVisit = it
        currentPlayback = Any()
    }

    fun allows(
        visit: Any,
        mounted: Boolean,
        handsFree: Boolean,
        ownerCurrent: Boolean,
        hasCard: Boolean,
    ): Boolean = currentVisit === visit && mounted && handsFree && ownerCurrent && hasCard

    fun playback(visit: Any): Any? = currentPlayback.takeIf { currentVisit === visit }

    fun invalidatePlayback(visit: Any): Any? =
        if (currentVisit === visit) Any().also { currentPlayback = it } else null

    fun allowsPlayback(visit: Any, generation: Any): Boolean =
        currentVisit === visit && currentPlayback === generation

    /** A retiring old effect cannot stop the audio belonging to its replacement. */
    fun retire(visit: Any): Boolean {
        if (currentVisit !== visit) return false
        currentVisit = null
        currentPlayback = null
        return true
    }
}

private class ListeningDeck(
    val receipt: LearnOwnerReceipt,
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val witness: Any,
    val cards: List<WordCardCandidate>,
)

private class HandsFreeBinding(
    val visit: Any,
    val deck: ListeningDeck,
    val session: MediaSession,
) {
    val owner get() = deck.owner
    val frame get() = deck.frame
}

private class ListeningQuizBinding(
    val deck: ListeningDeck,
    val index: Int,
    val card: WordCardCandidate,
    val paid: PaidWritingEntitlement,
) {
    val evidence = ListeningClipEvidence()
    var retireAudio: (() -> Unit)? = null
    fun retire() {
        evidence.retire()
        val release = retireAudio
        retireAudio = null
        release?.invoke()
    }
}

private enum class HandsFreeCommand {
    PLAY, PAUSE, TOGGLE, NEXT, PREVIOUS, RATE,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListeningSessionScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    audioCatalog: PrebundledAudioCatalog = PrebundledAudioCatalog.Empty,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Dedicated local asset player. Do not fall back to the shared TTS engine,
    // which may select a network voice or play another screen's audio.
    val localPlayer = remember(context, audioCatalog) { ListeningLocalPlayer(context) }
    DisposableEffect(localPlayer) { onDispose { localPlayer.stop() } }
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val dictationUnlocked = StudyAccessPolicy.isStudyUnlimited || plusActive
    val entitlementFlow = remember(settings) { settings.writingEntitlement }
    val paidEntitlement by entitlementFlow.collectAsStateWithLifecycle(initialValue = null)
    val lifecycleOwner = LocalLifecycleOwner.current
    val neutralMediaTitle = stringResource(R.string.listening_mode_title)

    var selectedTab by remember { mutableStateOf(ListeningModeTab.HANDS_FREE) }
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val renderedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val mountedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val expectedOwner = observedOwner
    val expectedFrame = renderedFrame
    val expectedWitness = mountedWitness

    // A replacement owner/mode/store never receives the old deck result.
    val deck by produceState<ListeningDeck?>(null, settings, dictionary, userData,
        expectedOwner, expectedFrame, expectedWitness) {
        value = null
        val owner = expectedOwner ?: return@produceState
        val witness = expectedWitness ?: return@produceState
        if (settings.practicePresentation.value !== expectedFrame || !expectedFrame.allows(owner))
            return@produceState
        try {
            val receipt = userData.captureLearnOwnerReceipt(owner) ?: return@produceState
            fun current() = receipt.settingsAttachment.isCurrent.value &&
                userData.isCurrentReaderLibraryMount(receipt, expectedFrame, witness)
            if (!current()) return@produceState
            val cards = dictionary.learningCandidates(topic = null, mode = owner.mode, limit = 25)
            if (!current()) return@produceState
            userData.withCurrentLearnOwnerReceipt(receipt) {
                if (current()) value = ListeningDeck(receipt, owner, expectedFrame, witness, cards.toList())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = null
        }
    }
    val unavailableAttachment = remember { MutableStateFlow(false) }
    val observedAttachment by (deck?.receipt?.settingsAttachment?.isCurrent ?: unavailableAttachment)
        .collectAsStateWithLifecycle()
    val latestDeck by rememberUpdatedState(deck)
    val latestPaid by rememberUpdatedState(paidEntitlement)
    fun deckCurrent(target: ListeningDeck): Boolean =
        observedAttachment && target.receipt.settingsAttachment.isCurrent.value &&
            latestDeck === target && observedOwner == target.owner &&
            settings.practicePresentation.value === target.frame && target.frame.allows(target.owner) &&
            userData.isCurrentReaderLibraryMount(target.receipt, target.frame, target.witness)

    var currentIndex by remember(deck) { mutableIntStateOf(0) }
    var isPlaying by remember(deck) { mutableStateOf(false) }
    var initialAutoplayAvailable by remember(settings, dictionary, userData) { mutableStateOf(true) }
    var slowMode by remember(deck) { mutableStateOf(false) }
    var showMeaning by remember(deck) { mutableStateOf(false) }
    var handsFreeAudioUnavailable by remember(deck) { mutableStateOf(false) }
    val admittedDeck = deck?.takeIf(::deckCurrent)
    val cards = admittedDeck?.cards.orEmpty()
    val latestCards by rememberUpdatedState(cards)
    val card = cards.getOrNull(currentIndex)

    val fence = remember(settings, dictionary, lifecycleOwner, localPlayer) { HandsFreeVisitFence() }
    var binding by remember(fence) { mutableStateOf<HandsFreeBinding?>(null) }
    var playbackGeneration by remember(fence) { mutableStateOf<Any?>(null) }
    var quizBinding by remember(settings, userData, dictionary, lifecycleOwner) {
        mutableStateOf<ListeningQuizBinding?>(null)
    }
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    fun isCurrent(target: HandsFreeBinding): Boolean = fence.allows(
        visit = target.visit,
        mounted = binding === target && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        handsFree = selectedTab == ListeningModeTab.HANDS_FREE,
        ownerCurrent = deckCurrent(target.deck),
        hasCard = latestCards.getOrNull(currentIndex) != null,
    )

    fun quizCurrent(target: ListeningQuizBinding): Boolean =
        quizBinding === target && target.evidence.isActive &&
            lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED &&
            selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ && dictationUnlocked &&
            latestPaid == target.paid && target.paid.owner == target.deck.owner &&
            target.paid.presentation === target.deck.frame && deckCurrent(target.deck) &&
            currentIndex == target.index && latestCards.getOrNull(target.index) === target.card

    fun retireQuiz(target: ListeningQuizBinding?) {
        if (target == null || quizBinding !== target) return
        quizBinding = null
        target.retire()
    }

    suspend fun admitQuiz(target: ListeningQuizBinding, action: () -> Unit): Boolean {
        if (!quizCurrent(target)) return false
        return try {
            var performed = false
            val admitted = userData.withCurrentPaidWritingOwnerReceipt(target.deck.receipt, target.paid) {
                if (quizCurrent(target)) {
                    action()
                    performed = true
                }
            }
            admitted && performed
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }

    suspend fun admitHandsFree(target: HandsFreeBinding, eligible: () -> Boolean,
                               action: () -> Unit = {}): Boolean {
        if (!eligible()) return false
        return try {
            var performed = false
            val admitted = userData.withCurrentLearnOwnerReceipt(target.deck.receipt) {
                if (eligible()) { action(); performed = true }
            }
            admitted && performed
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }

    fun retire(target: HandsFreeBinding?) {
        if (target == null || !fence.retire(target.visit)) return
        // Synchronous revocation precedes stopping/disabling the session. Old queued
        // callbacks and cleanup cannot touch a newer visit or the quiz's audio.
        target.session.isActive = false
        playbackGeneration = null
        isPlaying = false
        showMeaning = false
        localPlayer.stop()
    }

    fun control(target: HandsFreeBinding?, expectedGeneration: Any?, command: HandsFreeCommand) {
        if (target == null || expectedGeneration == null) return
        fun eligible() = isCurrent(target) && fence.allowsPlayback(target.visit, expectedGeneration)
        if (!eligible()) return
        scope.launch {
            var changed = false
            val admitted = admitHandsFree(target, ::eligible) {
                val index = currentIndex
                val lastIndex = latestCards.lastIndex
                if ((command == HandsFreeCommand.NEXT && index >= lastIndex) ||
                    (command == HandsFreeCommand.PREVIOUS && index <= 0) ||
                    (command == HandsFreeCommand.PLAY && isPlaying) ||
                    (command == HandsFreeCommand.PAUSE && !isPlaying)) return@admitHandsFree
                playbackGeneration = fence.invalidatePlayback(target.visit)
                showMeaning = false
                handsFreeAudioUnavailable = false
                when (command) {
                    HandsFreeCommand.PLAY -> isPlaying = true
                    HandsFreeCommand.PAUSE -> isPlaying = false
                    HandsFreeCommand.TOGGLE -> isPlaying = !isPlaying
                    HandsFreeCommand.NEXT -> currentIndex++
                    HandsFreeCommand.PREVIOUS -> currentIndex--
                    HandsFreeCommand.RATE -> slowMode = !slowMode
                }
                changed = true
            }
            // Release only outside ownership/Settings mutexes. The generation
            // was invalidated synchronously before any native player operation.
            if (changed) localPlayer.stop(expectedGeneration)
            if (!admitted && fence.allowsPlayback(target.visit, expectedGeneration)) retire(target)
        }
    }

    DisposableEffect(lifecycleOwner, fence) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!resumed) { retire(binding); retireQuiz(quizBinding) }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            retire(binding)
            retireQuiz(quizBinding)
        }
    }

    val eligibleDeck = admittedDeck?.takeIf {
        resumed && selectedTab == ListeningModeTab.HANDS_FREE && card != null
    }
    val quizDeck = admittedDeck?.takeIf {
        resumed && selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ && card != null &&
            dictationUnlocked && paidEntitlement?.owner == it.owner &&
            paidEntitlement?.presentation === it.frame
    }
    DisposableEffect(quizDeck, card, currentIndex, paidEntitlement, lifecycleOwner) {
        val paid = paidEntitlement
        if (quizDeck == null || card == null || paid == null) {
            onDispose { }
        } else {
            retireQuiz(quizBinding)
            val target = ListeningQuizBinding(quizDeck, currentIndex, card, paid)
            quizBinding = target
            onDispose { retireQuiz(target) }
        }
    }
    LaunchedEffect(settings, userData, quizBinding) {
        val target = quizBinding ?: return@LaunchedEffect
        settings.practicePresentation.collect { frame ->
            if (frame !== target.deck.frame || !quizCurrent(target)) retireQuiz(target)
        }
    }
    LaunchedEffect(userData, quizBinding) {
        val target = quizBinding ?: return@LaunchedEffect
        userData.mountedLearnStoreWitness.collect { witness ->
            if (witness !== target.deck.witness || !quizCurrent(target)) retireQuiz(target)
        }
    }
    LaunchedEffect(entitlementFlow, quizBinding) {
        val target = quizBinding ?: return@LaunchedEffect
        entitlementFlow.collect { paid -> if (paid != target.paid) retireQuiz(target) }
    }

    LaunchedEffect(deck) {
        val target = deck ?: return@LaunchedEffect
        target.receipt.settingsAttachment.isCurrent.collect { current ->
            if (!current) {
                binding?.takeIf { it.deck === target }?.let(::retire)
                quizBinding?.takeIf { it.deck === target }?.let(::retireQuiz)
            }
        }
    }

    // Keep a separate inactive-at-construction MediaSession per admitted mounted tab.
    // Retiring the visit is independent of when Android delivers old queued callbacks.
    DisposableEffect(context, eligibleDeck, renderedFrame, fence) {
        if (eligibleDeck == null) {
            onDispose { }
        } else {
            retire(binding)
            val session = MediaSession(context, "JahonListeningSession").apply { isActive = false }
            val target = HandsFreeBinding(fence.open(), eligibleDeck, session)
            binding = target
            playbackGeneration = fence.playback(target.visit)
            if (initialAutoplayAvailable) {
                initialAutoplayAvailable = false
                isPlaying = true
            }
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, neutralMediaTitle)
                    .build(),
            )
            onDispose {
                retire(target)
                session.isActive = false
                session.setCallback(null)
                session.release()
                if (binding === target) binding = null
            }
        }
    }

    // A retained callback object is bound to one playback generation, not merely
    // the visit. Rotation denies prior callbacks even before Compose installs the
    // replacement. Android events not yet delivered to a callback require native proof.
    DisposableEffect(binding, playbackGeneration) {
        val target = binding
        val generation = playbackGeneration
        if (target != null && generation != null && isCurrent(target) &&
            fence.allowsPlayback(target.visit, generation)
        ) {
            target.session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = control(target, generation, HandsFreeCommand.PLAY)
                override fun onPause() = control(target, generation, HandsFreeCommand.PAUSE)
                override fun onSkipToNext() = control(target, generation, HandsFreeCommand.NEXT)
                override fun onSkipToPrevious() = control(target, generation, HandsFreeCommand.PREVIOUS)
            }, Handler(Looper.getMainLooper()))
        }
        // Only the visit owner releases the session. A stale generation's disposal
        // must never clear a callback already installed for its successor.
        onDispose { }
    }

    // Observe ownership directly so a transition stops ongoing speech, not only the next
    // media callback. The synchronous frame check also denies callbacks queued before it.
    LaunchedEffect(settings, binding) {
        val target = binding ?: return@LaunchedEffect
        settings.practicePresentation.collect { current ->
            if (current !== target.frame || !current.allows(target.owner)) retire(target)
        }
    }
    LaunchedEffect(userData, binding) {
        val target = binding ?: return@LaunchedEffect
        userData.mountedLearnStoreWitness.collect { witness ->
            if (witness !== target.deck.witness || !isCurrent(target)) retire(target)
        }
    }
    LaunchedEffect(settings, binding, observedOwner) {
        val target = binding ?: return@LaunchedEffect
        if (!isCurrent(target)) retire(target)
    }

    LaunchedEffect(binding, playbackGeneration, card, isPlaying, localPlayer.playing, neutralMediaTitle) {
        val target = binding ?: return@LaunchedEffect
        val generation = playbackGeneration ?: return@LaunchedEffect
        fun eligible() = isCurrent(target) && fence.allowsPlayback(target.visit, generation)
        if (!eligible()) return@LaunchedEffect
        val admitted = admitHandsFree(target, ::eligible)
        if (!admitted || !eligible()) {
            if (fence.allowsPlayback(target.visit, generation)) retire(target)
            return@LaunchedEffect
        }
        target.session.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, neutralMediaTitle).build(),
        )
        val stateCode = if (isPlaying && localPlayer.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        target.session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(stateCode, PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (isPlaying && localPlayer.playing) 1f else 0f)
                .build(),
        )
        if (eligible()) target.session.isActive = true
    }

    // Hands-Free playback loop. The old owner, card or playback generation cannot speak
    // or advance after a pause, skip, owner transition, disposal or switch to the quiz.
    LaunchedEffect(binding, playbackGeneration, card, currentIndex, isPlaying, slowMode, localPlayer) {
        val target = binding ?: return@LaunchedEffect
        val generation = playbackGeneration ?: return@LaunchedEffect
        val spokenCard = card ?: return@LaunchedEffect
        val index = currentIndex
        fun eligible() = isCurrent(target) && isPlaying && currentIndex == index &&
            latestCards.getOrNull(index) === spokenCard &&
            fence.allowsPlayback(target.visit, generation)

        suspend fun playbackStep(action: () -> Unit = {}): Boolean {
            val admitted = admitHandsFree(target, ::eligible, action)
            if (!admitted && fence.allowsPlayback(target.visit, generation)) retire(target)
            return admitted
        }

        val rate = if (slowMode) 0.65f else 1.0f
        val wordClip = listeningClipPath(audioCatalog.audioAssetFor(spokenCard.language, spokenCard.headword))
        val partnerLang = target.owner.mode.translationTarget(spokenCard.language)
        val meaningClip = listeningClipPath(audioCatalog.audioAssetFor(partnerLang, spokenCard.preview))

        suspend fun unavailable() {
            val stopped = playbackStep {
                handsFreeAudioUnavailable = true
                isPlaying = false
            }
            if (stopped) localPlayer.stop(generation)
        }
        suspend fun playLocal(path: String): Boolean {
            // Explicit success-only MediaPlayer completion, not isPlaying=false.
            // Preparation/start/focus/release are outside the owner callback.
            val completed = localPlayer.play(path, rate, generation, ::eligible) { playbackStep() }
            if (!completed && eligible()) unavailable()
            return completed && eligible()
        }

        if (wordClip == null || meaningClip == null) { unavailable(); return@LaunchedEffect }
        if (!playbackStep { showMeaning = false; handsFreeAudioUnavailable = false }) return@LaunchedEffect
        if (!playLocal(wordClip)) return@LaunchedEffect
        delay(2800L)
        if (!playbackStep { showMeaning = true }) return@LaunchedEffect
        if (!playLocal(meaningClip)) return@LaunchedEffect
        delay(800L)
        playbackStep {
            playbackGeneration = fence.invalidatePlayback(target.visit)
            if (currentIndex < latestCards.lastIndex) {
                currentIndex++
            } else {
                isPlaying = false
            }
        }
    }
    val renderedBinding = binding
    val renderedGeneration = playbackGeneration
    val handsFreeAvailable = renderedBinding?.let {
        renderedGeneration != null && isCurrent(it) && fence.allowsPlayback(it.visit, renderedGeneration)
    } == true

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = { Text(stringResource(R.string.listening_mode_title), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { retire(binding); retireQuiz(quizBinding); isPlaying = false; onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                )
                SecondaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                    Tab(
                        selected = selectedTab == ListeningModeTab.HANDS_FREE,
                        onClick = {
                            if (selectedTab != ListeningModeTab.HANDS_FREE) {
                                retireQuiz(quizBinding)
                                localPlayer.stop()
                                selectedTab = ListeningModeTab.HANDS_FREE
                            }
                        },
                        text = { Text(stringResource(R.string.loc_learning_hands_free)) },
                        icon = { Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    Tab(
                        selected = selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ,
                        onClick = {
                            retire(binding)
                            isPlaying = false
                            selectedTab = ListeningModeTab.FILL_IN_BLANK_QUIZ
                        },
                        text = { Text(stringResource(R.string.loc_learning_fill_blank)) },
                        icon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        },
    ) { padding ->
        @Suppress("LifecycleCurrentStateInComposition")
        val lifecycleResumedNow = lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED
        if (admittedDeck == null || !resumed || !lifecycleResumedNow) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.listening_current_unavailable))
            }
        } else if (card == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.listening_current_unavailable))
            }
        } else if (selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ) {
            if (!dictationUnlocked) {
                Box(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                    StudyGateCard(
                        title = stringResource(R.string.gate_dictation_title),
                        message = stringResource(R.string.gate_dictation_msg),
                        settings = settings,
                    )
                }
            } else {
                val target = quizBinding
                if (target == null || !quizCurrent(target)) {
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.listening_current_unavailable))
                    }
                } else {
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        ListeningQuizCard(
                            card = target.card,
                            studyMode = target.deck.owner.mode,
                            audioCatalog = audioCatalog,
                            evidence = target.evidence,
                            current = { quizCurrent(target) },
                            admit = { action -> admitQuiz(target, action) },
                            registerAudioRetirement = { release ->
                                if (quizCurrent(target)) target.retireAudio = release else release()
                            },
                            onNext = {
                                scope.launch {
                                    val admitted = admitQuiz(target) { }
                                    // Resource release/navigation is not part of
                                    // a mutex-protected ownership callback.
                                    if (admitted && quizCurrent(target)) {
                                        retireQuiz(target)
                                        if (currentIndex < target.deck.cards.lastIndex) currentIndex++
                                        else onBack()
                                    }
                                }
                            },
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LinearProgressIndicator(
                    progress = { (currentIndex + 1).toFloat() / cards.size.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth(),
                )

                AppCard(cornerRadius = 24.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        LanguageTag(card.language)
                        Text(
                            text = card.headword,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        if (handsFreeAudioUnavailable) {
                            Text(stringResource(R.string.listening_clip_unavailable),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (showMeaning) {
                            Text(
                                text = card.preview,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.loc_learning_think_3),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${currentIndex + 1} / ${cards.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    FilterChip(
                        selected = slowMode,
                        onClick = { control(renderedBinding, renderedGeneration, HandsFreeCommand.RATE) },
                        enabled = handsFreeAvailable,
                        leadingIcon = { Icon(Icons.Filled.SlowMotionVideo, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.detail_slow_audio)) },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { control(renderedBinding, renderedGeneration, HandsFreeCommand.PREVIOUS) },
                            enabled = handsFreeAvailable && currentIndex > 0,
                        ) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.listening_previous_card), modifier = Modifier.size(34.dp))
                        }
                        FloatingActionButton(
                            // FAB has no enabled parameter; control itself fails closed.
                            onClick = { control(renderedBinding, renderedGeneration, HandsFreeCommand.TOGGLE) },
                            shape = CircleShape,
                        ) {
                            Icon(
                                if (handsFreeAvailable && isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = stringResource(
                                    if (handsFreeAvailable && isPlaying) R.string.listening_pause_audio else R.string.listening_play_audio,
                                ),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        IconButton(
                            onClick = { control(renderedBinding, renderedGeneration, HandsFreeCommand.NEXT) },
                            enabled = handsFreeAvailable && currentIndex < cards.lastIndex,
                        ) {
                            Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.listening_next_card), modifier = Modifier.size(34.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}
