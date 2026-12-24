package com.shohlabs.langlearn.ui.history

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.HistoryDao
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.WordRow

internal enum class HistoryRemovalOutcome { CONFIRMED, UNAVAILABLE, UNCONFIRMED }

/** Exact local row contents, with no normalization or dictionary-ID reinterpretation. */
internal fun historySnapshot(rows: List<HistoryEntity>): List<HistoryEntity>? {
    if (rows.size > HistoryDao.MAX_HISTORY || rows.any { it.entryId <= 0L || it.lookupCount <= 0 } ||
        rows.map { it.entryId }.distinct().size != rows.size) return null
    return rows.sortedBy { it.entryId }
}

/** Only called inside the existing owned Room transaction. Checking after an attempted
 * mutation throws on ambiguity so Room rolls back rather than acknowledging a partial write. */
internal suspend fun applyHistoryRemoval(
    dao: HistoryDao, expected: List<HistoryEntity>, all: Boolean, current: () -> Boolean,
): Boolean {
    val exact = historySnapshot(expected) ?: return false
    if (!current() || exact.isEmpty() || (!all && exact.size != 1)) return false
    if (all) {
        if (historySnapshot(dao.getAll()) != exact || !current()) return false
        dao.clear()
        check(current() && dao.getAll().isEmpty() && current())
    } else {
        val row = exact.single()
        if (dao.get(row.entryId) != row || !current()) return false
        dao.delete(row.entryId)
        check(current() && dao.get(row.entryId) == null && current())
    }
    return true
}

internal suspend fun removeOwnedHistory(
    userData: UserDataRepository, receipt: LearnOwnerReceipt, expected: List<HistoryEntity>,
    all: Boolean, current: () -> Boolean,
): HistoryRemovalOutcome {
    if (!current()) return HistoryRemovalOutcome.UNAVAILABLE
    return try {
        val committed = userData.withOwnedWordGameTransaction(receipt) { database ->
            applyHistoryRemoval(database.history(), expected, all, current)
        }
        if (committed != true) return HistoryRemovalOutcome.UNAVAILABLE
        if (!current()) return HistoryRemovalOutcome.UNCONFIRMED
        // A separate owned read after commit; no inference from a pending or
        // newer row, and no false success after owner retirement.
        val absent = userData.withOwnedWordGameTransaction(receipt) { database ->
            if (!current()) false else if (all) database.history().getAll().isEmpty() && current()
            else expected.size == 1 && database.history().get(expected.single().entryId) == null && current()
        } == true
        if (absent && current()) HistoryRemovalOutcome.CONFIRMED else HistoryRemovalOutcome.UNCONFIRMED
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // A thrown commit or lost acknowledgement is not proof of rollback.
        HistoryRemovalOutcome.UNCONFIRMED
    }
}

internal class HistoryPaneVisit(
    val owner: PracticeOwnership, val frame: PracticePresentation, private val witness: Any,
    private val userData: UserDataRepository,
    private val ownerCurrent: (PracticeOwnership, PracticePresentation) -> Boolean,
) {
    private val alive = AtomicBoolean(true)
    private val revision = AtomicReference<Any?>(null)
    @Volatile var receipt: LearnOwnerReceipt? = null // captured once from this original mounted owner
    // Neutral history has no dictionary-mode interpretation. The actual owner,
    // original presentation frame and physical store must still be exact.
    fun gateCurrent(): Boolean = alive.get() && ownerCurrent(owner, frame) && frame.allows(owner) &&
        userData.currentLearnStoreWitness() === witness
    fun current(): Boolean = gateCurrent() && receipt?.let {
        it.settingsOwner == owner && it.settingsAttachment.isCurrent.value &&
            userData.isCurrentReaderLibraryMount(it, frame, witness)
    } == true
    fun install(ticket: Any) { revision.set(ticket) }
    fun current(ticket: Any): Boolean = current() && revision.get() === ticket
    fun invalidateRead() { revision.set(null) }
    fun retire() { alive.set(false); invalidateRead() }
}

