package com.shohlabs.langlearn.ui.study

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.WindowHeightClass
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.School
import com.shohlabs.langlearn.ui.responsive.AssistChip
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.localizedTopicName
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlin.math.max
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicReference
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.QualifiedDictionaryEntryProof
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.admitsClassicStudyRows
import com.shohlabs.langlearn.data.user.isValidClassicStudySchedule
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.WordIllustration

data class StudyCard(
    val entryId: Long,
    val language: Language,
    val headword: String,
    val preview: String,
    val imageKey: String? = null,
)

/** Process-local round identities; deck A→B→A never reuses authority. */
internal class ClassicStudyVisit {
    private val token = AtomicReference<Any?>(Any())
    fun current(): Any? = token.get()
    fun next(expected: Any): Any? {
        val replacement = Any()
        return replacement.takeIf { token.compareAndSet(expected, replacement) }
    }
    fun allows(expected: Any): Boolean = token.get() === expected
    fun revoke() { token.set(null) }
}

/** UI-only state: an ambiguous write/proof failure never becomes durable credit
 * and cannot return to the writer in the same round. */
internal data class ClassicStudyRecovery(
    val phase: Phase = Phase.ACTIVE,
    val confirmedCount: Int = 0,
    val localCount: Int = 0,
) {
    enum class Phase { ACTIVE, SAVE_UNCONFIRMED, PROOF_UNAVAILABLE, LOCAL_ONLY }
    val mayWrite: Boolean get() = phase == Phase.ACTIVE
    val awaitingChoice: Boolean get() = phase == Phase.SAVE_UNCONFIRMED || phase == Phase.PROOF_UNAVAILABLE
    val localOnly: Boolean get() = phase == Phase.LOCAL_ONLY
    fun confirmed(): ClassicStudyRecovery =
        if (mayWrite) copy(confirmedCount = confirmedCount + 1) else this
    fun saveUnconfirmed(): ClassicStudyRecovery =
        if (mayWrite) copy(phase = Phase.SAVE_UNCONFIRMED) else this
    fun proofUnavailable(): ClassicStudyRecovery =
        if (mayWrite) copy(phase = Phase.PROOF_UNAVAILABLE) else this
    fun continueLocally(): ClassicStudyRecovery =
        if (awaitingChoice) copy(phase = Phase.LOCAL_ONLY) else this
    fun localReview(): ClassicStudyRecovery =
        if (localOnly) copy(localCount = localCount + 1) else this
}

internal fun classicStudyActionAdmitted(expected: ClassicStudyRecovery, actual: ClassicStudyRecovery,
                                        sameRound: Boolean, sameIndex: Boolean, visitCurrent: Boolean,
                                        mountCurrent: Boolean, writerPending: Boolean, failed: Boolean): Boolean =
    expected === actual && sameRound && sameIndex && visitCurrent && mountCurrent && !writerPending && !failed

internal fun classicStudyRouteMatches(originalDictionary: Any, currentDictionary: Any,
                                      originalRepository: Any, currentRepository: Any,
                                      originalSettings: Any, currentSettings: Any): Boolean =
    originalDictionary === currentDictionary && originalRepository === currentRepository && originalSettings === currentSettings

internal fun classicStudyMountMatches(originalOwner: Any, currentOwner: Any,
                                      originalFrame: Any, currentFrame: Any,
                                      originalWitness: Any, currentWitness: Any): Boolean =
    originalOwner == currentOwner && originalFrame === currentFrame && originalWitness === currentWitness

internal fun classicStudyCanReopen(retiredByLifecycle: Boolean, visitRetired: Boolean,
                                   writerPending: Boolean, exactMountCurrent: Boolean,
                                   ordinaryRound: Boolean): Boolean =
    retiredByLifecycle && visitRetired && !writerPending && exactMountCurrent && ordinaryRound

private data class ClassicStudyMount(
    val receipt: LearnOwnerReceipt,
    val frame: PracticePresentation,
    val witness: Any,
)
private data class ClassicStudyRound(
    val token: Any,
    val mount: ClassicStudyMount,
    val snapshot: WordGameLaunchSnapshot,
    val cards: List<StudyCard>,
)
private data class ClassicStudyProof(val round: ClassicStudyRound, val index: Int, val proof: QualifiedDictionaryEntryProof)

