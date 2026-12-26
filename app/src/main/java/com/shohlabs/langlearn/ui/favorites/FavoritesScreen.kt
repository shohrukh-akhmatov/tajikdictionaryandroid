package com.shohlabs.langlearn.ui.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.ui.mywords.QualifiedSavedSnapshotsScreen
import com.shohlabs.langlearn.ui.mywords.QualifiedSavedSnapshotPage
import com.shohlabs.langlearn.ui.mywords.QualifiedSavedPresentationAdmission
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.ScopedSavedWord
import com.shohlabs.langlearn.data.user.toSavedWordSnapshot
import com.shohlabs.langlearn.ui.mywords.SavedWordSnapshotDialog
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.WordRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    userData: UserDataRepository,
    onStudyClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val origin by remember(userData) { userData.observeSavedRowsOrigin() }.collectAsStateWithLifecycle(null)
    val loaded by remember(userData) { userData.observeSavedRows() }.collectAsStateWithLifecycle(null)
    val batch = loaded?.takeIf { it.origin == origin }
    val favorites = batch?.favorites.orEmpty()
    val scope = rememberCoroutineScope()
    var selectedWord by remember(origin) { mutableStateOf<ScopedSavedWord?>(null) }
    selectedWord?.forOrigin(origin)?.let { snapshot ->
        SavedWordSnapshotDialog(snapshot, onDismiss = { selectedWord = null })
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
                        Text(
                            stringResource(R.string.tab_saved),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (favorites.isNotEmpty()) {
                            Text(
                                stringResource(R.string.saved_count_subtitle, favorites.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (favorites.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                val captured = batch?.origin
                                if (captured != null) scope.launch {
                                    userData.withAuthorizedSavedRows(captured, onStudyClick)
                                }
                            },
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
            val layout = LocalResponsiveLayout.current
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).responsiveWidth(),
                contentPadding = PaddingValues(layout.screenHorizontalPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(favorites, key = { it.entryId }) { item ->
                    val rowOrigin = batch?.origin ?: return@items
                    val selection = ScopedSavedWord(rowOrigin, item.toSavedWordSnapshot())
                    AppCard {
                        WordRow(
                            language = Language.fromCode(item.lang),
                            headword = item.headword,
                            preview = item.preview,
                            onClick = {
                                scope.launch {
                                    userData.withAuthorizedSavedRows(selection.origin) { selectedWord = selection }
                                }
                            },
                            trailing = {
                                IconButton(onClick = {
                                    scope.launch { userData.removeFavoriteFromSavedRows(rowOrigin, item) }
                                }) {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = stringResource(R.string.remove),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Explicit future migrated mount only; the original production caller does not use this overload. */
@Composable
internal fun FavoritesScreen(
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    qualifiedAdmission: QualifiedSavedPresentationAdmission,
    modifier: Modifier = Modifier,
) {
    QualifiedSavedSnapshotsScreen(QualifiedSavedSnapshotPage.FAVORITES, userData, dictionary,
        settings, qualifiedAdmission, R.string.tab_saved, modifier)
}
