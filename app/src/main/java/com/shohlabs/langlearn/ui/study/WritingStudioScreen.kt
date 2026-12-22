package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PaidWritingEntitlement
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.WritingAnalysisResult
import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.WritingTrack
import com.shohlabs.langlearn.domain.model.WritingPrompt
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.ui.components.StudyFeatureGateScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Main-thread visit and revision gate. An obsolete completion cannot finish a newer check. */
internal class WritingAdvisoryGate<T> {
    internal class Check<T>(val visit: Any, val revision: Any, val input: T)
    var visit: Any? = null
        private set
    private var revision = Any()
    private var pending: Check<T>? = null

    fun mount(): Any = visit ?: Any().also { visit = it }
    fun unmount() {
        invalidate()
        visit = null
    }

    fun invalidate() {
        revision = Any()
        pending = null
    }

    fun begin(input: T): Check<T>? {
        val mounted = visit ?: return null
        if (pending != null) return null
        revision = Any()
        return Check(mounted, revision, input).also { pending = it }
    }

    fun admits(check: Check<T>, input: T): Boolean =
        pending === check && isCurrent(check, input)

    fun isCurrent(check: Check<T>, input: T): Boolean =
        visit === check.visit && revision === check.revision && check.input == input

    fun finish(check: Check<T>): Boolean {
        if (pending !== check) return false
        pending = null
        return true
    }
}