/** Exact base-language saved snapshots only; no first matching translation or fallback preview. */
internal fun classicSavedCards(
    favorites: List<FavoriteEntity>, candidates: List<StudyCard>, mode: DictionaryMode,
): List<StudyCard> {
    val exactRows = favorites.groupBy { it.entryId }.filterValues { it.size == 1 }.mapValues { it.value.single() }
    return candidates.groupBy { it.entryId }.values.mapNotNull { it.singleOrNull() }.filter { card ->
        val saved = exactRows[card.entryId] ?: return@filter false
        admitsClassicStudyRows(saved, null, saved, null, card.entryId, card.language, card.headword, card.preview, mode)
    }
}

private sealed interface StudyDeck {
    data object Frequency : StudyDeck
    data object Illustrated : StudyDeck
    data object Saved : StudyDeck
    data class Topic(val topic: String) : StudyDeck
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    initialTopic: String? = null,
    wordImages: WordImageCatalog = WordImageCatalog.Empty,
    onBack: () -> Unit,
) {
    val owner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val witness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    // This route never adopts a replacement dependency, including one arriving
    // between a fresh-round click and its next composition/load effect.
    val originalDictionary = remember { dictionary }
    val originalRepository = remember { userData }
    val originalSettings = remember { settings }
    val latestDictionary by rememberUpdatedState(dictionary)
    val latestRepository by rememberUpdatedState(userData)
    val latestSettings by rememberUpdatedState(settings)
    fun currentRouteDependencies(): Boolean =
        classicStudyRouteMatches(originalDictionary, latestDictionary, originalRepository, latestRepository,
            originalSettings, latestSettings)
    var restartFence by remember { mutableStateOf<ClassicStudyMount?>(null) }
    var visitEpoch by remember { mutableStateOf(Any()) }
    val renderedVisitEpoch = visitEpoch
    val visit = remember(renderedVisitEpoch) { ClassicStudyVisit() }
    DisposableEffect(visit) { onDispose { visit.revoke() } }
    BackHandler { visit.revoke(); onBack() }
    var roundToken by remember(visit) { mutableStateOf(requireNotNull(visit.current())) }
    var frozenMount by remember(visit) { mutableStateOf(restartFence) }
    val mount = frozenMount
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val attachmentLive = mount?.receipt?.settingsAttachment?.isCurrent?.collectAsStateWithLifecycle()?.value == true
    fun currentMount(candidate: ClassicStudyMount): Boolean =
        currentRouteDependencies() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            candidate.receipt.settingsAttachment.isCurrent.value &&
            settings.practicePresentation.value === candidate.frame &&
            userData.isCurrentReaderLibraryMount(candidate.receipt, candidate.frame, candidate.witness)

    val mode = mount?.receipt?.studyMode ?: owner?.mode ?: DictionaryMode.TJ_EN
    // Topics are an independent read: failure must not cancel the mounted
    // round, and a retired topic callback must never select a successor deck.
    val topicMount = mount
    var topicRetry by remember(dictionary, topicMount, mode) { mutableStateOf(Any()) }
    val topicLoad = remember(dictionary, topicMount, mode, topicRetry) {
        mutableStateOf<LearnTopicsReadState>(LearnTopicsReadState.Loading)
    }
    val latestTopicLoad by rememberUpdatedState(topicLoad)
    fun currentTopicRead(): Boolean = topicMount != null && frozenMount === topicMount &&
        visit.current() != null && currentMount(topicMount) && topicMount.receipt.studyMode == mode &&
        latestTopicLoad === topicLoad
    LaunchedEffect(topicLoad) {
        if (!currentTopicRead()) return@LaunchedEffect
        readLearnTopics(
            read = { dictionary.topics(mode) },
            current = ::currentTopicRead,
            publish = { topicLoad.value = it },
        )
    }
    val topicState = if (currentTopicRead()) topicLoad.value else LearnTopicsReadState.Loading
    val topics = (topicState as? LearnTopicsReadState.Ready)?.topics.orEmpty()
    var selectedDeck by remember(initialTopic, visit) {
        mutableStateOf<StudyDeck>(initialTopic?.let { StudyDeck.Topic(it) } ?: StudyDeck.Frequency)
    }
    var round by remember(visit) { mutableStateOf<ClassicStudyRound?>(null) }
    var currentIndex by remember(visit) { mutableIntStateOf(0) }
    var flipped by remember(visit) { mutableStateOf(false) }
    var recovery by remember(visit) { mutableStateOf(ClassicStudyRecovery()) }
    var gradingCard by remember(visit) { mutableStateOf(false) }
    var failed by remember(visit) { mutableStateOf(false) }
    var retiredByLifecycle by remember(visit) { mutableStateOf(false) }
    var retiredWithPendingWrite by remember(visit) { mutableStateOf(false) }
    var uncertainWrite by remember(visit) { mutableStateOf(false) }
    var loading by remember(visit) { mutableStateOf(true) }
    DisposableEffect(visit, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) {
                resumed = false
                if (visit.current() != null) {
                    retiredByLifecycle = true
                    retiredWithPendingWrite = gradingCard
                }
                visit.revoke()
                failed = true
                round = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var cardPresentedAtMs by remember(visit) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val scope = rememberCoroutineScope()
    val renderedMount = frozenMount
    val renderedOwner = owner
    val renderedFrame = frame
    val renderedWitness = witness
    val generation = roundToken
    val deck = selectedDeck
    fun canReopenFreshRound(): Boolean {
        val original = frozenMount ?: return false
        return classicStudyCanReopen(retiredByLifecycle, visit.current() == null, gradingCard,
            resumed && attachmentLive && renderedOwner == original.receipt.settingsOwner &&
                renderedFrame === original.frame && renderedWitness === original.witness &&
                currentMount(original), recovery.mayWrite && !retiredWithPendingWrite && !uncertainWrite)
    }
    fun changeDeck(next: StudyDeck, restart: Boolean = false) {
        if (gradingCard || failed || !recovery.mayWrite || (!restart && next == selectedDeck)) return
        val mounted = frozenMount ?: return
        if (!currentMount(mounted)) return
        val successor = visit.next(roundToken) ?: return
        round = null
        loading = true
        roundToken = successor
        selectedDeck = next
    }
    LaunchedEffect(visit, generation, deck, renderedOwner, renderedFrame, renderedWitness, attachmentLive, resumed,
        dictionary, userData, settings) {
        if (!resumed || !visit.allows(generation) || failed) return@LaunchedEffect
        if (!currentRouteDependencies()) {
            visit.revoke()
            round = null
            failed = true
            return@LaunchedEffect
        }
        val original = frozenMount
        if (original != null && !currentMount(original)) {
            visit.revoke()
            round = null
            failed = true
            return@LaunchedEffect
        }
        val expected = renderedOwner ?: return@LaunchedEffect
        val physical = renderedWitness ?: return@LaunchedEffect
        if (settings.practicePresentation.value !== renderedFrame || !renderedFrame.allows(expected)) return@LaunchedEffect
        try {
            val mounted = original ?: run {
                val receipt = userData.captureLearnOwnerReceipt(expected) ?: run {
                    if (visit.allows(generation)) { loading = false; failed = true }
                    return@LaunchedEffect
                }
                if (receipt.mountedStore.witness !== physical) return@LaunchedEffect
                ClassicStudyMount(receipt, renderedFrame, physical).also {
                    if (!currentMount(it) || !visit.allows(generation)) return@LaunchedEffect
                    frozenMount = it
                }
            }
            if (!classicStudyMountMatches(mounted.receipt.settingsOwner, expected, mounted.frame, renderedFrame,
                    mounted.witness, physical) || !currentMount(mounted)) return@LaunchedEffect
            if (round?.token === generation) return@LaunchedEffect
            val snapshot = userData.readWordGameLaunchSnapshot(mounted.receipt, includeSaved = true)
            if (snapshot == null || !visit.allows(generation) || !currentMount(mounted)) {
                if (visit.allows(generation)) { loading = false; failed = true }
                return@LaunchedEffect
            }
            val mode = mounted.receipt.studyMode
            val progress = snapshot.rows.flashcards
            val favorites = requireNotNull(snapshot.rows.savedFavorites)
            val now = System.currentTimeMillis()
            val dueMap = progress.associateBy { it.entryId }
            val raw: List<StudyCard> = when (deck) {
                StudyDeck.Frequency -> {
                    val startOffset = snapshot.settings.placementStartOffset
                    dictionary.learningCandidates(
                        topic = null,
                        mode = mode,
                        startOffset = startOffset,
                        limit = 100,
                    ).map {
                        StudyCard(
                            it.entryId,
                            it.language,
                            it.headword,
                            it.preview,
                            wordImages.imageKeyFor(it.language, it.headword),
                        )
                    }
                }

                StudyDeck.Illustrated -> {
                    dictionary.illustratedCandidates(
                        mode = mode,
                        imageCatalog = wordImages,
                        limit = 450,
                    ).mapNotNull { cand ->
                        val key = wordImages.imageKeyFor(cand.language, cand.headword) ?: return@mapNotNull null
                        StudyCard(cand.entryId, cand.language, cand.headword, cand.preview, key)
                    }
                }

                is StudyDeck.Topic -> {
                    dictionary.learningCandidates(topic = deck.topic, mode = mode, limit = 200)
                        .map {
                            StudyCard(
                                it.entryId,
                                it.language,
                                it.headword,
                                it.preview,
                                wordImages.imageKeyFor(it.language, it.headword),
                            )
                        }
                }

                StudyDeck.Saved -> {
                    val resolved = dictionary.learningCandidates(
                        forEntryIds = favorites.map { it.entryId }, mode = mode, canonicalizeToTajik = false,
                    ).map {
                        StudyCard(it.entryId, it.language, it.headword, it.preview,
                            wordImages.imageKeyFor(it.language, it.headword))
                    }
                    classicSavedCards(favorites, resolved, mode)
                }
            }

            val savedMap = favorites.associateBy { it.entryId }
            val indexed = raw.groupBy { it.entryId }.values.mapNotNull { it.singleOrNull() }
                .mapIndexed { index, card -> index to card }
            val activeIndexed = indexed.filter { (_, card) ->
                val favorite = savedMap[card.entryId]
                val existing = dueMap[card.entryId]
                admitsClassicStudyRows(favorite, existing, favorite, existing, card.entryId,
                    card.language, card.headword, card.preview, mode) &&
                    (existing == null || isValidClassicStudySchedule(existing, now))
            }
            val dueOnly = activeIndexed.filter { (_, card) -> (dueMap[card.entryId]?.nextReviewAt ?: 0L) <= now }
            val chosen = if (dueOnly.isEmpty()) activeIndexed else dueOnly
            val newCards = chosen.sortedWith(compareBy({ dueMap[it.second.entryId]?.nextReviewAt ?: 0L }, { it.first }))
                .map { it.second }
            val admitted = userData.withUnchangedWordGameLaunchSnapshot(snapshot, null) {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && visit.allows(generation) &&
                    settings.practicePresentation.value === mounted.frame) {
                    round = ClassicStudyRound(generation, mounted, snapshot, newCards)
                    currentIndex = 0
                    recovery = ClassicStudyRecovery()
                    flipped = false
                    loading = false
                }
            }
            if (!admitted || round?.token !== generation) {
                if (visit.allows(generation)) { failed = true; loading = false }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (visit.allows(generation)) { failed = true; loading = false }
        }
    }

    val displayedRound = round?.takeIf {
        !failed && visit.allows(it.token) && attachmentLive && renderedOwner == it.mount.receipt.settingsOwner &&
            renderedFrame === it.mount.frame && renderedWitness === it.mount.witness && currentMount(it.mount)
    }
    val cards = displayedRound?.cards.orEmpty()
    val displayedIndex = currentIndex
    var qualification by remember(displayedRound, displayedIndex) { mutableStateOf<ClassicStudyProof?>(null) }
    LaunchedEffect(displayedRound, displayedIndex, recovery.phase) {
        if (!recovery.mayWrite) return@LaunchedEffect
        val shown = displayedRound ?: return@LaunchedEffect
        val card = shown.cards.getOrNull(displayedIndex) ?: return@LaunchedEffect
        val proof = try {
            dictionary.qualifyCurrentEntry(card.entryId, shown.mount.receipt.studyMode.partner)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (!visit.allows(shown.token) || !currentMount(shown.mount) ||
            round !== shown || currentIndex != displayedIndex || !recovery.mayWrite) return@LaunchedEffect
        if (proof == null || proof.entry.id != card.entryId || proof.entry.lang != card.language.code ||
            proof.entry.headword != card.headword || proof.preview != card.preview || proof.partnerRelationCount <= 0
        ) {
            recovery = recovery.proofUnavailable()
            return@LaunchedEffect
        }
        qualification = ClassicStudyProof(shown, displayedIndex, proof)
        cardPresentedAtMs = SystemClock.elapsedRealtime()
    }

    val deckTitle = (selectedDeck as? StudyDeck.Topic)?.let {
        stringResource(R.string.study_topic_title, localizedTopicName(it.topic))
    } ?: stringResource(R.string.study_flashcards)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    ReadOnlyStudyLanguageTitle(deckTitle, mode)
                },
                navigationIcon = {
                    IconButton(onClick = { visit.revoke(); onBack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            if (recovery.mayWrite && !failed) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "deck_frequency") {
                    AssistChip(
                        onClick = { changeDeck(StudyDeck.Frequency) },
                        label = {
                            Text(
                                if (selectedDeck == StudyDeck.Frequency) "✓ ${stringResource(R.string.study_most_common)}"
                                else stringResource(R.string.study_most_common),
                            )
                        },
                    )
                }
                if (wordImages.totalMappedWords > 0) {
                    item(key = "deck_illustrated") {
                        AssistChip(
                            onClick = { changeDeck(StudyDeck.Illustrated) },
                            label = {
                                Text(
                                    if (selectedDeck == StudyDeck.Illustrated) "✓ ${stringResource(R.string.study_illustrated)}"
                                    else stringResource(R.string.study_illustrated),
                                )
                            },
                        )
                    }
                }
                item(key = "deck_saved") {
                    AssistChip(
                        onClick = { changeDeck(StudyDeck.Saved) },
                        label = {
                            Text(
                                if (selectedDeck == StudyDeck.Saved) "✓ ${stringResource(R.string.tab_saved)}"
                                else stringResource(R.string.tab_saved),
                            )
                        },
                    )
                }
                if (topicMount != null && currentTopicRead() && topicState == LearnTopicsReadState.Unavailable) {
                    item(key = "deck_topics_retry") {
                        TextButton(onClick = {
                            if (currentTopicRead() && topicLoad.value == LearnTopicsReadState.Unavailable) topicRetry = Any()
                        }) { Text(stringResource(R.string.search_retry)) }
                    }
                }
                items(topics, key = { it.topic }) { topic ->
                    val name = localizedTopicName(topic.topic)
                    val isSelected = selectedDeck == StudyDeck.Topic(topic.topic)
                    AssistChip(
                        onClick = {
                            if (currentTopicRead() && learnTopicOffered(topicLoad.value, topic.topic)) {
                                changeDeck(StudyDeck.Topic(topic.topic))
                            }
                        },
                        label = {
                            Text(if (isSelected) "✓ $name" else name)
                        },
                    )
                }
            }

            if (topicMount != null && currentTopicRead() && topicState == LearnTopicsReadState.Unavailable) {
                Text(stringResource(R.string.learn_topics_unavailable),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
            Spacer(Modifier.height(12.dp))

            when {
                failed || (renderedMount != null && !currentMount(renderedMount)) -> {
                    EmptyState(
                        icon = Icons.Filled.School,
                        title = stringResource(R.string.study_flashcards),
                        message = stringResource(R.string.wordgame_session_unavailable),
                        modifier = Modifier.weight(1f),
                    )
                    if (canReopenFreshRound()) {
                        Button(onClick = {
                            // Only an ordinary, genuinely retired lifecycle visit
                            // with exact original owner and no uncertain write can
                            // open a fresh visit and read fresh owned preimages.
                            if (visitEpoch === renderedVisitEpoch && canReopenFreshRound()) {
                                val original = frozenMount
                                if (original != null) {
                                    restartFence = original
                                    visitEpoch = Any()
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.classic_study_fresh_round))
                        }
                    }
                }
                loading || displayedRound == null -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                recovery.awaitingChoice -> {
                    val shown = requireNotNull(displayedRound)
                    val pending = recovery
                    val index = displayedIndex
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(if (pending.phase == ClassicStudyRecovery.Phase.PROOF_UNAVAILABLE)
                            R.string.classic_study_card_unverified else R.string.classic_study_save_unconfirmed),
                            style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.wordgame_local_no_credit))
                        Text(stringResource(R.string.classic_study_confirmed_count, pending.confirmedCount))
                        Button(
                            enabled = !gradingCard && shown.cards.getOrNull(index) != null,
                            onClick = {
                                if (classicStudyActionAdmitted(pending, recovery, round === shown, currentIndex == index,
                                        visit.allows(shown.token), currentMount(shown.mount), gradingCard, failed) &&
                                    pending.awaitingChoice && shown.cards.getOrNull(index) != null) {
                                    // Skip the ambiguous/unverified card once. Do not
                                    // retry the write or call a grading engine for it.
                                    recovery = pending.continueLocally()
                                    currentIndex += 1
                                    flipped = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.wordgame_local_continue)) }
                        OutlinedButton(onClick = { visit.revoke(); onBack() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.game_done))
                        }
                    }
                }
                cards.isEmpty() -> {
                    EmptyState(
                        icon = Icons.Filled.School,
                        title = stringResource(R.string.study_empty_title),
                        message = stringResource(R.string.study_empty_message),
                    )
                }

                recovery.localOnly && currentIndex >= cards.size -> {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.wordgame_local_finished), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.classic_study_confirmed_count, recovery.confirmedCount))
                        Text(stringResource(R.string.classic_study_local_count, recovery.localCount))
                        Text(stringResource(R.string.wordgame_local_no_credit))
                        Button(onClick = { visit.revoke(); onBack() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.game_done))
                        }
                    }
                }
                currentIndex >= cards.size -> {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.study_done_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.study_done_count, recovery.confirmedCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { changeDeck(selectedDeck, restart = true) },
                        ) { Text(stringResource(R.string.study_restart)) }
                    }
                }

                recovery.mayWrite && qualification == null -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    val shown = requireNotNull(displayedRound)
                    val index = displayedIndex
                    val card = cards[index]
                    val proof = qualification?.takeIf { it.round === shown && it.index == index }?.proof
                    val renderedRecovery = recovery
                    if (renderedRecovery.localOnly) {
                        Text(stringResource(R.string.wordgame_local_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.classic_study_confirmed_count, renderedRecovery.confirmedCount))
                        Text(stringResource(R.string.classic_study_local_count, renderedRecovery.localCount))
                    }
                    LinearProgressIndicator(
                        progress = { (currentIndex.toFloat() / cards.size.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${currentIndex + 1} / ${cards.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))

                    // All inputs use the exact rendered round/index. No advance or
                    // progress confirmation before the actual owned transaction ACK.
                    fun actionCurrent(): Boolean =
                        classicStudyActionAdmitted(renderedRecovery, recovery, round === shown,
                            currentIndex == index, visit.allows(shown.token), currentMount(shown.mount), gradingCard, failed)
                    val grade: (ReviewRating) -> Boolean = { rating ->
                        val exact = actionCurrent()
                        if (exact && renderedRecovery.localOnly) {
                            // No proof, repository call, FSRS grade or benefit write.
                            recovery = renderedRecovery.localReview()
                            currentIndex += 1
                            flipped = false
                            true
                        } else if (exact && renderedRecovery.mayWrite && proof != null) {
                            gradingCard = true
                            val elapsedMs = max(500L, SystemClock.elapsedRealtime() - cardPresentedAtMs)
                            val previous = shown.snapshot.rows.flashcards.singleOrNull { it.entryId == card.entryId }
                            val favorite = shown.snapshot.rows.savedFavorites?.singleOrNull { it.entryId == card.entryId }
                            val current = {
                                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                    shown.mount.receipt.settingsAttachment.isCurrent.value &&
                                    visit.allows(shown.token) && settings.practicePresentation.value === shown.mount.frame &&
                                    recovery === renderedRecovery && round === shown && currentIndex == index &&
                                    currentMount(shown.mount)
                            }
                            scope.launch {
                                try {
                                    val result = userData.reviewFlashcardOwned(
                                        shown.mount.receipt, card.entryId, card.language, card.headword, card.preview,
                                        rating, elapsedMs, proof, favorite, previous, current,
                                    )
                                    var advanced = false
                                    if (result == UserDataRepository.EntryDetailMutationOutcome.Committed) {
                                        userData.withCurrentLearnOwnerReceipt(shown.mount.receipt) {
                                            if (current() && round === shown && currentIndex == index) {
                                                recovery = renderedRecovery.confirmed()
                                                currentIndex += 1
                                                flipped = false
                                                advanced = true
                                            }
                                        }
                                    }
                                    if (!advanced) {
                                        uncertainWrite = true
                                        if (current()) recovery = renderedRecovery.saveUnconfirmed()
                                        else if (visit.allows(shown.token)) failed = true
                                    }
                                } catch (cancelled: CancellationException) {
                                    uncertainWrite = true
                                    if (current()) recovery = renderedRecovery.saveUnconfirmed()
                                    else if (visit.allows(shown.token)) failed = true
                                    throw cancelled
                                } catch (_: Exception) {
                                    uncertainWrite = true
                                    if (current()) recovery = renderedRecovery.saveUnconfirmed()
                                    else if (visit.allows(shown.token)) failed = true
                                } finally {
                                    // This mutable state belongs to the old visit;
                                    // drain it even after lifecycle retirement.
                                    gradingCard = false
                                }
                            }
                            true
                        } else false
                    }

                    val density = LocalDensity.current
                    val thresholdPx = with(density) { SwipeThreshold.toPx() }
                    val flingPx = with(density) { SwipeFlingVelocity.toPx() }
                    // Keyed by entryId so the next card always starts centred.
                    val dragOffset = remember(shown.token, index) { Animatable(0f) }
                    var flyingOut by remember(shown.token, index) { mutableStateOf(false) }
                    val swipe: (Boolean) -> Unit = { right ->
                        if (!flyingOut && actionCurrent()) {
                            flyingOut = true
                            grade(if (right) ReviewRating.GOOD else ReviewRating.AGAIN)
                            scope.launch {
                                dragOffset.animateTo(0f, spring(dampingRatio = 0.7f))
                                flyingOut = false
                            }
                        }
                    }
                    val goodLabel = stringResource(R.string.study_good)
                    val againLabel = stringResource(R.string.study_again)

                    AppCard(
                        cornerRadius = 20.dp,
                        onClick = { if (!flyingOut && actionCurrent()) flipped = !flipped },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .graphicsLayer {
                                translationX = dragOffset.value
                                rotationZ = dragOffset.value / density.density / 25f
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            }
                            .pointerInput(shown.token, index) {
                                val tracker = VelocityTracker()
                                detectHorizontalDragGestures(
                                    onDragStart = { tracker.resetTracking() },
                                    onDragCancel = {
                                        if (!flyingOut) scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.7f)) }
                                    },
                                    onDragEnd = {
                                        if (!flyingOut) {
                                            val x = dragOffset.value
                                            val vx = tracker.calculateVelocity().x
                                            when {
                                                abs(x) > thresholdPx -> swipe(x > 0)
                                                abs(vx) > flingPx && sign(vx) == sign(x) -> swipe(vx > 0)
                                                else -> scope.launch {
                                                    dragOffset.animateTo(0f, spring(dampingRatio = 0.7f))
                                                }
                                            }
                                        }
                                    },
                                ) { change, dx ->
                                    if (!flyingOut) {
                                        change.consume()
                                        val next = dragOffset.value + dx
                                        // Track our own accumulated offset: the layer moves under the finger.
                                        tracker.addPosition(change.uptimeMillis, Offset(next, 0f))
                                        scope.launch { dragOffset.snapTo(next) }
                                    }
                                }
                            }
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction(goodLabel) { grade(ReviewRating.GOOD) },
                                    CustomAccessibilityAction(againLabel) { grade(ReviewRating.AGAIN) },
                                )
                            },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            SwipeStamp(offsetPx = dragOffset.value, thresholdPx = thresholdPx)
                            val layout = LocalResponsiveLayout.current
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val imageKey = card.imageKey
                                if (imageKey != null && (selectedDeck == StudyDeck.Illustrated || flipped)) {
                                    val illSize = when {
                                        layout.heightClass == WindowHeightClass.COMPACT -> 96.dp
                                        selectedDeck == StudyDeck.Illustrated -> 140.dp
                                        else -> 112.dp
                                    }
                                    WordIllustration(
                                        imageKey = imageKey,
                                        contentDescription = card.headword,
                                        size = illSize,
                                        cornerRadius = 18.dp,
                                    )
                                }
                                LanguageTag(card.language)
                                Text(
                                    text = card.headword,
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                )
                                if (card.language == Language.TAJIK) {
                                    val latin = TajikTransliterator.toLatin(card.headword)
                                    if (latin.isNotEmpty()) {
                                        Text(
                                            text = "/$latin/",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                                if (flipped) {
                                    Text(
                                        text = card.preview.ifEmpty { "—" },
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.study_tap_to_reveal),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.study_swipe_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))

                    if (!flipped) {
                        Button(
                            onClick = { if (!flyingOut && actionCurrent()) flipped = true },
                            enabled = !flyingOut && actionCurrent(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.study_reveal)) }
                    } else {
                        val gradeIfIdle: (ReviewRating) -> Unit = { if (!flyingOut && !gradingCard) grade(it) }
                        val gradePadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { gradeIfIdle(ReviewRating.AGAIN) },
                                enabled = !flyingOut && actionCurrent() && (renderedRecovery.localOnly || proof != null),
                                modifier = Modifier.weight(1f),
                                contentPadding = gradePadding,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) { Text(stringResource(R.string.study_again)) }
                            FilledTonalButton(
                                onClick = { gradeIfIdle(ReviewRating.GOOD) },
                                enabled = !flyingOut && actionCurrent() && (renderedRecovery.localOnly || proof != null),
                                modifier = Modifier.weight(1f),
                                contentPadding = gradePadding,
                            ) { Text(stringResource(R.string.study_good)) }
                            Button(
                                onClick = { gradeIfIdle(ReviewRating.EASY) },
                                enabled = !flyingOut && actionCurrent() && (renderedRecovery.localOnly || proof != null),
                                modifier = Modifier.weight(1f),
                                contentPadding = gradePadding,
                            ) { Text(stringResource(R.string.study_easy)) }
                        }
                    }
                }
            }
        }
    }
}

/** Horizontal distance after which releasing the card counts as a swipe (iOS: 110 pt). */
private val SwipeThreshold = 110.dp

/** A fast fling in the drag's direction also counts as a swipe. */
private val SwipeFlingVelocity = 800.dp

/** "Good" / "Again" stamp that fades in while the card is dragged (iOS `swipeHint`). */
@Composable
private fun BoxScope.SwipeStamp(offsetPx: Float, thresholdPx: Float) {
    if (offsetPx == 0f) return
    val right = offsetPx > 0
    val color = if (right) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val label = stringResource(if (right) R.string.study_good else R.string.study_again)
    Text(
        text = label.uppercase(),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Black,
        color = color,
        modifier = Modifier
            .align(if (right) Alignment.TopStart else Alignment.TopEnd)
            .graphicsLayer {
                alpha = min(1f, abs(offsetPx) / thresholdPx)
                rotationZ = if (right) -12f else 12f
            }
            .border(3.dp, color, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clearAndSetSemantics { },
    )
}
