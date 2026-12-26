package com.shohlabs.langlearn.ui.study

import android.widget.Toast
import androidx.compose.foundation.clickable
import com.shohlabs.langlearn.data.user.toSavedWordSnapshot
import com.shohlabs.langlearn.ui.mywords.SavedWordSnapshotDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.ui.mywords.QualifiedSavedSnapshotsScreen
import com.shohlabs.langlearn.ui.mywords.QualifiedSavedSnapshotPage
import com.shohlabs.langlearn.ui.mywords.QualifiedSavedPresentationAdmission
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.queueCardPreservingSchedule
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import com.shohlabs.langlearn.ui.components.keyboardDismissExempt
import kotlin.math.roundToInt

enum class VocabFilter {
    ALL,
    DUE,
    WEAK,
    LEARNING,
    MASTERED,
    KNOWN,
}

/** Stored rows are displayed as stored; a legacy numeric ID is not authority
 * to reinterpret their meaning against the current dictionary. */
internal fun vocabularyRowsMatch(rendered: List<FlashcardEntity>, observed: List<FlashcardEntity>): Boolean =
    rendered.size == observed.size && rendered.all { it.entryId > 0L } &&
        rendered.map { it.entryId }.distinct().size == rendered.size &&
        observed.map { it.entryId }.distinct().size == observed.size &&
        rendered.toSet() == observed.toSet()

internal fun vocabularyIsKnown(card: FlashcardEntity): Boolean =
    card.isSuspended == 0 && card.isKnownSkipped

internal fun vocabularyIsMastered(card: FlashcardEntity): Boolean =
    card.isSuspended == 0 && !card.isKnownSkipped && card.masteryStage == 4

internal fun vocabularyCanConfirmPractice(card: FlashcardEntity, mode: DictionaryMode): Boolean =
    card.entryId > 0L && card.lang == mode.base.code && card.headword.isNotBlank() &&
        card.preview.isNotBlank() && card.isSuspended == 0 && !card.isKnownSkipped &&
        card.vocabState != VocabState.KNOWN.code && card.vocabState != VocabState.SUSPENDED.code &&
        card.masteryStage in 0..4 &&
        card.stabilityDays.isFinite() && card.stabilityDays >= 0 &&
        VocabState.entries.any { it.code == card.vocabState }

/** G4 intentionally preserves every existing row, including known/suspended.
 * A current active row can be confirmed as already available; this is a
 * read-only confirmation, NOT a requeue, restoration, reset or new card. */
internal fun vocabularyConfirmExisting(
    rendered: FlashcardEntity, persisted: FlashcardEntity?, mode: DictionaryMode, nowMs: Long,
): FlashcardEntity? {
    if (persisted != rendered || !vocabularyCanConfirmPractice(rendered, mode) || nowMs <= 0L) return null
    return queueCardPreservingSchedule(
        existing = persisted, entryId = rendered.entryId, language = mode.base,
        headword = rendered.headword, preview = rendered.preview, nowMs = nowMs,
    ).takeIf { it == persisted }
}

private enum class VocabularyReviewOutcome { Confirmed, Denied, Unknown }

/** One physical lookup per screen composition, even when visit/owner changes.
 * Revoking a visit invalidates publication but never frees an in-flight read. */
internal class VocabularyDetailReadGate {
    var pending by mutableStateOf<Any?>(null)
        private set

