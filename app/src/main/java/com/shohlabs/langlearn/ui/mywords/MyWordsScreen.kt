package com.shohlabs.langlearn.ui.mywords

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.shohlabs.langlearn.ui.share.rememberShareCardGate
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.SavedWordSnapshot
import com.shohlabs.langlearn.data.user.ScopedSavedWord
import com.shohlabs.langlearn.data.user.toSavedWordSnapshot
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.WordRow

internal enum class MyWordsFilter { SAVED, LEARNING, KNOWN }

internal fun permitsWholeSavedPractice(filter: MyWordsFilter, searchQuery: String, hasFavorites: Boolean): Boolean =
    filter == MyWordsFilter.SAVED && searchQuery.isBlank() && hasFavorites

/** Conservative direct share payload budget, not a claim about the OS Binder limit. */
internal const val MAX_SAVED_WORD_SHARE_BYTES = 128 * 1024

internal fun admitsSavedShareSelection(renderedRevision: Any, currentRevision: Any, sameSelection: () -> Boolean): Boolean =
    renderedRevision === currentRevision && sameSelection()

/** Preserve the exact old TSV format; return null rather than share a partial selection. */
internal fun boundedSavedWordsTsv(rows: Sequence<List<String>>): String? {
    val result = StringBuilder()
    var remaining = MAX_SAVED_WORD_SHARE_BYTES
    fun append(value: String): Boolean {
        if (value.length > remaining) return false
        val size = value.toByteArray(Charsets.UTF_8).size
        if (size > remaining) return false
        result.append(value)
        remaining -= size
        return true
    }
    if (!append("headword\tmeaning\tlanguage\tstate\n")) return null
    for (row in rows) {
        if (row.size != 4) return null
        for ((index, value) in row.withIndex()) {
            if (index != 0 && !append("\t")) return null
            if (!append(value)) return null
        }
        if (!append("\n")) return null
    }
    return result.toString()
}

