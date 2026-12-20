package com.shohlabs.langlearn.ui.study

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.activity.compose.LocalActivity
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.ads.AdsManager
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.StudyAdGateCard
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker

enum class ListeningModeTab {
    HANDS_FREE,
    FILL_IN_BLANK_QUIZ,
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
    val activity = LocalActivity.current
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    var dictationUnlocked by rememberSaveable { mutableStateOf(false) }
    var installId by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        installId = settings.getOrCreateInstallId()
    }

    var selectedTab by remember { mutableStateOf(ListeningModeTab.HANDS_FREE) }
    var studyMode by remember { mutableStateOf(DictionaryMode.TJ_EN) }

    val deck by produceState<List<WordCardCandidate>?>(initialValue = null) {
        val mode = settings.studyMode.first()
        studyMode = mode
        val cards = dictionary.learningCandidates(topic = null, mode = mode, limit = 25)
        value = cards
    }

    val currentIndexState = remember { mutableIntStateOf(0) }
    var currentIndex by currentIndexState
    var isPlaying by remember { mutableStateOf(true) }
    var slowMode by remember { mutableStateOf(false) }
    var showMeaning by remember { mutableStateOf(false) }

    val cards = deck.orEmpty()
    val latestCards by rememberUpdatedState(cards)
    val card = cards.getOrNull(currentIndex)

    val mediaSession = remember(context) {
        MediaSession(context, "ZabonomuzListeningSession").apply {
            isActive = true
        }
    }
    DisposableEffect(mediaSession) {
        mediaSession.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { isPlaying = true }
            override fun onPause() { isPlaying = false }
            override fun onSkipToNext() {
                if (currentIndexState.intValue < latestCards.lastIndex) currentIndexState.intValue += 1
            }
            override fun onSkipToPrevious() {
                if (currentIndexState.intValue > 0) currentIndexState.intValue -= 1
            }
        })
        onDispose {
            mediaSession.isActive = false
            mediaSession.release()
        }
    }
    LaunchedEffect(card, isPlaying, selectedTab) {
        if (selectedTab != ListeningModeTab.HANDS_FREE) return@LaunchedEffect
        val stateCode = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        mediaSession.setPlaybackState(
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
        if (card != null) {
            mediaSession.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, card.headword)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, card.preview)
                    .build(),
            )
        }
    }

    // Hands-Free playback loop
    LaunchedEffect(card, isPlaying, slowMode, speaker.isReady, selectedTab) {
        if (selectedTab != ListeningModeTab.HANDS_FREE || !isPlaying || card == null) return@LaunchedEffect
        showMeaning = false
        val rate = if (slowMode) 0.65f else 1.0f
        if (speaker.canSpeak(card.language, card.headword)) {
            speaker.speak(card.headword, card.language, rate, "listen_w_${card.entryId}")
        }
        delay(2800L)
        if (!isPlaying || selectedTab != ListeningModeTab.HANDS_FREE) return@LaunchedEffect
        showMeaning = true
        val partnerLang = studyMode.translationTarget(card.language)
        if (speaker.canSpeak(partnerLang, card.preview)) {
            speaker.speak(card.preview, partnerLang, rate, "listen_m_${card.entryId}")
        }
        delay(2800L)
        if (!isPlaying || selectedTab != ListeningModeTab.HANDS_FREE) return@LaunchedEffect
        if (currentIndex < cards.lastIndex) {
            currentIndex += 1
        } else {
            isPlaying = false
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = { Text(stringResource(R.string.listening_mode_title), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { isPlaying = false; onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                )
                SecondaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                    Tab(
                        selected = selectedTab == ListeningModeTab.HANDS_FREE,
                        onClick = { selectedTab = ListeningModeTab.HANDS_FREE },
                        text = { Text("Hands-Free") },
                        icon = { Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    Tab(
                        selected = selectedTab == ListeningModeTab.FILL_IN_BLANK_QUIZ,
                        onClick = {
                            selectedTab = ListeningModeTab.FILL_IN_BLANK_QUIZ
                            isPlaying = false
                            speaker.stop()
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
            if (!dictationUnlocked && !activeProfile.isChild) {
                Box(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                    StudyAdGateCard(
                        title = stringResource(R.string.gate_dictation_title),
                        message = stringResource(R.string.gate_dictation_msg),
                        actionLabel = stringResource(R.string.study_gate_continue),
                        isChildProfile = false,
                        onContinue = { dictationUnlocked = true },
                    )
                }
            } else {
            Box(Modifier.fillMaxSize().padding(padding)) {
                ListeningQuizCard(
                    card = card,
                    speaker = speaker,
                    studyMode = studyMode,
                    audioCatalog = audioCatalog,
                    installId = installId,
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
                        } else if (!activeProfile.isChild) {
                            AdsManager.recordFinishedRound()
                            AdsManager.showInterstitialIfDue(activity) { onBack() }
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
                        onClick = { slowMode = !slowMode },
                        leadingIcon = { Icon(Icons.Filled.SlowMotionVideo, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.detail_slow_audio)) },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { if (currentIndex > 0) currentIndex -= 1 },
                            enabled = currentIndex > 0,
                        ) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = null, modifier = Modifier.size(34.dp))
                        }
                        FloatingActionButton(
                            onClick = { isPlaying = !isPlaying },
                            shape = CircleShape,
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    if (currentIndex < cards.lastIndex) currentIndex += 1
                                }
                            },
                            enabled = currentIndex < cards.lastIndex,
                        ) {
                            Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(34.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}