private data class HistoryDisplay(
    val visit: HistoryPaneVisit, val ticket: Any, val receipt: LearnOwnerReceipt,
    val rows: List<HistoryEntity>, val favorites: List<FavoriteEntity>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    userData: UserDataRepository,
    onEntryClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Standalone legacy callers without rendered owner provenance cannot expose
    // private history. The Dictionary History pane supplies the actual origin.
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Text(stringResource(R.string.tab_history), fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { padding ->
        HistoryPane(
            userData = userData,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

/** Reusable 200-entry lookup history pane embedded inside Dictionary -> History. */
@Composable
internal fun HistoryPane(
    userData: UserDataRepository,
    modifier: Modifier = Modifier,
    origin: DictionaryStudyOrigin? = null,
    frame: PracticePresentation? = null,
    ownerCurrent: (PracticeOwnership, PracticePresentation) -> Boolean = { _, _ -> false },
    onSearchCurrentWord: ((String) -> Unit)? = null,
) {
    val owner = origin?.owner
    if (owner == null || frame == null || !frame.allows(owner) || !ownerCurrent(owner, frame)) {
        EmptyState(icon = Icons.Filled.History, title = stringResource(R.string.tab_history),
            message = stringResource(R.string.history_unavailable_owned), modifier = modifier.fillMaxSize())
        return
    }
    // Ambient flows are invalidation signals only, never owner-proven displayed rows.
    val historySignal: List<HistoryEntity>? by userData.history.collectAsStateWithLifecycle(initialValue = null)
    val favoriteSignal: List<FavoriteEntity>? by userData.favorites.collectAsStateWithLifecycle(initialValue = null)
    val witnessState = userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val witness = witnessState.value // freeze this rendered witness in the effect
    val signalsReady = historySignal != null && favoriteSignal != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var visit by remember(userData, owner, frame, witness, lifecycle, signalsReady) { mutableStateOf<HistoryPaneVisit?>(null) }
    DisposableEffect(userData, owner, frame, witness, lifecycle, signalsReady) {
        fun openVisit() {
            val physical = witness ?: return
            if (visit == null && signalsReady && lifecycle.currentState == Lifecycle.State.RESUMED &&
                frame.allows(owner) && ownerCurrent(owner, frame) && userData.currentLearnStoreWitness() === physical) {
                visit = HistoryPaneVisit(owner, frame, physical, userData, ownerCurrent)
            }
        }
        fun closeVisit() { visit?.retire(); visit = null }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> openVisit()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> closeVisit()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        openVisit()
        onDispose { closeVisit(); lifecycle.removeObserver(observer) }
    }
    var display by remember(visit) { mutableStateOf<HistoryDisplay?>(null) }
    var confirmClear by remember(visit) { mutableStateOf<HistoryDisplay?>(null) }
    var busy by remember(visit) { mutableStateOf(false) }
    var failed by remember(visit) { mutableStateOf(false) }
    var unconfirmed by remember(userData, owner) { mutableStateOf(false) }
    var refresh by remember(visit) { mutableStateOf<Any>(Any()) }
    LaunchedEffect(visit, historySignal, favoriteSignal, busy, refresh) {
        if (busy) return@LaunchedEffect
        val captured = visit ?: return@LaunchedEffect
        captured.invalidateRead()
        display = null
        confirmClear = null
        try {
            if (!captured.gateCurrent() || !signalsReady) return@LaunchedEffect
            val receipt = captured.receipt ?: userData.captureLearnOwnerReceipt(captured.owner)
                ?.also { captured.receipt = it } ?: return@LaunchedEffect
            if (!captured.current()) return@LaunchedEffect
            val ticket = Any()
            captured.install(ticket)
            val owned = userData.withOwnedWordGameTransaction(receipt) { database ->
                check(captured.current(ticket))
                val rows = requireNotNull(historySnapshot(database.history().getAll()))
                    .sortedWith(compareByDescending<HistoryEntity> { it.viewedAt }.thenBy { it.entryId })
                val favorites = database.favorites().getAll()
                check(captured.current(ticket))
                HistoryDisplay(captured, ticket, receipt, rows, favorites)
            }
            if (owned != null && captured.current(ticket)) display = owned
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // An unavailable owned read is not an empty history.
            display = null
        }
    }
    // Observe the actual receipt attachment, not just the Settings owner flow.
    val attachmentFlow = display?.receipt?.settingsAttachment?.isCurrent
    val attachmentCurrent = if (attachmentFlow != null) attachmentFlow.collectAsStateWithLifecycle().value else false
    LaunchedEffect(visit, attachmentFlow, attachmentCurrent) {
        if (attachmentFlow != null && !attachmentCurrent) {
            visit?.retire()
            display = null
            confirmClear = null
        }
    }
    val rendered = display?.takeIf { attachmentCurrent && it.visit === visit && it.visit.current(it.ticket) }
    val history = rendered?.rows.orEmpty()
    val byId = remember(rendered) { rendered?.favorites.orEmpty().groupBy { it.entryId } }

    fun remove(rendered: HistoryDisplay, rows: List<HistoryEntity>, all: Boolean) {
        if (busy || unconfirmed || display !== rendered || !rendered.visit.current(rendered.ticket)) return
        busy = true // reserve the exact request synchronously, before launching
        failed = false
        confirmClear = null
        scope.launch {
            val outcome = try {
                removeOwnedHistory(userData, rendered.receipt, rows, all) {
                    rendered.visit.current(rendered.ticket)
                }
            } catch (cancelled: CancellationException) {
                unconfirmed = true // this original owner's mount must not blindly retry
                throw cancelled
            } finally {
                if (rendered.visit.current(rendered.ticket)) busy = false
            }
            if (outcome == HistoryRemovalOutcome.UNCONFIRMED) unconfirmed = true
            if (rendered.visit.current(rendered.ticket)) {
                // No optimistic removal. Re-read the exact same owner after commit
                // acknowledgement, or after an unavailable/unconfirmed result.
                failed = outcome == HistoryRemovalOutcome.UNAVAILABLE
                rendered.visit.invalidateRead()
                display = null
                refresh = Any()
            }
        }
    }

    fun searchCurrentDictionary(rendered: HistoryDisplay, row: HistoryEntity) {
        val search = onSearchCurrentWord ?: return
        if (busy || row.headword.isBlank() || display !== rendered || !rendered.visit.current(rendered.ticket)) return
        busy = true
        scope.launch {
            try {
                val matches = userData.withOwnedWordGameTransaction(rendered.receipt) { database ->
                    rendered.visit.current(rendered.ticket) && database.history().get(row.entryId) == row &&
                        rendered.visit.current(rendered.ticket)
                } == true
                if (matches && display === rendered && rendered.visit.current(rendered.ticket)) {
                    // Fresh public text search, not a legacy numeric entry handoff
                    // or a claim that the historic meaning was re-identified.
                    search(row.headword)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* no navigation from an unavailable row */ }
            finally { if (rendered.visit.current(rendered.ticket)) busy = false }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (unconfirmed || failed) {
            Text(stringResource(if (unconfirmed) R.string.history_removal_unconfirmed else R.string.entry_save_failed),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (rendered != null && history.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.history_count_subtitle, history.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(enabled = !busy && !unconfirmed, onClick = {
                    if (display === rendered && rendered.visit.current(rendered.ticket)) confirmClear = rendered
                }) {
                    Text(stringResource(R.string.clear))
                }
            }
        }

        if (rendered == null) {
            EmptyState(icon = Icons.Filled.History, title = stringResource(R.string.tab_history),
                message = stringResource(R.string.history_unavailable_owned))
        } else if (history.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.History,
                title = stringResource(R.string.history_empty_title),
                message = stringResource(R.string.history_empty_message),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "history_card") {
                    AppCard {
                        history.forEachIndexed { idx, item ->
                            val favorite = byId[item.entryId]?.singleOrNull()
                            val isSaved = favorite != null && favorite.lang == item.lang && favorite.headword == item.headword && favorite.preview == item.preview
                            WordRow(
                                language = Language.fromCode(item.lang),
                                headword = if (item.lookupCount >= 2) "${item.headword}  ·  ${item.lookupCount}×" else item.headword,
                                preview = item.preview,
                                onClick = { searchCurrentDictionary(rendered, item) },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(enabled = !busy && onSearchCurrentWord != null,
                                            onClick = { searchCurrentDictionary(rendered, item) }) {
                                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.qualified_saved_search),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        // The legacy favorite/tombstone write is not an
                                        // owned qualified writer. Keep the exact read label,
                                        // but do not dispatch an unverified numeric action.
                                        IconButton(enabled = false, onClick = {}) {
                                            Icon(
                                                if (isSaved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                                contentDescription = stringResource(
                                                    if (isSaved) R.string.entry_remove_saved_word_action
                                                    else R.string.entry_save_word_action,
                                                ),
                                                tint = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(enabled = !busy && !unconfirmed,
                                            onClick = { remove(rendered, listOf(item), all = false) }) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.remove),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                            )
                            if (idx < history.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
                if (!busy && confirmClear == null && !unconfirmed && !failed) {
                    item(key = "ad_history_list") {
                        InlineBanner(AdPlacement.HISTORY_LIST, admits = {
                            !busy && confirmClear == null && !unconfirmed && !failed &&
                                display === rendered && rendered.visit.current(rendered.ticket)
                        })
                    }
                }
            }
        }
    }

    val originalClear = confirmClear
    if (originalClear != null && display === originalClear && originalClear.visit.current(originalClear.ticket)) {
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text(stringResource(R.string.clear_history_title)) },
            text = { Text(stringResource(R.string.clear_history_message)) },
            confirmButton = {
                TextButton(
                    enabled = !busy && !unconfirmed,
                    onClick = { remove(originalClear, originalClear.rows, all = true) },
                ) { Text(stringResource(R.string.clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
