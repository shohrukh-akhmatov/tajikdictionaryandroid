package com.shohlabs.langlearn.ui.study


import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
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
    MANUAL,
    FILL_IN_BLANK_QUIZ,
}

/** Main-thread fence for an exact mounted visit and its cancellable playback generation. */
internal class ManualListeningVisitFence {
    private var currentVisit: Any? = null
    private var currentPlayback: Any? = null

    fun open(): Any = Any().also {
        currentVisit = it
        currentPlayback = Any()
    }

    fun allows(
        visit: Any,
        mounted: Boolean,
        manualListening: Boolean,
        ownerCurrent: Boolean,
        hasCard: Boolean,
    ): Boolean = currentVisit === visit && mounted && manualListening && ownerCurrent && hasCard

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

/** Exact reload ticket; a retired owner read or queued retry cannot publish into its successor. */
internal class ListeningDeckReloadFence {
    private var current: Any? = Any()
    @Synchronized fun ticket(): Any = checkNotNull(current)
    @Synchronized fun isCurrent(ticket: Any): Boolean = current === ticket
    @Synchronized fun renew(ticket: Any): Any? = if (current === ticket) Any().also { current = it } else null
    @Synchronized fun close() { current = null }
}

private class ListeningDeck(
    val reloadTicket: Any,
    val receipt: LearnOwnerReceipt,
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val witness: Any,
    val cards: List<WordCardCandidate>,
)

private class ManualListeningBinding(
    val visit: Any,
    val deck: ListeningDeck,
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

internal enum class ManualListeningCommand {
    PLAY_WORD, PLAY_MEANING, STOP, NEXT, PREVIOUS, RATE, REVEAL,
}

internal enum class ManualListeningClip { WORD, MEANING }

/** Only an explicit on-screen play command may produce a clip. */
internal fun manualListeningClipFor(command: ManualListeningCommand): ManualListeningClip? = when (command) {
    ManualListeningCommand.PLAY_WORD -> ManualListeningClip.WORD
    ManualListeningCommand.PLAY_MEANING -> ManualListeningClip.MEANING
    else -> null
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

    var selectedTab by remember { mutableStateOf(ListeningModeTab.MANUAL) }
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val renderedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val mountedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val expectedOwner = observedOwner
    val expectedFrame = renderedFrame
    val expectedWitness = mountedWitness
    val reloadFence = remember(settings, dictionary, userData) { ListeningDeckReloadFence() }
    var reloadTicket by remember(reloadFence) { mutableStateOf(reloadFence.ticket()) }
    DisposableEffect(reloadFence) { onDispose { reloadFence.close() } }
    val request = reloadTicket
    var deckPending by remember(reloadFence, request, expectedOwner, expectedFrame, expectedWitness) {
        mutableStateOf(true)
    }

    // A replacement owner/mode/store or explicitly reopened visit never receives
    // the old deck result, including callbacks completing before recomposition.
    val deck by produceState<ListeningDeck?>(null, settings, dictionary, userData,
        expectedOwner, expectedFrame, expectedWitness, request) {
        if (!reloadFence.isCurrent(request)) return@produceState
        value = null
        try {
            val owner = expectedOwner ?: return@produceState
            val witness = expectedWitness ?: return@produceState
            if (settings.practicePresentation.value !== expectedFrame || !expectedFrame.allows(owner))
                return@produceState
            val receipt = userData.captureLearnOwnerReceipt(owner) ?: return@produceState
            fun current() = reloadFence.isCurrent(request) && receipt.settingsAttachment.isCurrent.value &&
                userData.isCurrentReaderLibraryMount(receipt, expectedFrame, witness)
            if (!current()) return@produceState
            val cards = dictionary.learningCandidates(topic = null, mode = owner.mode, limit = 25)
            if (!current()) return@produceState
            userData.withCurrentLearnOwnerReceipt(receipt) {
                if (current()) value = ListeningDeck(request, receipt, owner, expectedFrame, witness, cards.toList())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (reloadFence.isCurrent(request)) value = null
        } finally {
            if (reloadFence.isCurrent(request)) deckPending = false
        }
    }
    val unavailableAttachment = remember { MutableStateFlow(false) }
    val observedAttachment by (deck?.receipt?.settingsAttachment?.isCurrent ?: unavailableAttachment)
        .collectAsStateWithLifecycle()
    val latestDeck by rememberUpdatedState(deck)
    val latestPaid by rememberUpdatedState(paidEntitlement)
    fun deckCurrent(target: ListeningDeck): Boolean =
        reloadFence.isCurrent(target.reloadTicket) && observedAttachment && target.receipt.settingsAttachment.isCurrent.value &&
            latestDeck === target && observedOwner == target.owner &&
            settings.practicePresentation.value === target.frame && target.frame.allows(target.owner) &&
            userData.isCurrentReaderLibraryMount(target.receipt, target.frame, target.witness)

    var currentIndex by remember(deck) { mutableIntStateOf(0) }
    var requestedClip by remember(deck) { mutableStateOf<ManualListeningClip?>(null) }
    var slowMode by remember(deck) { mutableStateOf(false) }
    var showMeaning by remember(deck) { mutableStateOf(false) }
    var manualListeningAudioUnavailable by remember(deck) { mutableStateOf(false) }
    val admittedDeck = deck?.takeIf(::deckCurrent)
    val cards = admittedDeck?.cards.orEmpty()
    val latestCards by rememberUpdatedState(cards)
    val card = cards.getOrNull(currentIndex)

    val fence = remember(settings, dictionary, lifecycleOwner, localPlayer) { ManualListeningVisitFence() }
    var binding by remember(fence) { mutableStateOf<ManualListeningBinding?>(null) }
    var playbackGeneration by remember(fence) { mutableStateOf<Any?>(null) }
    var quizBinding by remember(settings, userData, dictionary, lifecycleOwner) {
        mutableStateOf<ListeningQuizBinding?>(null)
    }
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    fun isCurrent(target: ManualListeningBinding): Boolean = fence.allows(
        visit = target.visit,
        mounted = binding === target && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        manualListening = selectedTab == ListeningModeTab.MANUAL,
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

    suspend fun admitManualListening(target: ManualListeningBinding, eligible: () -> Boolean,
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

    fun retire(target: ManualListeningBinding?) {
        if (target == null || !fence.retire(target.visit)) return
        // Synchronous revocation precedes stopping audio. Old queued callbacks
        // and cleanup cannot touch a newer visit or the quiz's audio.
        playbackGeneration = null
        requestedClip = null
        showMeaning = false
        localPlayer.stop()
    }

    fun control(target: ManualListeningBinding?, expectedGeneration: Any?, command: ManualListeningCommand) {
        if (target == null || expectedGeneration == null) return
        fun eligible() = isCurrent(target) && fence.allowsPlayback(target.visit, expectedGeneration)
        if (!eligible()) return
        scope.launch {
            var changed = false
            val admitted = admitManualListening(target, ::eligible) {
                val index = currentIndex
                val lastIndex = latestCards.lastIndex
                if ((command == ManualListeningCommand.NEXT && index >= lastIndex) ||
                    (command == ManualListeningCommand.PREVIOUS && index <= 0) ||
                    (command == ManualListeningCommand.PLAY_MEANING && !showMeaning) ||
                    (manualListeningClipFor(command) != null && requestedClip != null) ||
                    (command == ManualListeningCommand.STOP && requestedClip == null)) return@admitManualListening
                playbackGeneration = fence.invalidatePlayback(target.visit)
                manualListeningAudioUnavailable = false
                // Navigation, reveal and speed changes always stop. They must
                // never implicitly start a new clip or advance a later card.
                requestedClip = manualListeningClipFor(command)
                when (command) {
                    ManualListeningCommand.NEXT -> { currentIndex++; showMeaning = false }
                    ManualListeningCommand.PREVIOUS -> { currentIndex--; showMeaning = false }
                    ManualListeningCommand.RATE -> slowMode = !slowMode
                    ManualListeningCommand.REVEAL -> showMeaning = true
                    else -> Unit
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
        resumed && selectedTab == ListeningModeTab.MANUAL && card != null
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

    // Foreground-only visit. No MediaSession, lock-screen/notification command
    // handler, autoplay, timer, or background admission is created.
    DisposableEffect(eligibleDeck, renderedFrame, fence) {
        if (eligibleDeck == null) {
            onDispose { }
        } else {
            retire(binding)
            val target = ManualListeningBinding(fence.open(), eligibleDeck)
            binding = target
            playbackGeneration = fence.playback(target.visit)
            requestedClip = null
            onDispose {
                retire(target)
                if (binding === target) binding = null
            }
        }
    }

    // Observe ownership directly so a transition stops ongoing audio, not only the next tap.
    // The synchronous frame check also denies queued playback callbacks.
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

    // Exactly one explicitly requested foreground clip. Completion clears the
    // request without revealing, chaining another clip, or moving the index.
    LaunchedEffect(binding, playbackGeneration, card, currentIndex, requestedClip, slowMode, localPlayer) {
        val target = binding ?: return@LaunchedEffect
        val generation = playbackGeneration ?: return@LaunchedEffect
        val spokenCard = card ?: return@LaunchedEffect
        val clip = requestedClip ?: return@LaunchedEffect
        val index = currentIndex
        fun eligible() = isCurrent(target) && requestedClip == clip && currentIndex == index &&
            latestCards.getOrNull(index) === spokenCard &&
            (clip != ManualListeningClip.MEANING || showMeaning) &&
            fence.allowsPlayback(target.visit, generation)

        suspend fun playbackStep(action: () -> Unit = {}): Boolean {
            val admitted = admitManualListening(target, ::eligible, action)
            if (!admitted && fence.allowsPlayback(target.visit, generation)) retire(target)
            return admitted
        }

        val rate = if (slowMode) 0.65f else 1.0f
        val path = when (clip) {
            ManualListeningClip.WORD -> listeningClipPath(audioCatalog.audioAssetFor(spokenCard.language, spokenCard.headword))
            ManualListeningClip.MEANING -> {
                val partner = target.owner.mode.translationTarget(spokenCard.language)
                listeningClipPath(audioCatalog.audioAssetFor(partner, spokenCard.preview))
            }
        }
        if (!playbackStep()) return@LaunchedEffect
        val completed = path != null && localPlayer.play(path, rate, generation, ::eligible) { playbackStep() }
        if (eligible()) {
            val cleared = playbackStep {
                manualListeningAudioUnavailable = !completed
                requestedClip = manualListeningClipFor(ManualListeningCommand.STOP)
                playbackGeneration = fence.invalidatePlayback(target.visit)
            }
            if (cleared) localPlayer.stop(generation)
        }
    }

    // Only an explicit current-screen retry can request a fresh deck. Old
    // commands are synchronously fenced; the new deck starts from card one
    // without replay, carrying no old quiz/audio or progress evidence.
    fun reopen(renderedRequest: Any, renderedTab: ListeningModeTab) {
        if (!reloadFence.isCurrent(renderedRequest) || deckPending || selectedTab != renderedTab ||
            lifecycleOwner.lifecycle.currentState != Lifecycle.State.RESUMED ||
            settings.practicePresentation.value !== expectedFrame ||
            userData.currentLearnStoreWitness() !== expectedWitness) return
        val next = reloadFence.renew(renderedRequest) ?: return
        retire(binding)
        retireQuiz(quizBinding)
        requestedClip = null
        localPlayer.stop()
        reloadTicket = next
    }

    val renderedTab = selectedTab
    val renderedBinding = binding
    val renderedGeneration = playbackGeneration
    val manualListeningAvailable = renderedBinding?.let {
        renderedGeneration != null && isCurrent(it) && fence.allowsPlayback(it.visit, renderedGeneration)
    } == true
    BackHandler { retire(binding); retireQuiz(quizBinding); requestedClip = null; onBack() }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = {
                        Text(
                            stringResource(R.string.listening_mode_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { retire(binding); retireQuiz(quizBinding); requestedClip = null; onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                )
                SecondaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                    Tab(
                        selected = selectedTab == ListeningModeTab.MANUAL,
                        onClick = {
                            if (selectedTab != ListeningModeTab.MANUAL) {
                                retireQuiz(quizBinding)
                                localPlayer.stop()
                                selectedTab = ListeningModeTab.MANUAL
                            }
                        },
                        text = { Text(stringResource(R.string.loc_learning_manual_listening), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        icon = { Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    Tab(
                        selected = selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ,
                        onClick = {
                            retire(binding)
                            requestedClip = null
                            selectedTab = ListeningModeTab.FILL_IN_BLANK_QUIZ
                        },
                        text = { Text(stringResource(R.string.loc_learning_fill_blank), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        icon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        },
    ) { padding ->
        @Suppress("LifecycleCurrentStateInComposition")
        val lifecycleResumedNow = lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED
        @Suppress("StateFlowValueCalledInComposition")
        val showRetry = !deckPending && resumed && lifecycleResumedNow &&
            reloadFence.isCurrent(request) && settings.practicePresentation.value === expectedFrame &&
            userData.currentLearnStoreWitness() === expectedWitness
        val manualRetired = selectedTab == ListeningModeTab.MANUAL &&
            renderedBinding != null && !manualListeningAvailable
        if (admittedDeck == null || !resumed || !lifecycleResumedNow || card == null || manualRetired) {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.listening_current_unavailable), textAlign = TextAlign.Center)
                if (showRetry) {
                    Button(onClick = { reopen(request, renderedTab) }) { Text(stringResource(R.string.search_retry)) }
                }
            }
        } else if (selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ) {
            if (!dictationUnlocked) {
                Box(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    StudyGateCard(
                        title = stringResource(R.string.gate_dictation_title),
                        message = stringResource(R.string.gate_dictation_msg),
                        settings = settings,
                    )
                }
            } else {
                val target = quizBinding
                if (target == null || !quizCurrent(target)) {
                    Column(
                        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.listening_current_unavailable), textAlign = TextAlign.Center)
                        if (showRetry) {
                            Button(onClick = { reopen(request, renderedTab) }) { Text(stringResource(R.string.search_retry)) }
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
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
                    .verticalScroll(rememberScrollState())
                    .responsiveWidth(maxWidth = 600.dp)
                    .padding(20.dp),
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
                        if (manualListeningAudioUnavailable) {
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
                            TextButton(
                                enabled = manualListeningAvailable && requestedClip == null,
                                onClick = { control(renderedBinding, renderedGeneration, ManualListeningCommand.PLAY_MEANING) },
                            ) { Text(stringResource(R.string.loc_learning_play_meaning)) }
                        } else {
                            TextButton(
                                enabled = manualListeningAvailable,
                                onClick = { control(renderedBinding, renderedGeneration, ManualListeningCommand.REVEAL) },
                            ) { Text(stringResource(R.string.loc_learning_show_meaning)) }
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
                        onClick = { control(renderedBinding, renderedGeneration, ManualListeningCommand.RATE) },
                        enabled = manualListeningAvailable,
                        leadingIcon = { Icon(Icons.Filled.SlowMotionVideo, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.detail_slow_audio)) },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { control(renderedBinding, renderedGeneration, ManualListeningCommand.PREVIOUS) },
                            enabled = manualListeningAvailable && currentIndex > 0,
                        ) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.listening_previous_card), modifier = Modifier.size(34.dp))
                        }
                        Button(
                            enabled = manualListeningAvailable,
                            onClick = { control(renderedBinding, renderedGeneration,
                                if (requestedClip != null) ManualListeningCommand.STOP else ManualListeningCommand.PLAY_WORD) },
                        ) {
                            Icon(
                                if (requestedClip != null) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                contentDescription = stringResource(
                                    if (requestedClip != null) R.string.loc_learning_stop_audio else R.string.listening_play_audio,
                                ),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        IconButton(
                            onClick = { control(renderedBinding, renderedGeneration, ManualListeningCommand.NEXT) },
                            enabled = manualListeningAvailable && currentIndex < cards.lastIndex,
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
