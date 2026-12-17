package com.shohlabs.langlearn.ui.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.ProfileActivationToken
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.toSavedReviewProgress
import com.shohlabs.langlearn.domain.model.GuardedSavedWordAction
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.SavedReviewProgress
import com.shohlabs.langlearn.domain.model.SavedWordIdentityGuard
import com.shohlabs.langlearn.domain.model.SavedWordRecord
import com.shohlabs.langlearn.domain.model.SavedWordResolution
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.WordRow
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    onEntryClick: (Long) -> Unit,
    onStudyClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val favorites by userData.favorites.collectAsStateWithLifecycle(initialValue = emptyList())
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val activationGeneration by settings.profileActivationGeneration.collectAsStateWithLifecycle()
    val flashcardsById = remember(flashcards) { flashcards.associateBy { it.entryId } }
    var unresolvedSnapshot by remember { mutableStateOf<SavedWordResolution.UnresolvedSnapshot?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeProfile.id, activationGeneration) {
        unresolvedSnapshot = null
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column {
                        Text(stringResource(R.string.tab_saved), fontWeight = FontWeight.Bold)
                        if (favorites.isNotEmpty()) {
                            Text(
                                stringResource(R.string.saved_count_subtitle, favorites.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (favorites.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = onStudyClick,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.study_action))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (favorites.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.StarBorder,
                title = stringResource(R.string.saved_empty_title),
                message = stringResource(R.string.saved_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "saved_card") {
                    AppCard {
                        favorites.forEachIndexed { idx, item ->
                            WordRow(
                                language = Language.fromCode(item.lang),
                                headword = item.headword,
                                preview = item.preview,
                                onClick = {
                                    val capturedToken = settings.captureActivationToken(activeProfile.id)
                                    val cardProgress = flashcardsById[item.entryId]?.toSavedReviewProgress()
                                    scope.launch {
                                        when (
                                            val action = resolveGuardedSavedWordTap(
                                                capturedToken = capturedToken,
                                                savedEntryId = item.entryId,
                                                language = Language.fromCode(item.lang),
                                                headword = item.headword,
                                                savedMeaning = item.preview,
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
                                    IconButton(onClick = { scope.launch { userData.removeFavorite(item.entryId) } }) {
                                        Icon(
                                            Icons.Filled.Star,
                                            contentDescription = stringResource(R.string.remove),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                            )
                            if (idx < favorites.lastIndex) {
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

/**
 * Verifies a tapped saved-word record against the live dictionary and fences navigation or
 * snapshot display behind [ProfileActivationToken] so stale profile taps fail closed.
 */
internal suspend fun resolveGuardedSavedWordTap(
    capturedToken: ProfileActivationToken,
    savedEntryId: Long,
    language: Language,
    headword: String,
    savedMeaning: String,
    reviewProgress: SavedReviewProgress?,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
): GuardedSavedWordAction {
    val candidates = runCatching {
        dictionary.candidatesForSavedWord(
            savedEntryId = savedEntryId,
            language = language,
            headword = headword,
        )
    }.getOrDefault(emptyList())
    val currentMode = runCatching { settings.mode.first() }.getOrNull()
    val compatibleMode = currentMode?.takeIf { language in it.languages }
    val resolution = SavedWordIdentityGuard.resolve(
        record = SavedWordRecord(
            savedEntryId = savedEntryId,
            language = language,
            headword = headword,
            savedMeaning = savedMeaning,
            mode = compatibleMode,
            reviewProgress = reviewProgress,
        ),
        candidates = candidates,
    )
    val currentToken = settings.currentActivationToken()
    return SavedWordIdentityGuard.guardAction(
        capturedToken = capturedToken,
        currentToken = currentToken,
        resolution = resolution,
    )
}

/**
 * Read-only dialog rendered when a saved word's live dictionary identity cannot be proved
 * unambiguously. Preserves the original saved word, meaning, and study progress untouched.
 */
@Composable
fun UnresolvedSnapshotDialog(
    snapshot: SavedWordResolution.UnresolvedSnapshot,
    onDismiss: () -> Unit,
) {
    val nowMs = remember(snapshot) { System.currentTimeMillis() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.saved_snapshot_title),
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.saved_snapshot_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.saved_snapshot_word_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = snapshot.headword,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (snapshot.savedMeaning.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.saved_snapshot_meaning_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = snapshot.savedMeaning,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = stringResource(R.string.saved_snapshot_progress_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val progress = snapshot.reviewProgress
                        val progressText = if (progress != null) {
                            val stateLabel = when {
                                progress.isSuspended -> stringResource(R.string.saved_snapshot_state_paused)
                                progress.isKnownSkipped || progress.vocabState == VocabState.KNOWN.code ->
                                    stringResource(R.string.saved_snapshot_state_known)
                                progress.nextReviewAtMs > 0L && progress.nextReviewAtMs <= nowMs ->
                                    stringResource(R.string.saved_snapshot_state_due)
                                progress.nextReviewAtMs > nowMs -> {
                                    val days = max(1, ((progress.nextReviewAtMs - nowMs) / 86_400_000L).toInt())
                                    stringResource(R.string.saved_snapshot_state_due_in_days, days)
                                }
                                else -> stringResource(R.string.saved_snapshot_state_saved)
                            }
                            stringResource(
                                R.string.saved_snapshot_progress_summary,
                                progress.repetitions,
                                progress.intervalDays,
                                stateLabel,
                            )
                        } else {
                            stringResource(R.string.saved_snapshot_progress_saved_only)
                        }
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sentence_sheet_close))
            }
        },
    )
}
