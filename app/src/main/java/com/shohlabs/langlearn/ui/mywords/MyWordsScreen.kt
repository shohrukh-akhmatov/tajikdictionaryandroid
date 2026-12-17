package com.shohlabs.langlearn.ui.mywords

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.toSavedReviewProgress
import com.shohlabs.langlearn.domain.model.GuardedSavedWordAction
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.SavedWordResolution
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.WordRow
import com.shohlabs.langlearn.ui.favorites.UnresolvedSnapshotDialog
import com.shohlabs.langlearn.ui.favorites.resolveGuardedSavedWordTap

private enum class MyWordsFilter { SAVED, LEARNING, KNOWN, LOOKED_UP }

private data class MyWordRowItem(
    val entryId: Long,
    val langCode: String,
    val headword: String,
    val preview: String,
    val badge: String? = null,
    val isSuspended: Boolean = false,
    val hasCard: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyWordsScreen(
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    onEntryClick: (Long) -> Unit,
    onPracticeSaved: () -> Unit,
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
            dictionary = dictionary,
            settings = settings,
            onEntryClick = onEntryClick,
            onPracticeSaved = onPracticeSaved,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

/** Reusable Saved/Learning/Known pane embedded inside Dictionary -> Saved. */
@Composable
fun SavedWordsPane(
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    onEntryClick: (Long) -> Unit,
    onPracticeSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val favorites by userData.favorites.collectAsStateWithLifecycle(initialValue = emptyList())
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val history by userData.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val activationGeneration by settings.profileActivationGeneration.collectAsStateWithLifecycle()
    val flashcardsById = remember(flashcards) { flashcards.associateBy { it.entryId } }

    var filter by remember { mutableStateOf(MyWordsFilter.SAVED) }
    var searchQuery by remember { mutableStateOf("") }
    var unresolvedSnapshot by remember { mutableStateOf<SavedWordResolution.UnresolvedSnapshot?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(activeProfile.id, activationGeneration) {
        unresolvedSnapshot = null
    }

    val items = remember(filter, searchQuery, favorites, flashcards, history) {
        val raw: List<MyWordRowItem> = when (filter) {
            MyWordsFilter.SAVED -> favorites.map {
                MyWordRowItem(it.entryId, it.lang, it.headword, it.preview)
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
                        badge = if (it.isSuspended == 1) "Paused" else "${it.masteryStage}/4",
                        isSuspended = it.isSuspended == 1,
                        hasCard = true,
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
                        badge = "Known",
                        isSuspended = it.isSuspended == 1,
                        hasCard = true,
                    )
                }
            MyWordsFilter.LOOKED_UP -> history.map {
                MyWordRowItem(
                    entryId = it.entryId,
                    langCode = it.lang,
                    headword = it.headword,
                    preview = it.preview,
                    badge = if (it.lookupCount >= 2) "${it.lookupCount}×" else null,
                )
            }
        }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) raw else raw.filter {
            it.headword.lowercase().contains(q) || it.preview.lowercase().contains(q)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (favorites.isNotEmpty() || flashcards.isNotEmpty()) {
                FilledTonalButton(
                    onClick = onPracticeSaved,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.study_action))
                }
            }
            Spacer(Modifier.weight(1f))
            if (items.isNotEmpty()) {
                IconButton(onClick = {
                    val csv = buildString {
                        appendLine("headword\tmeaning\tlanguage\tstate")
                        items.forEach { appendLine("${it.headword}\t${it.preview}\t${it.langCode}\t${it.badge.orEmpty()}") }
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "ZABONOMUZ Words (CSV/Anki)")
                        putExtra(Intent.EXTRA_TEXT, csv)
                    }
                    context.startActivity(Intent.createChooser(share, context.getString(R.string.export_csv)))
                }) {
                    Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.export_csv))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter == MyWordsFilter.SAVED,
                onClick = { filter = MyWordsFilter.SAVED },
                label = { Text("${stringResource(R.string.filter_saved)} (${favorites.size})") },
            )
            FilterChip(
                selected = filter == MyWordsFilter.LEARNING,
                onClick = { filter = MyWordsFilter.LEARNING },
                label = { Text(stringResource(R.string.filter_learning)) },
            )
            FilterChip(
                selected = filter == MyWordsFilter.KNOWN,
                onClick = { filter = MyWordsFilter.KNOWN },
                label = { Text(stringResource(R.string.filter_known)) },
            )
            FilterChip(
                selected = filter == MyWordsFilter.LOOKED_UP,
                onClick = { filter = MyWordsFilter.LOOKED_UP },
                label = { Text(stringResource(R.string.filter_looked_up)) },
            )
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            placeholder = { Text(stringResource(R.string.search_hint_generic)) },
        )

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize()) {
                EmptyState(
                    icon = Icons.Filled.BookmarkBorder,
                    title = stringResource(R.string.tab_my_words),
                    message = stringResource(R.string.saved_empty_message),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "words_card") {
                    AppCard {
                        items.forEachIndexed { idx, row ->
                            WordRow(
                                language = Language.fromCode(row.langCode),
                                headword = if (row.badge != null) "${row.headword}  ·  ${row.badge}" else row.headword,
                                preview = row.preview,
                                onClick = {
                                    val capturedToken = settings.captureActivationToken(activeProfile.id)
                                    val cardProgress = flashcardsById[row.entryId]?.toSavedReviewProgress()
                                    scope.launch {
                                        when (
                                            val action = resolveGuardedSavedWordTap(
                                                capturedToken = capturedToken,
                                                savedEntryId = row.entryId,
                                                language = Language.fromCode(row.langCode),
                                                headword = row.headword,
                                                savedMeaning = row.preview,
                                                reviewProgress = cardProgress,
                                                dictionary = dictionary,
                                                settings = settings,
                                            )
                                        ) {
                                            is GuardedSavedWordAction.OpenVerified -> onEntryClick(action.entryId)
                                            is GuardedSavedWordAction.ShowUnresolvedSnapshot -> unresolvedSnapshot = action.snapshot
                                            GuardedSavedWordAction.RejectedStaleProfile -> Unit
                                        }
                                    }
                                },
                                trailing = {
                                    if (filter == MyWordsFilter.SAVED) {
                                        IconButton(onClick = { scope.launch { userData.removeFavorite(row.entryId) } }) {
                                            Icon(
                                                Icons.Filled.Star,
                                                contentDescription = stringResource(R.string.remove),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    } else if (row.hasCard) {
                                        IconButton(onClick = {
                                            scope.launch { userData.setFlashcardSuspended(row.entryId, !row.isSuspended) }
                                        }) {
                                            Icon(
                                                if (row.isSuspended) Icons.Filled.PlayCircleOutline else Icons.Filled.PauseCircleOutline,
                                                contentDescription = if (row.isSuspended) "Resume" else "Pause",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                            )
                            if (idx < items.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    unresolvedSnapshot?.let { snapshot ->
        UnresolvedSnapshotDialog(
            snapshot = snapshot,
            onDismiss = { unresolvedSnapshot = null },
        )
    }
}