    fun begin(): Any? = if (pending == null) Any().also { pending = it } else null
    fun owns(request: Any): Boolean = pending === request
    fun finish(request: Any) {
        if (owns(request)) pending = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VocabularyListScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onEntryClick: (Long) -> Unit,
    practiceSnapshot: WordGameLaunchSnapshot?,
    onDrillWeak: (WordGameLaunchSnapshot) -> Unit,
) {
    val signalRows by userData.flashcards.collectAsStateWithLifecycle(initialValue = null)
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val observedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val frame = observedFrame
    val owner = observedOwner
    val witness = observedWitness
    val receipt = practiceSnapshot?.receipt
    val submittedRows = signalRows
    var activeVisit by remember(userData, settings, lifecycle, receipt, frame, witness, owner) {
        mutableStateOf<WordGameLaunchOperation?>(null)
    }
    DisposableEffect(userData, settings, lifecycle, receipt, frame, witness, owner) {
        fun retire() {
            activeVisit?.revoke()
            activeVisit = null
        }
        fun mount() {
            retire()
            if (lifecycle.currentState == Lifecycle.State.RESUMED) activeVisit = WordGameLaunchOperation()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mount()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retire()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (activeVisit == null) mount()
        onDispose {
            lifecycle.removeObserver(observer)
            retire()
        }
    }
    val visit = activeVisit

    fun sourceCurrent(snapshot: WordGameLaunchSnapshot, expectedVisit: WordGameLaunchOperation): Boolean =
        activeVisit === expectedVisit && expectedVisit.isActive() &&
            lifecycle.currentState == Lifecycle.State.RESUMED &&
            snapshot.receipt === receipt && snapshot.settings.owner == owner &&
            snapshot.settings.owner.mode == studyMode && witness != null &&
            userData.isCurrentReaderLibraryMount(snapshot.receipt, frame, witness)

    // The ambient stream is only a readiness signal. Never render its rows,
    // reuse an old snapshot for another physical activation, or resolve IDs.
    val renderedPractice = practiceSnapshot?.takeIf { snapshot ->
        visit != null && sourceCurrent(snapshot, visit) && submittedRows != null &&
            vocabularyRowsMatch(snapshot.rows.flashcards, submittedRows)
    }
    val flashcards = renderedPractice?.rows?.flashcards.orEmpty()
    var filter by remember(receipt, frame, witness) { mutableStateOf(VocabFilter.ALL) }
    var search by remember(receipt, frame, witness) { mutableStateOf("") }
    var busy by remember(visit) { mutableStateOf(emptySet<Long>()) }
    var uncertain by remember(visit) { mutableStateOf(emptySet<Long>()) }
    var selectedDetail by remember(visit, receipt) { mutableStateOf<FlashcardEntity?>(null) }
    val detailReads = remember { VocabularyDetailReadGate() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val now = System.currentTimeMillis()

    fun isDue(c: FlashcardEntity): Boolean =
        c.isSuspended == 0 && !c.isKnownSkipped &&
            c.lastReviewedAt?.let { it > 0L && it <= now } == true && c.nextReviewAt <= now

    fun isWeak(c: FlashcardEntity): Boolean =
        c.isSuspended == 0 && !c.isKnownSkipped &&
            (c.lapses > 0 || (c.lastReviewedAt?.let { it > 0L && it <= now } == true && c.masteryStage <= 1) ||
                c.stabilityDays.isFinite() && c.stabilityDays < 2.0)

    fun isMastered(c: FlashcardEntity): Boolean = vocabularyIsMastered(c)
    fun isKnown(c: FlashcardEntity): Boolean = vocabularyIsKnown(c)

    fun isLearning(c: FlashcardEntity): Boolean =
        c.isSuspended == 0 && !isKnown(c) && !isMastered(c) &&
            (c.lastReviewedAt?.let { it > 0L && it <= now } == true ||
                c.stabilityDays.isFinite() && c.stabilityDays > 0.0)

    fun confirmStoredCard(card: FlashcardEntity, snapshot: WordGameLaunchSnapshot,
                        expectedVisit: WordGameLaunchOperation) {
        if (!sourceCurrent(snapshot, expectedVisit) ||
            snapshot.rows.flashcards.singleOrNull { it.entryId == card.entryId } != card ||
            !vocabularyCanConfirmPractice(card, snapshot.receipt.studyMode) ||
            card.entryId in busy || card.entryId in uncertain
        ) return
        busy = busy + card.entryId
        scope.launch {
            try {
                if (!sourceCurrent(snapshot, expectedVisit)) return@launch
                val outcome = try {
                    userData.withOwnedWordGameTransaction<VocabularyReviewOutcome>(snapshot.receipt) { db ->
                        if (!expectedVisit.isActive()) return@withOwnedWordGameTransaction VocabularyReviewOutcome.Denied
                        val dao = db.flashcards()
                        val stored = dao.get(card.entryId)
                        val confirmed = vocabularyConfirmExisting(card, stored, snapshot.receipt.studyMode,
                            System.currentTimeMillis())
                            ?: return@withOwnedWordGameTransaction VocabularyReviewOutcome.Denied
                        check(expectedVisit.isActive())
                        // No DAO mutation: G4's existing-row queue result
                        // is identical. Confirm the same stored active row.
                        check(dao.get(card.entryId) == confirmed && expectedVisit.isActive())
                        VocabularyReviewOutcome.Confirmed
                    } ?: VocabularyReviewOutcome.Denied
                } catch (cancelled: CancellationException) {
                    uncertain = uncertain + card.entryId
                    throw cancelled // May be an unknown acknowledgement; never retry.
                } catch (_: Exception) {
                    VocabularyReviewOutcome.Unknown
                }
                if (outcome == VocabularyReviewOutcome.Unknown) uncertain = uncertain + card.entryId
                if (!sourceCurrent(snapshot, expectedVisit)) return@launch
                var publish = false
                val ownerCurrent = userData.withCurrentLearnOwnerReceipt(snapshot.receipt) {
                    publish = expectedVisit.isActive()
                }
                if (!ownerCurrent || !publish || !sourceCurrent(snapshot, expectedVisit)) return@launch
                Toast.makeText(context, context.getString(
                    if (outcome == VocabularyReviewOutcome.Confirmed) R.string.vocab_review_schedule_preserved
                    else R.string.wordgame_session_unavailable
                ), Toast.LENGTH_SHORT).show()
            } finally {
                busy = busy - card.entryId
            }
        }
    }

    // A row opens only the stored word/meaning, never a reused numeric dictionary ID.
    // Confirm the exact physical owner and row at the tap, then repeat before display.
    fun openStoredDetail(card: FlashcardEntity, snapshot: WordGameLaunchSnapshot,
                         expectedVisit: WordGameLaunchOperation) {
        if (!sourceCurrent(snapshot, expectedVisit) ||
            snapshot.rows.flashcards.singleOrNull { it.entryId == card.entryId } != card ||
            card.headword.isBlank() || card.lang.isBlank() ||
            !vocabularyRowsMatch(snapshot.rows.flashcards, signalRows.orEmpty())) return
        val request = detailReads.begin() ?: return
        scope.launch {
            try {
                val matches = try {
                    userData.withOwnedWordGameTransaction(snapshot.receipt) { db ->
                        expectedVisit.isActive() && db.flashcards().get(card.entryId) == card &&
                            expectedVisit.isActive()
                    } == true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (sourceCurrent(snapshot, expectedVisit) && detailReads.owns(request) &&
                    vocabularyRowsMatch(snapshot.rows.flashcards, signalRows.orEmpty())) {
                    if (matches) {
                        selectedDetail = card
                    } else {
                        Toast.makeText(
                            context, context.getString(R.string.wordgame_session_unavailable),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            } finally {
                detailReads.finish(request)
            }
        }
    }

    selectedDetail?.let { card ->
        val current = renderedPractice
        if (current != null && visit != null && sourceCurrent(current, visit) &&
            current.rows.flashcards.singleOrNull { it.entryId == card.entryId } == card) {
            SavedWordSnapshotDialog(card.toSavedWordSnapshot(), onDismiss = { selectedDetail = null })
        }
    }

    val counts = remember(flashcards, now) {
        mapOf(
            VocabFilter.ALL to flashcards.size,
            VocabFilter.DUE to flashcards.count(::isDue),
            VocabFilter.WEAK to flashcards.count(::isWeak),
            VocabFilter.LEARNING to flashcards.count(::isLearning),
            VocabFilter.MASTERED to flashcards.count(::isMastered),
            VocabFilter.KNOWN to flashcards.count(::isKnown),
        )
    }

    val filtered = remember(flashcards, filter, search, now) {
        val q = search.trim()
        flashcards.filter { card ->
            val matchesFilter = when (filter) {
                VocabFilter.ALL -> true
                VocabFilter.DUE -> isDue(card)
                VocabFilter.WEAK -> isWeak(card)
                VocabFilter.LEARNING -> isLearning(card)
                VocabFilter.MASTERED -> isMastered(card)
                VocabFilter.KNOWN -> isKnown(card)
            }
            matchesFilter && (q.isEmpty() || card.headword.contains(q, ignoreCase = true) ||
                card.preview.contains(q, ignoreCase = true))
        }.sortedWith(
            compareByDescending<FlashcardEntity> { isWeak(it) }
                .thenBy { it.nextReviewAt }
                .thenBy { it.headword.lowercase() },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { StudyLanguageTitle(stringResource(R.string.vocab_title), settings) },
                navigationIcon = {
                    IconButton(onClick = { activeVisit?.revoke(); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if ((counts[VocabFilter.WEAK] ?: 0) > 0) {
                        TextButton(
                            onClick = {
                                val snapshot = renderedPractice
                                val currentVisit = visit
                                if (snapshot != null && currentVisit != null &&
                                    sourceCurrent(snapshot, currentVisit)
                                ) {
                                    currentVisit.revoke()
                                    onDrillWeak(snapshot)
                                }
                            },
                            enabled = renderedPractice != null && visit != null,
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.vocab_drill_weak))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .responsiveWidth(),
        ) {
            if (renderedPractice != null) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .keyboardDismissExempt(),
                    placeholder = { Text(stringResource(R.string.vocab_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = null)
                            }
                        }
                    },
                    singleLine = true,
                )

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(VocabFilter.entries) { f ->
                        val label = when (f) {
                            VocabFilter.ALL -> stringResource(R.string.vocab_filter_all)
                            VocabFilter.DUE -> stringResource(R.string.vocab_filter_due)
                            VocabFilter.WEAK -> stringResource(R.string.vocab_filter_weak)
                            VocabFilter.LEARNING -> stringResource(R.string.game_learning)
                            VocabFilter.MASTERED -> stringResource(R.string.game_mastered)
                            VocabFilter.KNOWN -> stringResource(R.string.filter_known)
                        }
                        val count = counts[f] ?: 0
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text("$label ($count)") },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
            }

            if (renderedPractice == null) {
                Text(stringResource(R.string.wordgame_session_unavailable),
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (filtered.isEmpty()) {
                val hasCards = flashcards.isNotEmpty()
                val query = search.trim()
                EmptyState(
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    title = stringResource(R.string.vocab_empty_title),
                    message = when {
                        !hasCards -> stringResource(R.string.vocab_empty_desc)
                        query.isNotEmpty() -> stringResource(R.string.no_results_message, query)
                        else -> ""
                    },
                    modifier = Modifier.weight(1f),
                    actionLabel = if (hasCards) stringResource(R.string.vocab_open_browser) else null,
                    onAction = if (hasCards) {
                        {
                            filter = VocabFilter.ALL
                            search = ""
                        }
                    } else null,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(filtered, key = { it.entryId }) { card ->
                        val displayHeadword = card.headword
                        val displayPreview = card.preview
                        val (badgeText, badgeColor) = when {
                            isKnown(card) -> stringResource(R.string.filter_known) to LocalExtendedColors.current.success
                            isMastered(card) -> stringResource(R.string.game_mastered) to LocalExtendedColors.current.success
                            isWeak(card) -> stringResource(R.string.vocab_filter_weak) to MaterialTheme.colorScheme.error
                            isDue(card) -> stringResource(R.string.vocab_due_now) to LocalExtendedColors.current.warning
                            else -> stringResource(R.string.vocab_stage, card.masteryStage) to MaterialTheme.colorScheme.primary
                        }
                        ListItem(
                            modifier = Modifier.fillMaxWidth().clickable(
                                enabled = renderedPractice != null && visit != null && detailReads.pending == null &&
                                    card.headword.isNotBlank() && card.lang.isNotBlank(),
                                onClick = {
                                    val snapshot = renderedPractice
                                    val currentVisit = visit
                                    if (snapshot != null && currentVisit != null)
                                        openStoredDetail(card, snapshot, currentVisit)
                                },
                            ),
                            // Preserve the stored meaning; never navigate on unqualified numeric identity.
                            headlineContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        displayHeadword,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = badgeColor.copy(alpha = 0.14f),
                                    ) {
                                        Text(
                                            badgeText,
                                            color = badgeColor,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (displayPreview.isNotBlank()) {
                                        Text(
                                            displayPreview,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (card.stabilityDays.isFinite() && card.stabilityDays >= 0) {
                                        val stability = card.stabilityDays.roundToInt()
                                        val meta = if (card.lapses > 0) {
                                            stringResource(R.string.vocab_meta_lapses, maxOf(1, stability), card.lapses)
                                        } else {
                                            stringResource(R.string.vocab_meta_interval, maxOf(1, stability))
                                        }
                                        Text(meta, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                            trailingContent = {
                                val snapshot = renderedPractice
                                if (snapshot != null && vocabularyCanConfirmPractice(card, snapshot.receipt.studyMode)) {
                                    IconButton(
                                        onClick = {
                                            val currentVisit = visit
                                            if (currentVisit != null)
                                                confirmStoredCard(card, snapshot, currentVisit)
                                        },
                                        enabled = visit != null &&
                                            card.entryId !in busy && card.entryId !in uncertain,
                                    ) {
                                        Icon(
                                            Icons.Filled.Info,
                                            contentDescription = stringResource(R.string.vocab_review_check),
                                        )
                                    }
                                } else {
                                    Text(
                                        stringResource(R.string.vocab_review_unavailable),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 120.dp),
                                    )
                                }
                            },
                        )
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

/** Explicit future migrated mount only; no numeric entry-link or grade callback. */
@Composable
internal fun VocabularyListScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    qualifiedAdmission: QualifiedSavedPresentationAdmission,
    onBack: () -> Unit,
) {
    QualifiedSavedSnapshotsScreen(QualifiedSavedSnapshotPage.VOCABULARY, userData, dictionary,
        settings, qualifiedAdmission, R.string.vocab_title, onBack = onBack)
}