private data class WritingAdvisoryInput(
    val owner: PracticeOwnership,
    val paid: PaidWritingEntitlement,
    val snapshot: WordGameLaunchSnapshot,
    val track: WritingTrack,
    val prompt: WritingPrompt,
    val draft: String,
    val dueCards: List<FlashcardEntity>,
    val targets: List<String>,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WritingStudioScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenGrammarTopic: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val unlocked = StudyAccessPolicy.isStudyUnlimited || plusActive
    if (!unlocked) {
        StudyFeatureGateScreen(
            title = stringResource(R.string.writing_studio_title),
            message = stringResource(R.string.gate_writing_studio_msg),
            settings = settings,
            onBack = onBack,
            modifier = modifier,
        )
        return
    }
    val entitled by settings.writingEntitlement.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val current = entitled
    if (current == null || settings.practicePresentation.value !== frame || !frame.allows(current.owner)) {
        WritingAdvisoryUnavailable(onBack, modifier)
        return
    }
    // A superseding owner or paid epoch must not inherit the old private draft.
    key(current) {
        AdmittedWritingStudio(current, userData, settings, onOpenGrammarTopic, onBack, modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WritingAdvisoryUnavailable(onBack: () -> Unit, modifier: Modifier, loading: Boolean = false) {
    Scaffold(modifier = modifier, topBar = {
        TopAppBar(title = { Text(stringResource(R.string.writing_studio_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            })
    }) { padding ->
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.padding(padding).padding(16.dp).size(24.dp))
        } else {
            Text(stringResource(R.string.writing_advisory_unavailable), modifier = Modifier.padding(padding).padding(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AdmittedWritingStudio(
    paid: PaidWritingEntitlement,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenGrammarTopic: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val owner = paid.owner
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val gate = remember(paid) { WritingAdvisoryGate<WritingAdvisoryInput>() }
    val livePaid by settings.writingEntitlement.collectAsStateWithLifecycle(initialValue = null)
    val observedRows by remember(userData) {
        userData.observeSavedRows().map { batch ->
            batch?.let { it.origin to it.flashcards.sortedBy(FlashcardEntity::entryId) }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    var visit by remember { mutableStateOf<Any?>(null) }
    var receipt by remember { mutableStateOf<LearnOwnerReceipt?>(null) }
    var captureAttempted by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<WordGameLaunchSnapshot?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var selectedTrack by remember { mutableStateOf(WritingTrack.DUE_WORDS) }
    var promptOffset by remember { mutableIntStateOf(0) }
    // Private editable draft is not restored into a different learner/session.
    var draft by remember { mutableStateOf("") }
    var analysis by remember {
        mutableStateOf<Pair<WritingAdvisoryGate.Check<WritingAdvisoryInput>, WritingAnalysisResult>?>(null)
    }
    var isAnalyzing by remember { mutableStateOf(false) }
    var checkUnavailable by remember { mutableStateOf(false) }
    var analysisJob by remember { mutableStateOf<Job?>(null) }

    fun invalidateCheck() {
        gate.invalidate()
        analysisJob?.cancel()
        analysisJob = null
        isAnalyzing = false
        checkUnavailable = false
        analysis = null
    }
    fun suspendVisit() {
        gate.unmount()
        invalidateCheck()
        visit = null
        snapshot = null
    }
    fun leave() {
        suspendVisit()
        onBack()
    }
    DisposableEffect(lifecycle, gate) {
        fun mountCurrentVisit() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                visit = gate.mount()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mountCurrentVisit()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> suspendVisit()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mountCurrentVisit()
        onDispose {
            suspendVisit()
            lifecycle.removeObserver(observer)
        }
    }
    // The first receipt is captured only for a mounted rendered owner. Once
    // captured, never replace it after a same-ID clear/restore/store switch.
    LaunchedEffect(visit, observedRows?.first, livePaid) {
        val mounted = visit ?: return@LaunchedEffect
        if (observedRows?.first != owner.learner || livePaid != paid) return@LaunchedEffect
        if (captureAttempted) {
            if (receipt == null) unavailable = true
            return@LaunchedEffect
        }
        captureAttempted = true
        val captured = userData.captureLearnOwnerReceipt(owner)
        if (captured == null) {
            if (gate.visit === mounted) unavailable = true
            return@LaunchedEffect
        }
        val admitted = userData.withCurrentPaidWritingOwnerReceipt(captured, paid) {
            if (gate.visit === mounted && livePaid == paid && settings.practicePresentation.value.allows(owner)) {
                receipt = captured
                unavailable = false
            }
        }
        if (!admitted && gate.visit === mounted) unavailable = true
    }
    LaunchedEffect(visit, receipt, observedRows, livePaid) {
        val mounted = visit ?: return@LaunchedEffect
        val captured = receipt ?: return@LaunchedEffect
        if (observedRows?.first != owner.learner || livePaid != paid) {
            invalidateCheck()
            snapshot = null
            return@LaunchedEffect
        }
        val published = userData.withCurrentPaidWritingLaunchSnapshot(captured, paid) { fresh ->
            if (gate.visit === mounted && livePaid == paid && fresh.settings.owner == owner &&
                settings.practicePresentation.value.allows(owner) &&
                observedRows?.second == fresh.rows.flashcards.sortedBy(FlashcardEntity::entryId)
            ) {
                if (snapshot != fresh) invalidateCheck()
                snapshot = fresh
                unavailable = false
            } else if (gate.visit === mounted) {
                invalidateCheck()
                snapshot = null
            }
        }
        if (!published && gate.visit === mounted) {
            invalidateCheck()
            snapshot = null
            unavailable = true
        }
    }
    val admitted = snapshot
    if (visit == null || unavailable || admitted == null || livePaid != paid ||
        observedRows?.first != owner.learner ||
        observedRows?.second != admitted.rows.flashcards.sortedBy(FlashcardEntity::entryId)
    ) {
        WritingAdvisoryUnavailable(::leave, modifier, loading = !unavailable)
        return
    }
    val flashcards = admitted.rows.flashcards

    val promptsForTrack = remember(selectedTrack) {
        WritingAnalyzer.PROMPTS.filter { it.track == selectedTrack }
    }
    val activePrompt = remember(promptsForTrack, promptOffset) {
        promptsForTrack[Math.floorMod(promptOffset, promptsForTrack.size.coerceAtLeast(1))]
    }

    val dueCards = remember(flashcards, selectedTrack, owner.mode) {
        if (selectedTrack != WritingTrack.DUE_WORDS || owner.mode.partner != Language.ENGLISH) emptyList()
        else {
            val now = System.currentTimeMillis()
            val englishEligible = flashcards.filter {
                !it.isKnownSkipped && it.isSuspended == 0 && it.nextReviewAt <= now &&
                    (it.lang == Language.ENGLISH.code ||
                        (it.lang == owner.mode.base.code && it.preview.any { ch -> ch in 'a'..'z' }))
            }
            val prioritized = englishEligible.sortedWith(
                compareBy<com.shohlabs.langlearn.data.user.FlashcardEntity> { it.nextReviewAt }
                    .thenBy { it.stabilityDays },
            )
            prioritized.take(3)
        }
    }

    val targetWords = remember(dueCards, selectedTrack) {
        if (selectedTrack != WritingTrack.DUE_WORDS) emptyList()
        else dueCards.map { card ->
            if (card.lang == Language.ENGLISH.code) card.headword else card.preview.substringBefore(',').substringBefore(';').trim()
        }.map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
            .ifEmpty { listOf("decision", "although", "improve") }
    }

    val liveDraftLower = remember(draft) { draft.lowercase(java.util.Locale.ROOT) }
    fun currentInput(): WritingAdvisoryInput? {
        val latest = snapshot ?: return null
        if (livePaid != paid || gate.visit !== visit || latest.receipt !== receipt ||
            latest.settings.owner != owner || !settings.practicePresentation.value.allows(owner) ||
            observedRows?.first != owner.learner ||
            observedRows?.second != latest.rows.flashcards.sortedBy(FlashcardEntity::entryId)
        ) return null
        // Current prompt/targets from this rendered composition; the exact
        // mutable draft and track/offset are checked again before publication.
        if (activePrompt.track != selectedTrack || promptsForTrack.getOrNull(Math.floorMod(promptOffset, promptsForTrack.size.coerceAtLeast(1))) != activePrompt ||
            latest != admitted
        ) return null
        return WritingAdvisoryInput(owner, paid, latest, selectedTrack, activePrompt, draft, dueCards.toList(), targetWords.toList())
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.writing_studio_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = ::leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WritingTrack.entries.forEach { track ->
                    FilterChip(
                        selected = selectedTrack == track,
                        onClick = {
                            invalidateCheck()
                            selectedTrack = track
                            promptOffset = 0
                        },
                        label = { Text(track.label) },
                    )
                }
            }

            AppCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(activePrompt.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.writing_studio_level_meta, activePrompt.level, activePrompt.minWords, activePrompt.maxWords),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(activePrompt.prompt, style = MaterialTheme.typography.bodyMedium)

                    if (promptsForTrack.size > 1) {
                        TextButton(
                            onClick = {
                                invalidateCheck()
                                promptOffset += 1
                            },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(R.string.writing_studio_switch_prompt))
                        }
                    }

                    if (targetWords.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.writing_advisory_target_words),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            targetWords.forEach { word ->
                                val found = WritingAnalyzer.containsLemmaOrInflection(liveDraftLower, word)
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (found) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ) {
                                    Text(
                                        text = word,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (found) FontWeight.Bold else FontWeight.Medium,
                                        color = if (found) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (activePrompt.suggestedConnectors.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.writing_studio_connectors, activePrompt.suggestedConnectors.joinToString(" · ")),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = {
                    if (draft != it) invalidateCheck()
                    draft = it
                },
                placeholder = {
                    Text(
                        text = stringResource(R.string.writing_studio_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                minLines = 5,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
            )

            val liveWordCount = remember(draft) {
                draft.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.writing_studio_word_count, liveWordCount, activePrompt.minWords),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.isNotEmpty()) {
                    TextButton(onClick = { invalidateCheck(); draft = "" }) {
                        Text(stringResource(R.string.clear))
                    }
                }
            }

            Button(
                enabled = draft.isNotBlank() && !isAnalyzing && currentInput() != null,
                onClick = {
                    val input = currentInput()
                    val check = input?.takeIf { it.draft.isNotBlank() }?.let(gate::begin)
                    if (input != null && check != null) {
                        analysis = null
                        checkUnavailable = false
                        isAnalyzing = true
                        analysisJob = scope.launch {
                            try {
                                // Admit this exact rendered learner and input before
                                // starting local analysis; do not remint a successor.
                                var admittedCheck = false
                                userData.withCurrentPaidWritingOwnerReceipt(input.snapshot.receipt, input.paid) {
                                    val latest = currentInput()
                                    admittedCheck = latest != null && gate.admits(check, latest)
                                }
                                if (!admittedCheck) return@launch
                                val result = WritingAnalyzer.analyzeAsync(
                                    text = input.draft,
                                    targetWords = input.targets,
                                    minWords = input.prompt.minWords,
                                    maxWords = input.prompt.maxWords,
                                )
                                // Re-read the actual same owner/store/rows/settings,
                                // then publish synchronously only the exact visit,
                                // draft revision, track, prompt and target set.
                                userData.withUnchangedPaidWritingSnapshot(input.snapshot, input.paid) {
                                    val latest = currentInput()
                                    if (latest != null && gate.admits(check, latest)) {
                                        analysis = check to result
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // Local advisory check unavailable; no score, reward,
                                // mutation, logging or success indication.
                            } finally {
                                if (gate.finish(check)) {
                                    isAnalyzing = false
                                    checkUnavailable = analysis == null
                                    analysisJob = null
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isAnalyzing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.writing_studio_check_offline))
            }

            if (checkUnavailable && !isAnalyzing) {
                Text(
                    stringResource(R.string.writing_advisory_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            analysis?.takeIf { (check, _) ->
                currentInput()?.let { gate.isCurrent(check, it) } == true
            }?.let { (check, res) ->
                AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.writing_advisory_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.writing_advisory_limits),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val matches = res.usedTargetWords.size + res.missingTargetWords.size
                        if (matches > 0) {
                            Text(
                                stringResource(R.string.writing_advisory_matches, res.usedTargetWords.size, matches),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (res.cohesionMarkersFound.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.writing_advisory_connectors, res.cohesionMarkersFound.joinToString(", ")),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (res.issues.isEmpty()) {
                            Text(
                                stringResource(R.string.writing_advisory_no_patterns),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            Text(stringResource(R.string.writing_studio_suggestions), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            res.issues.forEach { issue ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(R.string.writing_studio_suggestion_item, issue.original, issue.suggestion),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = issue.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val latest = currentInput()
                                                if (latest != null && gate.isCurrent(check, latest)) {
                                                    scope.launch {
                                                        userData.withUnchangedPaidWritingSnapshot(check.input.snapshot, check.input.paid) {
                                                            val current = currentInput()
                                                            if (current != null && gate.isCurrent(check, current)) {
                                                                // Synchronous local navigation under this exact paid/owner
                                                                // callback; no stale action after the fence is released.
                                                                suspendVisit()
                                                                onOpenGrammarTopic(issue.grammarTopicId)
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(stringResource(R.string.writing_studio_review_topic, issue.grammarTopicId))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
