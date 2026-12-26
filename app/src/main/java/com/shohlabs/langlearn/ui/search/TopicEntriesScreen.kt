package com.shohlabs.langlearn.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.ui.components.WordRow
import com.shohlabs.langlearn.ui.components.localizedTopicName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TopicEntriesScreen(
    topic: String,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onEntryClick: (Long) -> Unit,
    dictionaryOrigin: DictionaryStudyOrigin?,
    practiceSnapshot: WordGameLaunchSnapshot?,
    onStudyTopic: (String, DictionaryStudyOrigin, WordGameLaunchSnapshot) -> Unit,
) {
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = null)
    val requestedMode: DictionaryMode? = mode
    val launchOrigin = dictionaryOrigin?.takeIf {
        it.dictionaryMode == requestedMode && practiceSnapshot?.settings?.owner == it.owner
    }
    val reads = remember(topic, requestedMode, dictionary, settings, dictionaryOrigin) { TopicEntriesRead<SearchResult>() }
    val collected by key(reads) { reads.state.collectAsStateWithLifecycle() }
    val receipt = collected
    val ready = receipt as? TopicEntriesReceipt.Ready<SearchResult>
    val entries = ready?.rows.orEmpty()
    DisposableEffect(reads) {
        onDispose { reads.close() }
    }
    LaunchedEffect(reads, receipt) {
        if (requestedMode != null && receipt is TopicEntriesReceipt.Loading) {
            reads.load(receipt) { dictionary.entriesByTopic(topic, requestedMode) }
        }
    }
    fun canOpen(): Boolean = ready != null && mode == requestedMode && reads.canOpen(ready)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Text(
                        localizedTopicName(topic),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { reads.close(); onBack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    if (ready != null) {
                        FilledTonalButton(
                            onClick = {
                                val origin = launchOrigin
                                val snapshot = practiceSnapshot
                                if (canOpen() && origin != null && snapshot != null) {
                                    onStudyTopic(topic, origin, snapshot)
                                }
                            },
                            enabled = launchOrigin != null,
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
        if (ready == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                when (receipt) {
                    is TopicEntriesReceipt.Loading -> {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.topic_entries_loading))
                    }
                    is TopicEntriesReceipt.Empty -> Text(stringResource(R.string.topic_entries_empty))
                    is TopicEntriesReceipt.Failed -> {
                        Text(stringResource(R.string.topic_entries_read_failed))
                        Button(onClick = {
                            if (mode == requestedMode) reads.retry(receipt)
                        }) { Text(stringResource(R.string.topic_entries_retry)) }
                    }
                    is TopicEntriesReceipt.Ready -> Unit
                }
            }
            return@Scaffold
        }
        val layout = LocalResponsiveLayout.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).responsiveWidth(),
            contentPadding = PaddingValues(layout.screenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(entries, key = { _, row -> row.id }) { _, row ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    WordRow(
                        language = row.language,
                        headword = row.headword,
                        preview = row.preview,
                        pos = row.pos,
                        onClick = { if (canOpen()) onEntryClick(row.id) },
                    )
                }
            }
        }
    }
}

internal sealed interface TopicEntriesReceipt<out T> {
    class Loading : TopicEntriesReceipt<Nothing>
    class Empty : TopicEntriesReceipt<Nothing>
    class Failed : TopicEntriesReceipt<Nothing>
    class Ready<T>(val rows: List<T>) : TopicEntriesReceipt<T>
}

/** Scoped to one mounted topic/mode. Only the current receipt may render actionable rows. */
internal class TopicEntriesRead<T> {
    private val mutableState = MutableStateFlow<TopicEntriesReceipt<T>>(TopicEntriesReceipt.Loading())
    val state = mutableState.asStateFlow()
    private var closed = false

    fun close() {
        closed = true
    }

    fun retry(failed: TopicEntriesReceipt.Failed) {
        if (!closed && mutableState.value === failed) mutableState.value = TopicEntriesReceipt.Loading()
    }

    suspend fun load(attempt: TopicEntriesReceipt.Loading, fetch: suspend () -> List<T>) {
        if (closed || mutableState.value !== attempt) return
        currentCoroutineContext().ensureActive()
        val next: TopicEntriesReceipt<T> = try {
            val rows = fetch()
            if (rows.isEmpty()) TopicEntriesReceipt.Empty() else TopicEntriesReceipt.Ready(rows.toList())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            TopicEntriesReceipt.Failed()
        }
        currentCoroutineContext().ensureActive()
        if (!closed && mutableState.value === attempt) mutableState.value = next
    }

    fun canOpen(ready: TopicEntriesReceipt.Ready<T>): Boolean =
        !closed && mutableState.value === ready
}
