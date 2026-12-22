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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.ui.components.StudyGateCard
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker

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

private class HandsFreeBinding(
    val visit: Any,
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val session: MediaSession,
)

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
    val speaker = rememberTtsSpeaker()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val dictationUnlocked = StudyAccessPolicy.isStudyUnlimited || plusActive
    val lifecycleOwner = LocalLifecycleOwner.current
    val neutralMediaTitle = stringResource(R.string.listening_mode_title)

    var selectedTab by remember { mutableStateOf(ListeningModeTab.HANDS_FREE) }
    var studyMode by remember { mutableStateOf(DictionaryMode.TJ_EN) }
    var deckOwner by remember(settings, dictionary) { mutableStateOf<PracticeOwnership?>(null) }
    var deckFrame by remember(settings, dictionary) { mutableStateOf<PracticePresentation?>(null) }

    // The deck is still local. Hands-Free may speak only the exact owner/mode captured
    // before loading; a transition during loading must not authorize the old deck.
    val deck by produceState<List<WordCardCandidate>?>(initialValue = null, settings, dictionary) {
        deckOwner = null
        deckFrame = null
        val mode = settings.studyMode.first()
        studyMode = mode
        val owner = settings.generalLearningOwnership.first()?.takeIf { it.mode == mode }
        val frame = settings.practicePresentation.value
        val cards = dictionary.learningCandidates(topic = null, mode = mode, limit = 25)
        if (owner != null && frame.allows(owner)) {
            settings.withCurrentGeneralLearningOwnership(owner) { committed ->
                if (committed == owner && settings.practicePresentation.value === frame && frame.allows(owner)) {
                    deckOwner = owner
                    deckFrame = frame
                }
            }
        }
        value = cards
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var slowMode by remember { mutableStateOf(false) }
    var showMeaning by remember { mutableStateOf(false) }
    val cards = deck.orEmpty()
    val latestCards by rememberUpdatedState(cards)
    val card = cards.getOrNull(currentIndex)

    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val renderedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val fence = remember(settings, dictionary, lifecycleOwner, speaker) { HandsFreeVisitFence() }
    var binding by remember(fence) { mutableStateOf<HandsFreeBinding?>(null) }
    var playbackGeneration by remember(fence) { mutableStateOf<Any?>(null) }
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    fun isCurrent(target: HandsFreeBinding): Boolean = fence.allows(
        visit = target.visit,
        mounted = binding === target && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        handsFree = selectedTab == ListeningModeTab.HANDS_FREE,
        ownerCurrent = deckOwner == target.owner && deckFrame === target.frame &&
            observedOwner == target.owner &&
            settings.practicePresentation.value === target.frame && target.frame.allows(target.owner),
        hasCard = latestCards.getOrNull(currentIndex) != null,
    )

    fun retire(target: HandsFreeBinding?) {
        if (target == null || !fence.retire(target.visit)) return
        // Synchronous revocation precedes stopping/disabling the session. Old queued
        // callbacks and cleanup cannot touch a newer visit or the quiz's audio.
        target.session.isActive = false
        playbackGeneration = null
        isPlaying = false
        showMeaning = false
        speaker.stop()
    }

    fun control(target: HandsFreeBinding?, expectedGeneration: Any?, command: HandsFreeCommand) {
        if (target == null || expectedGeneration == null) return
        fun eligible() = isCurrent(target) && fence.allowsPlayback(target.visit, expectedGeneration)
        if (!eligible()) return
        scope.launch {
            val admitted = settings.withCurrentGeneralLearningOwnership(target.owner) { current ->
                if (current != target.owner || !eligible()) return@withCurrentGeneralLearningOwnership
                val index = currentIndex
                val lastIndex = latestCards.lastIndex
                // A no-op button must not interrupt the current pronunciation.
                if ((command == HandsFreeCommand.NEXT && index >= lastIndex) ||
                    (command == HandsFreeCommand.PREVIOUS && index <= 0) ||
                    (command == HandsFreeCommand.PLAY && isPlaying) ||
                    (command == HandsFreeCommand.PAUSE && !isPlaying)) {
                    return@withCurrentGeneralLearningOwnership
                }
                playbackGeneration = fence.invalidatePlayback(target.visit)
                speaker.stop()
                showMeaning = false
                when (command) {
                    HandsFreeCommand.PLAY -> isPlaying = true
                    HandsFreeCommand.PAUSE -> isPlaying = false
                    HandsFreeCommand.TOGGLE -> isPlaying = !isPlaying
                    HandsFreeCommand.NEXT -> currentIndex++
                    HandsFreeCommand.PREVIOUS -> currentIndex--
                    HandsFreeCommand.RATE -> slowMode = !slowMode
                }
            }
            if (!admitted && fence.allowsPlayback(target.visit, expectedGeneration)) retire(target)
        }
    }

    DisposableEffect(lifecycleOwner, fence) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!resumed) retire(binding)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            retire(binding)
        }
    }

    val eligibleOwner = deckOwner?.takeIf {
        deckFrame != null && deckFrame === renderedFrame &&
            settings.practicePresentation.value === renderedFrame && renderedFrame.allows(it) &&
            observedOwner == it && resumed && selectedTab == ListeningModeTab.HANDS_FREE && card != null
    }

    // Keep a separate inactive-at-construction MediaSession per admitted mounted tab.
    // Retiring the visit is independent of when Android delivers old queued callbacks.
    DisposableEffect(context, eligibleOwner, renderedFrame, fence) {
        if (eligibleOwner == null) {
            onDispose { }
        } else {
            retire(binding)
            val session = MediaSession(context, "JahonListeningSession").apply { isActive = false }
            val target = HandsFreeBinding(fence.open(), eligibleOwner, renderedFrame, session)
            binding = target
            playbackGeneration = fence.playback(target.visit)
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
    LaunchedEffect(settings, binding, observedOwner) {
        val target = binding ?: return@LaunchedEffect
        if (!isCurrent(target)) retire(target)
    }

    LaunchedEffect(binding, playbackGeneration, card, isPlaying, neutralMediaTitle) {
        val target = binding ?: return@LaunchedEffect
        val generation = playbackGeneration ?: return@LaunchedEffect
        fun eligible() = isCurrent(target) && fence.allowsPlayback(target.visit, generation)
        if (!eligible()) return@LaunchedEffect
        val admitted = settings.withCurrentGeneralLearningOwnership(target.owner) { current ->
            if (current != target.owner || !eligible()) return@withCurrentGeneralLearningOwnership
            target.session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, neutralMediaTitle)
                    .build(),
            )
            val stateCode = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            target.session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or
                            PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                    )
                    .setState(stateCode, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (isPlaying) 1f else 0f)
                    .build(),
            )
            target.session.isActive = true
        }
        if (!admitted && fence.allowsPlayback(target.visit, generation)) retire(target)
    }

    // Hands-Free playback loop. The old owner, card or playback generation cannot speak
    // or advance after a pause, skip, owner transition, disposal or switch to the quiz.
    LaunchedEffect(binding, playbackGeneration, card, currentIndex, isPlaying, slowMode, speaker.isReady) {
        val target = binding ?: return@LaunchedEffect
        val generation = playbackGeneration ?: return@LaunchedEffect
        val spokenCard = card ?: return@LaunchedEffect
        val index = currentIndex
        fun eligible() = isCurrent(target) && isPlaying && currentIndex == index &&
            latestCards.getOrNull(index) === spokenCard &&
            fence.allowsPlayback(target.visit, generation)

        suspend fun playbackStep(action: () -> Unit): Boolean {
            if (!eligible()) return false
            var performed = false
            val admitted = settings.withCurrentGeneralLearningOwnership(target.owner) { current ->
                if (current == target.owner && eligible()) {
                    action()
                    performed = true
                }
            }
            if (!admitted && fence.allowsPlayback(target.visit, generation)) retire(target)
            return performed
        }

        val rate = if (slowMode) 0.65f else 1.0f
        if (!playbackStep {
                showMeaning = false
                if (speaker.canSpeak(spokenCard.language, spokenCard.headword)) {
                    speaker.speak(spokenCard.headword, spokenCard.language, rate, "listen_w_${spokenCard.entryId}")
                }
            }) return@LaunchedEffect
        delay(2800L)
        if (!playbackStep {
                showMeaning = true
                val partnerLang = target.owner.mode.translationTarget(spokenCard.language)
                if (speaker.canSpeak(partnerLang, spokenCard.preview)) {
                    speaker.speak(spokenCard.preview, partnerLang, rate, "listen_m_${spokenCard.entryId}")
                }
            }) return@LaunchedEffect
        delay(2800L)
        playbackStep {
            playbackGeneration = fence.invalidatePlayback(target.visit)
            speaker.stop()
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
                        IconButton(onClick = { retire(binding); isPlaying = false; onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                )
                SecondaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                    Tab(
                        selected = selectedTab == ListeningModeTab.HANDS_FREE,
                        onClick = {
                            if (selectedTab != ListeningModeTab.HANDS_FREE) {
                                speaker.stop()
                                selectedTab = ListeningModeTab.HANDS_FREE
                            }
                        },
                        text = { Text("Hands-Free") },
                        icon = { Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    Tab(
                        selected = selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ,
                        onClick = {
                            retire(binding)
                            isPlaying = false
                            selectedTab = ListeningModeTab.FILL_IN_BLANK_QUIZ
                        },
                        text = { Text("Fill in Blank") },
                        icon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        },
    ) { padding ->
        if (deck == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (card == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.study_done_title), style = MaterialTheme.typography.titleLarge)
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
            Box(Modifier.fillMaxSize().padding(padding)) {
                ListeningQuizCard(
                    card = card,
                    speaker = speaker,
                    studyMode = studyMode,
                    audioCatalog = audioCatalog,
                    onAnswerEvaluated = { isCorrect, isAppeal ->
                        scope.launch {
                            if (isAppeal) {
                                userData.recordAppealCorrection(
                                    card = card,
                                    skill = LearningSkill.LISTENING,
                                )
                            } else {
                                userData.recordGameReview(
                                    card = card,
                                    isCorrect = isCorrect,
                                    usedHintOrNearMiss = false,
                                    responseMs = 2000L,
                                    wasRetriedInRound = false,
                                    skill = LearningSkill.LISTENING,
                                )
                            }
                        }
                    },
                    onNext = {
                        if (currentIndex < cards.lastIndex) {
                            currentIndex += 1
                        } else {
                            onBack()
                        }
                    },
                )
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
                        if (showMeaning) {
                            Text(
                                text = card.preview,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Text(
                                text = "Think for 3 seconds…",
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