private data class MyWordRowItem(
    val entryId: Long,
    val langCode: String,
    val headword: String,
    val preview: String,
    val badge: String? = null,
    val isSuspended: Boolean = false,
    val savedWord: ScopedSavedWord? = null,
    val favorite: FavoriteEntity? = null,
    val flashcard: FlashcardEntity? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MyWordsScreen(
    userData: UserDataRepository,
    onEntryClick: (Long) -> Unit,
    practiceSnapshot: WordGameLaunchSnapshot?,
    onPracticeSaved: (WordGameLaunchSnapshot) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.tab_my_words), fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        SavedWordsPane(
            userData = userData,
            onEntryClick = onEntryClick,
            practiceSnapshot = practiceSnapshot,
            onPracticeSaved = onPracticeSaved,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

/** Reusable Saved/Learning/Known pane embedded inside Dictionary -> Saved. */
@Composable
internal fun SavedWordsPane(
    userData: UserDataRepository,
    onEntryClick: (Long) -> Unit,
    practiceSnapshot: WordGameLaunchSnapshot?,
    onPracticeSaved: (WordGameLaunchSnapshot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val origin by remember(userData) { userData.observeSavedRowsOrigin() }.collectAsStateWithLifecycle(null)
    val loaded by remember(userData) { userData.observeSavedRows() }.collectAsStateWithLifecycle(null)
    val batch = loaded?.takeIf { it.origin == origin }
    val favorites = batch?.favorites.orEmpty()
    val flashcards = batch?.flashcards.orEmpty()
    val verifiedPractice = practiceSnapshot?.takeIf { snapshot ->
        batch != null && snapshot.settings.owner.learner == batch.origin &&
            snapshot.rows.savedFavorites?.toSet() == favorites.toSet() &&
            snapshot.rows.flashcards.toSet() == flashcards.toSet()
    }
    var selectedWord by remember(origin) { mutableStateOf<ScopedSavedWord?>(null) }

    var filter by remember { mutableStateOf(MyWordsFilter.SAVED) }
    var searchQuery by remember { mutableStateOf("") }
    var selectionRevision by remember { mutableStateOf<Any>(Any()) }
    fun chooseFilter(next: MyWordsFilter) {
        if (filter != next) { selectionRevision = Any(); filter = next }
    }
    fun editFilterQuery(next: String) {
        if (searchQuery != next) { selectionRevision = Any(); searchQuery = next }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val shareGate = rememberShareCardGate()

    val pausedLabel = stringResource(R.string.nav_pause_status)
    val knownLabel = stringResource(R.string.filter_known)
    val items = remember(filter, searchQuery, batch, pausedLabel, knownLabel) {
        val raw: List<MyWordRowItem> = when (filter) {
            MyWordsFilter.SAVED -> favorites.map {
                MyWordRowItem(
                    it.entryId, it.lang, it.headword, it.preview,
                    savedWord = batch?.origin?.let { origin -> ScopedSavedWord(origin, it.toSavedWordSnapshot()) },
                    favorite = it,
                )
            }
            MyWordsFilter.LEARNING -> flashcards
                .filter { !it.isKnownSkipped && it.vocabState != VocabState.KNOWN.code }
                .sortedBy { it.nextReviewAt }
                .map {
                    MyWordRowItem(
                        entryId = it.entryId,
                        langCode = it.lang,
                        headword = it.headword,
                        preview = it.preview,
                        badge = if (it.isSuspended == 1) pausedLabel else "${it.masteryStage}/4",
                        isSuspended = it.isSuspended == 1,
                        savedWord = batch?.origin?.let { origin -> ScopedSavedWord(origin, it.toSavedWordSnapshot()) },
                        flashcard = it,
                    )
                }
            MyWordsFilter.KNOWN -> flashcards
                .filter { it.isKnownSkipped || it.vocabState == VocabState.KNOWN.code || it.masteryStage >= 4 }
                .map {
                    MyWordRowItem(
                        entryId = it.entryId,
                        langCode = it.lang,
                        headword = it.headword,
                        preview = it.preview,
                        badge = knownLabel,
                        isSuspended = it.isSuspended == 1,
                        savedWord = batch?.origin?.let { origin -> ScopedSavedWord(origin, it.toSavedWordSnapshot()) },
                        flashcard = it,
                    )
                }
        }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) raw else raw.filter {
            it.headword.lowercase().contains(q) || it.preview.lowercase().contains(q)
        }
    }

    val renderedFilter = filter
    val renderedQuery = searchQuery
    val renderedSelectionRevision = selectionRevision
    fun renderedSelectionCurrent() = admitsSavedShareSelection(renderedSelectionRevision, selectionRevision) {
        filter == renderedFilter && searchQuery == renderedQuery && loaded === batch && origin == batch?.origin
    }

    selectedWord?.forOrigin(origin)?.let { snapshot ->
        SavedWordSnapshotDialog(snapshot, onDismiss = { selectedWord = null })
    }

    Column(modifier = modifier.fillMaxSize()) {
        val showStudyAction = permitsWholeSavedPractice(filter, searchQuery, favorites.isNotEmpty())
        val showExportAction = items.isNotEmpty() && verifiedPractice != null && shareGate.canPresent
        if (showStudyAction || showExportAction) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .responsiveWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showStudyAction) {
                    FilledTonalButton(
                        onClick = {
                            val captured = verifiedPractice
                            if (captured != null && permitsWholeSavedPractice(filter, searchQuery, favorites.isNotEmpty())) scope.launch {
                                if (userData.withCurrentLearnOwnerReceipt(captured.receipt) {} &&
                                    permitsWholeSavedPractice(filter, searchQuery, favorites.isNotEmpty()) &&
                                    loaded === batch && origin == batch?.origin) {
                                    onPracticeSaved(captured)
                                }
                            }
                        },
                        enabled = verifiedPractice != null,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.study_action))
                    }
                }
                Spacer(Modifier.weight(1f))
                if (showExportAction) {
                    IconButton(onClick = {
                        val captured = verifiedPractice ?: return@IconButton
                        if (!renderedSelectionCurrent()) return@IconButton
                        val expected = shareGate.captureAction(captured.settings.owner)
                        if (expected != null) scope.launch {
                            userData.withCurrentLearnOwnerReceipt(captured.receipt) {
                                fun currentShare() = shareGate.isCurrentAction(expected) &&
                                    renderedSelectionCurrent()
                                if (currentShare()) {
                                    val csv = boundedSavedWordsTsv(items.asSequence().map {
                                        listOf(it.headword, it.preview, it.langCode, it.badge.orEmpty())
                                    })
                                    if (csv == null) {
                                        if (currentShare()) android.widget.Toast.makeText(context,
                                            R.string.saved_export_too_large, android.widget.Toast.LENGTH_LONG).show()
                                    } else if (currentShare()) {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.nav_export_subject))
                                            putExtra(Intent.EXTRA_TEXT, csv)
                                        }
                                        try {
                                            context.startActivity(Intent.createChooser(share, context.getString(R.string.export_csv)))
                                        } catch (_: RuntimeException) {
                                            if (currentShare()) android.widget.Toast.makeText(context,
                                                R.string.saved_export_share_failed, android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        }
                    }) {
                        Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.export_csv))
                    }
                }
            }
        }

        val layout = LocalResponsiveLayout.current
        AdaptiveChipRow(
            modifier = Modifier
                .fillMaxWidth()
                .responsiveWidth()
                .padding(horizontal = layout.screenHorizontalPadding, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = filter == MyWordsFilter.SAVED,
                onClick = { chooseFilter(MyWordsFilter.SAVED) },
                label = { Text("${stringResource(R.string.filter_saved)} (${favorites.size})") },
            )
            FilterChip(
                selected = filter == MyWordsFilter.LEARNING,
                onClick = { chooseFilter(MyWordsFilter.LEARNING) },
                label = { Text(stringResource(R.string.filter_learning)) },
            )
            FilterChip(
                selected = filter == MyWordsFilter.KNOWN,
                onClick = { chooseFilter(MyWordsFilter.KNOWN) },
                label = { Text(stringResource(R.string.filter_known)) },
            )
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = ::editFilterQuery,
            modifier = Modifier
                .fillMaxWidth()
                .responsiveWidth()
                .padding(horizontal = layout.screenHorizontalPadding, vertical = 4.dp),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            placeholder = { Text(stringResource(R.string.search_hint_generic)) },
        )

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().imePadding()) {
                EmptyState(
                    icon = Icons.Filled.BookmarkBorder,
                    title = stringResource(R.string.tab_my_words),
                    message = stringResource(R.string.saved_empty_message),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().imePadding().responsiveWidth(),
                contentPadding = PaddingValues(layout.screenHorizontalPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items) { row ->
                    AppCard {
                            WordRow(
                                language = Language.fromCode(row.langCode),
                                headword = row.headword,
                                badge = row.badge,
                                preview = row.preview,
                                onClick = {
                                    val selection = row.savedWord
                                    if (selection != null) {
                                        scope.launch {
                                            userData.withAuthorizedSavedRows(selection.origin) { selectedWord = selection }
                                        }
                                    }
                                },
                                trailing = {
                                    val favorite = row.favorite
                                    val card = row.flashcard
                                    val rowOrigin = row.savedWord?.origin
                                    if (favorite != null && rowOrigin != null) {
                                        IconButton(onClick = {
                                            scope.launch { userData.removeFavoriteFromSavedRows(rowOrigin, favorite) }
                                        }) {
                                            Icon(
                                                Icons.Filled.Star,
                                                contentDescription = stringResource(R.string.remove),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else if (card != null && rowOrigin != null) {
                                        IconButton(onClick = {
                                            scope.launch { userData.setSuspendedFromSavedRows(rowOrigin, card) }
                                        }) {
                                            Icon(
                                                if (row.isSuspended) Icons.Filled.PlayCircleOutline else Icons.Filled.PauseCircleOutline,
                                                contentDescription = stringResource(if (row.isSuspended) R.string.nav_resume else R.string.nav_pause),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                            )
                    }
                }
                if (batch != null && selectedWord == null && shareGate.presentation == null) {
                    item(key = "ad_saved_list") {
                        InlineBanner(AdPlacement.SAVED_LIST, admits = {
                            selectedWord == null && shareGate.presentation == null &&
                                loaded === batch && origin == batch.origin
                        })
                    }
                }
            }
        }
    }
}

/** Local read-only view: no live dictionary navigation, history record, or learning mutation. */
@Composable
internal fun SavedWordSnapshotDialog(snapshot: SavedWordSnapshot, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(snapshot.headword) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                com.shohlabs.langlearn.ui.components.LanguageTag(Language.fromCode(snapshot.languageCode))
                if (snapshot.preview.isNotBlank()) Text(snapshot.preview)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sentence_sheet_close)) }
        },
    )
}

/** Explicit future migrated mount only; no legacy callbacks are adopted. */
@Composable
internal fun MyWordsScreen(
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    qualifiedAdmission: QualifiedSavedPresentationAdmission,
    modifier: Modifier = Modifier,
) {
    QualifiedSavedSnapshotsScreen(QualifiedSavedSnapshotPage.MY_WORDS, userData, dictionary,
        settings, qualifiedAdmission, R.string.tab_my_words, modifier)
}
