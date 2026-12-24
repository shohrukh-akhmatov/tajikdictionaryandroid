package com.shohlabs.langlearn.ui.watch

import com.shohlabs.langlearn.ui.components.AssessmentKeyboard
import androidx.compose.foundation.text.KeyboardOptions
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Subtitles
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.media.MediaCatalog
import com.shohlabs.langlearn.data.media.MediaCatalogRepository
import com.shohlabs.langlearn.data.media.MediaCue
import com.shohlabs.langlearn.data.media.MediaLesson
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.ui.study.WordGameLaunchOperation
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

enum class WatchSegment { VIDEOS, LISTEN, READ }

/** One exact original Hub learner/visit and strict catalog lesson. No
 * destination can substitute another mounted learner or dictionary. */
private class WatchLessonMount(
    val lesson: MediaLesson,
    val catalog: MediaCatalog,
    val receipt: LearnOwnerReceipt,
    val visit: WordGameLaunchOperation,
    val initialCaptions: Boolean,
)

private sealed interface WatchCatalogState {
    data object Loading : WatchCatalogState
    data object Unavailable : WatchCatalogState
    data class Loaded(val catalog: MediaCatalog) : WatchCatalogState
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WatchHubScreen(
    mediaCatalog: MediaCatalogRepository,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenListeningSession: () -> Unit,
    onOpenReader: () -> Unit,
    onOpenEntry: (Long) -> Unit = {},
    initialLessonId: String = "",
    onConsumeLessonId: () -> Unit = {},
    headerActions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val observedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val owner = observedOwner
    val frame = observedFrame
    val witness = observedWitness
    val currentDictionary by rememberUpdatedState(dictionary)
    // Capture from the rendered owner, never the ambient learner at sheet mount.
    var receipt by remember(userData, settings, owner, frame, witness) { mutableStateOf<LearnOwnerReceipt?>(null) }
    LaunchedEffect(userData, settings, owner, frame, witness) {
        val expected = owner ?: return@LaunchedEffect
        val expectedWitness = witness ?: return@LaunchedEffect
        if (settings.practicePresentation.value !== frame || !frame.allows(expected)) return@LaunchedEffect
        val captured = userData.captureLearnOwnerReceipt(expected) ?: return@LaunchedEffect
        currentCoroutineContext().ensureActive()
        if (captured.settingsAttachment.isCurrent.value &&
            userData.isCurrentReaderLibraryMount(captured, frame, expectedWitness)) receipt = captured
    }
    val attachmentState = receipt?.settingsAttachment?.isCurrent?.collectAsStateWithLifecycle()
    val observedAttachmentCurrent = attachmentState?.value == true
    var routeVisit by remember(userData, settings, dictionary, mediaCatalog, lifecycle, owner, frame, witness, receipt,
        observedAttachmentCurrent) {
        mutableStateOf<WordGameLaunchOperation?>(null)
    }
    DisposableEffect(userData, settings, dictionary, mediaCatalog, lifecycle, owner, frame, witness, receipt,
        observedAttachmentCurrent) {
        fun retire() {
            routeVisit?.revoke()
            routeVisit = null
        }
        fun mount() {
            retire()
            if (lifecycle.currentState == Lifecycle.State.RESUMED && observedAttachmentCurrent &&
                receipt?.settingsAttachment?.isCurrent?.value == true) routeVisit = WordGameLaunchOperation()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mount()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retire()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (routeVisit == null) mount()
        onDispose {
            lifecycle.removeObserver(observer)
            retire()
        }
    }
    val renderedReceipt = receipt
    val renderedVisit = routeVisit
    fun currentRoute(expected: LearnOwnerReceipt, visit: WordGameLaunchOperation): Boolean =
        receipt === expected && routeVisit === visit && visit.isActive() &&
            lifecycle.currentState == Lifecycle.State.RESUMED && currentDictionary === dictionary &&
            observedAttachmentCurrent && expected.settingsAttachment.isCurrent.value &&
            witness != null && userData.isCurrentReaderLibraryMount(expected, frame, witness)

    var catalogAttempt by remember(mediaCatalog) { mutableStateOf(Any()) }
    val requestedAttempt = catalogAttempt
    val currentRepository by rememberUpdatedState(mediaCatalog)
    val currentLessonId by rememberUpdatedState(initialLessonId)
    val consumeCurrentLessonId by rememberUpdatedState(onConsumeLessonId)
    var catalogState by remember(mediaCatalog, requestedAttempt) {
        mutableStateOf<WatchCatalogState>(WatchCatalogState.Loading)
    }
    fun ownsCatalogAttempt(): Boolean =
        currentRepository === mediaCatalog && catalogAttempt === requestedAttempt

    LaunchedEffect(mediaCatalog, requestedAttempt) {
        val outcome = try {
            WatchCatalogState.Loaded(mediaCatalog.readWatchCatalog())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            WatchCatalogState.Unavailable
        }
        currentCoroutineContext().ensureActive()
        if (ownsCatalogAttempt()) catalogState = outcome
    }

    var segment by rememberSaveable { mutableStateOf(WatchSegment.VIDEOS) }
    var blindListenFirst by rememberSaveable { mutableStateOf(true) }
    var activeLesson by remember(mediaCatalog, requestedAttempt, renderedReceipt, renderedVisit) {
        mutableStateOf<WatchLessonMount?>(null)
    }

    val loadedWatchCatalog = catalogState as? WatchCatalogState.Loaded
    fun openLesson(lesson: MediaLesson, catalog: MediaCatalog) {
        val source = renderedReceipt ?: return
        val visit = renderedVisit ?: return
        if (ownsCatalogAttempt() && catalogState === loadedWatchCatalog && currentRoute(source, visit) &&
            catalog.findLesson(lesson.id) === lesson && segment == WatchSegment.VIDEOS) {
            activeLesson = WatchLessonMount(lesson, catalog, source, visit, !blindListenFirst)
        }
    }

    val currentMount: (WatchLessonMount) -> Boolean = { mount ->
        activeLesson === mount && ownsCatalogAttempt() && catalogState === loadedWatchCatalog &&
            loadedWatchCatalog?.catalog === mount.catalog && mount.catalog.findLesson(mount.lesson.id) === mount.lesson &&
            segment == WatchSegment.VIDEOS && currentRoute(mount.receipt, mount.visit)
    }

    fun openCompanion(expectedSegment: WatchSegment, action: () -> Unit) {
        val source = renderedReceipt ?: return
        val visit = renderedVisit ?: return
        if (segment != expectedSegment || !currentRoute(source, visit)) return
        activeLesson = null
        visit.revoke()
        if (routeVisit === visit) routeVisit = null
        action()
    }

    fun selectSegment(next: WatchSegment) {
        if (segment != next) {
            activeLesson = null
            segment = next
        }
    }

    LaunchedEffect(initialLessonId, requestedAttempt, loadedWatchCatalog, renderedReceipt, renderedVisit) {
        val loaded = loadedWatchCatalog?.catalog ?: return@LaunchedEffect
        if (initialLessonId.isBlank()) return@LaunchedEffect
        val found = loaded.findLesson(initialLessonId)
            ?: loaded.lessonsForSeries(initialLessonId).firstOrNull()
        currentCoroutineContext().ensureActive()
        val source = renderedReceipt ?: return@LaunchedEffect
        val visit = renderedVisit ?: return@LaunchedEffect
        if (ownsCatalogAttempt() && catalogState === loadedWatchCatalog && currentLessonId == initialLessonId &&
            currentRoute(source, visit)) {
            if (found != null) {
                selectSegment(WatchSegment.VIDEOS)
                openLesson(found, loaded)
            }
            consumeCurrentLessonId()
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.tab_watch), fontWeight = FontWeight.Bold) },
                actions = { headerActions() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize()
                .padding(
                    top = padding.calculateTopPadding()
                ),
        ) {
            AdaptiveChipRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = segment == WatchSegment.VIDEOS,
                    onClick = { selectSegment(WatchSegment.VIDEOS) },
                    label = { Text(stringResource(R.string.watch_segment_videos)) },
                )
                FilterChip(
                    selected = segment == WatchSegment.LISTEN,
                    onClick = { selectSegment(WatchSegment.LISTEN) },
                    label = { Text(stringResource(R.string.watch_segment_listen)) },
                )
                FilterChip(
                    selected = segment == WatchSegment.READ,
                    onClick = { selectSegment(WatchSegment.READ) },
                    label = { Text(stringResource(R.string.watch_segment_read)) },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (segment) {
                    WatchSegment.VIDEOS -> {
                        item(key = "dialogue_header") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Headphones,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(26.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.loc_learning_audio_dialogues),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.loc_learning_audio_dialogues_sub),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FilterChip(
                                        selected = blindListenFirst,
                                        onClick = { blindListenFirst = !blindListenFirst },
                                        label = { Text(stringResource(R.string.loc_learning_blind_listen)) },
                                    )
                                }
                            }
                        }

                        val loadedCatalog = loadedWatchCatalog?.catalog
                        if (loadedCatalog != null && (renderedReceipt == null || renderedVisit == null ||
                                !currentRoute(renderedReceipt, renderedVisit))) {
                            item(key = "owner_unavailable") {
                                Text(stringResource(R.string.wordgame_session_unavailable),
                                    modifier = Modifier.fillMaxWidth().padding(16.dp))
                            }
                        }
                        if (catalogState == WatchCatalogState.Unavailable) {
                            item(key = "catalog_unavailable") {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(stringResource(R.string.watch_local_catalog_unavailable))
                                    TextButton(onClick = {
                                        if (ownsCatalogAttempt() && catalogState == WatchCatalogState.Unavailable) {
                                            catalogAttempt = Any()
                                        }
                                    }) {
                                        Text(stringResource(R.string.watch_local_catalog_retry))
                                    }
                                }
                            }
                        } else if (loadedCatalog == null) {
                            item(key = "loading") {
                                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        } else if (loadedCatalog.lessons.isEmpty()) {
                            item(key = "catalog_empty") {
                                Text(
                                    stringResource(R.string.watch_local_catalog_empty),
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                )
                            }
                        } else {
                            items(loadedCatalog.series, key = { it.id }) { series ->
                                val seriesLessons = remember(loadedCatalog, series.id) {
                                    loadedCatalog.lessonsForSeries(series.id)
                                }
                                // Legacy progress rows have no catalog/version fingerprint.
                                // Do not reinterpret them as current lesson completion.
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = series.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                            ) {
                                                Text(
                                                    text = "${series.cefrLevel} · ${seriesLessons.size}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                )
                                            }
                                        }

                                        Text(
                                            text = series.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )

                                        seriesLessons.forEach { lesson ->
                                            Surface(
                                                onClick = { openLesson(lesson, loadedCatalog) },
                                                enabled = renderedReceipt != null && renderedVisit != null &&
                                                    currentRoute(renderedReceipt, renderedVisit),
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = "${lesson.sequenceNo}. ${lesson.title}",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                        Text(
                                                            text = lesson.objective,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                    Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.loc_learning_open_lesson),
                                                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    WatchSegment.LISTEN -> {
                        item(key = "listen_card") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Headphones,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            stringResource(R.string.listening_mode_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        stringResource(R.string.listening_mode_sub),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Button(
                                        enabled = renderedReceipt != null && renderedVisit != null &&
                                            currentRoute(renderedReceipt, renderedVisit),
                                        onClick = { openCompanion(WatchSegment.LISTEN, onOpenListeningSession) },
                                    ) {
                                        Text(stringResource(R.string.study_action))
                                    }
                                }
                            }
                        }
                    }

                    WatchSegment.READ -> {
                        item(key = "read_card") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            stringResource(R.string.reader_mode_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        stringResource(R.string.reader_mode_sub),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Button(
                                        enabled = renderedReceipt != null && renderedVisit != null &&
                                            currentRoute(renderedReceipt, renderedVisit),
                                        onClick = { openCompanion(WatchSegment.READ, onOpenReader) },
                                    ) {
                                        Text(stringResource(R.string.study_action))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeLesson?.takeIf(currentMount)?.let { mount ->
        androidx.compose.runtime.key(mount) {
            MediaLessonPlayerSheet(
                lesson = mount.lesson,
                initialShowCaptions = mount.initialCaptions,
                current = { currentMount(mount) },
                onDismiss = { if (activeLesson === mount) activeLesson = null },
            )
        }
    }
}

/** Local asset path only, no network URI or traversal. */
internal fun watchAudioAssetPath(raw: String): String? {
    val path = raw.trim().removePrefix("/")
    if (path.isBlank() || ':' in path || '\\' in path || '\u0000' in path ||
        path.split('/').any { it.isBlank() || it == "." || it == ".." }) return null
    return if (path.startsWith("audio/")) path else "audio/$path"
}

internal data class WatchPlaybackRequest(
    val id: Long, val startMs: Long, val endMs: Long?, val initiallyHidden: Boolean,
)

/** Evidence from actual successful player events, never a timer/TTS stand-in.
 * Even this does not establish physical audibility or durable lesson credit. */
internal class WatchLocalPlaybackEvidence {
    private var generation = 0L
    private var active: WatchPlaybackRequest? = null
    private var confirmed = false
    private var blindCandidate = false
    private var captionsWereVisible = false
    private var duration = 0L
    private var exactOrigin = false
    private var lastPositionMs: Long? = null
    var fullPlaybackObserved = false
        private set
    var blindPlaybackObserved = false
        private set

    fun request(startMs: Long, endMs: Long?, durationMs: Long,
                captionsHidden: Boolean): WatchPlaybackRequest? {
        if (active != null || generation == Long.MAX_VALUE || durationMs <= 0L || startMs !in 0L until durationMs ||
            endMs?.let { it <= startMs || it > durationMs } == true) return null
        generation += 1
        val request = WatchPlaybackRequest(generation, startMs, endMs, captionsHidden)
        if (!captionsHidden) captionsWereVisible = true
        active = request
        duration = durationMs
        confirmed = false
        exactOrigin = false
        blindCandidate = false
        lastPositionMs = null
        return request
    }

    fun confirmStarted(request: WatchPlaybackRequest, actualStartMs: Long,
                       isPlaying: Boolean, captionsHidden: Boolean): Boolean {
        if (active != request || confirmed || !isPlaying || actualStartMs !in 0L until duration ||
            kotlin.math.abs(actualStartMs - request.startMs) > 200L) return false
        confirmed = true
        lastPositionMs = actualStartMs
        exactOrigin = request.startMs == 0L && actualStartMs == 0L && request.endMs == null
        blindCandidate = exactOrigin && request.initiallyHidden && captionsHidden && !captionsWereVisible
        return true
    }

    /** A stale request cannot retire the current one. A current request
     * with uncertain/backward/out-of-range progression loses admission. */
    fun observePosition(request: WatchPlaybackRequest, positionMs: Long, durationMs: Long): Boolean {
        if (active != request) return false
        val previous = lastPositionMs
        if (!confirmed || previous == null || durationMs != duration || positionMs !in 0L..duration ||
            positionMs < previous) {
            interrupt()
            return false
        }
        lastPositionMs = positionMs
        return true
    }

    fun revealCaptions() {
        captionsWereVisible = true
        blindCandidate = false
    }

    fun interrupt() {
        active = null
        confirmed = false
        exactOrigin = false
        blindCandidate = false
        lastPositionMs = null
    }

    fun complete(request: WatchPlaybackRequest, lastPositionMs: Long,
                 durationMs: Long, actualCompletionCallback: Boolean, terminalPlayerStopped: Boolean): Boolean {
        if (active != request) return false
        val terminal = actualCompletionCallback && terminalPlayerStopped &&
            durationMs == duration && duration > 0L && lastPositionMs == duration &&
            observePosition(request, lastPositionMs, durationMs)
        val whole = terminal && exactOrigin
        if (whole) {
            fullPlaybackObserved = true
            blindPlaybackObserved = blindPlaybackObserved || blindCandidate
        }
        interrupt()
        return whole
    }
}

/** Current transcript highlighting uses the validated decoder position while
 * actually playing, never a requested selection or a pending prepare/seek. */
internal fun watchObservedCueIndex(cues: List<MediaCue>, positionMs: Long, decoderPlaying: Boolean): Int {
    if (!decoderPlaying || positionMs < 0L) return -1
    return cues.indexOfLast { positionMs >= it.startMs && positionMs < it.endMs }
}

/** One immutable intent and one fresh decoder object per explicit Play/cue action. */
private class WatchPlaybackIntent(val startMs: Long, val endMs: Long?, val initiallyHidden: Boolean)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MediaLessonPlayerSheet(
    lesson: MediaLesson,
    initialShowCaptions: Boolean,
    current: () -> Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentAdmission by rememberUpdatedState(current)
    fun admitted(): Boolean = lifecycle.currentState == Lifecycle.State.RESUMED && currentAdmission()
    // Replay selection persists independently of actual current playback.
    var selectedCueIndex by remember { mutableIntStateOf(0) }
    var observedCueIndex by remember { mutableIntStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var speechRate by remember { mutableFloatStateOf(1.0f) }
    var showCaptions by remember { mutableStateOf(initialShowCaptions) }
    val selectedAnswers = remember { mutableStateMapOf<String, String>() }
    var quizSubmitted by remember { mutableStateOf(false) }
    var localScore by remember { mutableIntStateOf(0) }

    val assetPath = remember(lesson) { watchAudioAssetPath(lesson.audioOnlyUrl) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var audioIntent by remember { mutableStateOf<WatchPlaybackIntent?>(null) }
    var audioPrepared by remember { mutableStateOf(false) }
    var audioUnavailable by remember { mutableStateOf(assetPath == null) }
    var durationMs by remember { mutableStateOf(0L) }
    var pendingSeek by remember { mutableStateOf<WatchPlaybackRequest?>(null) }
    var playingRequest by remember { mutableStateOf<WatchPlaybackRequest?>(null) }
    val evidence = remember { WatchLocalPlaybackEvidence().also { if (initialShowCaptions) it.revealCaptions() } }

    fun releaseAudio(unavailable: Boolean = false) {
        val old = mediaPlayer
        // Revoke identity before any callback/release. Late prepared, seek,
        // completion or error events from this object cannot revive playback.
        mediaPlayer = null
        audioIntent = null
        pendingSeek = null
        playingRequest = null
        audioPrepared = false
        isPlaying = false
        observedCueIndex = -1
        durationMs = 0L
        evidence.interrupt()
        if (unavailable) {
            audioUnavailable = true
            showCaptions = true
            evidence.revealCaptions()
        }
        old?.let { player ->
            runCatching { player.setOnPreparedListener(null) }
            runCatching { player.setOnSeekCompleteListener(null) }
            runCatching { player.setOnCompletionListener(null) }
            runCatching { player.setOnErrorListener(null) }
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    fun applyRate(player: MediaPlayer, rate: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return rate == 1.0f
        return runCatching {
            player.playbackParams = PlaybackParams().apply { setSpeed(rate) }
            player.playbackParams.speed == rate && player.isPlaying
        }.getOrDefault(false)
    }

    DisposableEffect(lesson, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) releaseAudio()
        }
        lifecycle.addObserver(observer)
        if (assetPath == null && admitted()) {
            showCaptions = true
            evidence.revealCaptions()
        }
        onDispose {
            lifecycle.removeObserver(observer)
            releaseAudio()
        }
    }

    fun ownsPlayer(player: MediaPlayer, intent: WatchPlaybackIntent): Boolean =
        mediaPlayer === player && audioIntent === intent

    fun canRequestPlayback(): Boolean = admitted() && assetPath != null && !audioUnavailable &&
        (audioIntent == null || isPlaying)

    fun stopPlayback() {
        // Never reuse an interrupted decoder. The next explicit action
        // prepares its own fresh object and cannot inherit late callbacks.
        releaseAudio()
    }

    fun requestPlayback(startMs: Long, endMs: Long?): Boolean {
        val path = assetPath ?: return false
        if (!canRequestPlayback() || startMs < 0L || endMs?.let { it <= startMs } == true) return false
        if (audioIntent != null || mediaPlayer != null) releaseAudio()
        if (!admitted()) return false
        val intent = WatchPlaybackIntent(startMs, endMs, !showCaptions)
        val player = runCatching { MediaPlayer() }.getOrNull()
        if (player == null) {
            releaseAudio(unavailable = admitted())
            return false
        }
        audioIntent = intent
        mediaPlayer = player
        player.setOnPreparedListener { mp ->
            if (ownsPlayer(mp, intent)) {
                if (!admitted() || audioPrepared || pendingSeek != null || playingRequest != null) {
                    releaseAudio(unavailable = admitted())
                } else {
                    val actualDuration = runCatching { mp.duration.toLong() }.getOrDefault(0L)
                    val request = evidence.request(intent.startMs, intent.endMs, actualDuration, intent.initiallyHidden)
                    if (request == null) {
                        releaseAudio(unavailable = true)
                    } else {
                        durationMs = actualDuration
                        audioPrepared = true
                        pendingSeek = request
                        val issued = runCatching {
                            if (!admitted() || !ownsPlayer(mp, intent)) return@runCatching false
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                                mp.seekTo(request.startMs, MediaPlayer.SEEK_CLOSEST)
                            else mp.seekTo(request.startMs.toInt())
                            true
                        }.getOrDefault(false)
                        if (!issued) releaseAudio(unavailable = admitted())
                    }
                }
            }
        }
        player.setOnSeekCompleteListener { mp ->
            if (ownsPlayer(mp, intent)) {
                val request = pendingSeek
                if (!admitted() || request == null || !audioPrepared || playingRequest != null) {
                    releaseAudio(unavailable = admitted())
                } else {
                    val actualStart = runCatching { mp.currentPosition.toLong() }.getOrDefault(-1L)
                    val started = runCatching {
                        if (!admitted() || !ownsPlayer(mp, intent) || actualStart !in 0L until durationMs ||
                            kotlin.math.abs(actualStart - request.startMs) > 200L) return@runCatching false
                        mp.start()
                        applyRate(mp, speechRate) && mp.isPlaying
                    }.getOrDefault(false)
                    if (!admitted() || !evidence.confirmStarted(request, actualStart, started, !showCaptions)) {
                        releaseAudio(unavailable = admitted())
                    } else {
                        pendingSeek = null
                        playingRequest = request
                        isPlaying = true
                    }
                }
            }
        }
        player.setOnCompletionListener { mp ->
            if (ownsPlayer(mp, intent)) {
                val request = playingRequest
                val position = runCatching { mp.currentPosition.toLong() }.getOrDefault(-1L)
                val actualDuration = runCatching { mp.duration.toLong() }.getOrDefault(0L)
                // A completion callback alone is not terminal evidence.
                // Never clear UI while the decoder may still be playing.
                val terminalStopped = runCatching { !mp.isPlaying }.getOrDefault(false)
                if (!admitted() || request == null || !isPlaying || pendingSeek != null ||
                    !terminalStopped || actualDuration != durationMs || position != actualDuration ||
                    !evidence.observePosition(request, position, actualDuration)) {
                    releaseAudio(unavailable = admitted())
                } else {
                    val whole = evidence.complete(request, position, actualDuration,
                        actualCompletionCallback = true, terminalPlayerStopped = true)
                    releaseAudio()
                    if (whole && admitted()) {
                        showCaptions = true
                        evidence.revealCaptions()
                    }
                }
            }
        }
        player.setOnErrorListener { mp, _, _ ->
            if (ownsPlayer(mp, intent)) releaseAudio(unavailable = admitted())
            true
        }
        // Only APK-local descriptor, one actual decoder for this request.
        // No blocking prepare(), TTS substitution, or retry on ambiguous state.
        val issued = runCatching {
            context.assets.openFd(path).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            if (!admitted() || !ownsPlayer(player, intent)) return@runCatching false
            player.prepareAsync()
            true
        }.getOrDefault(false)
        if (!issued) releaseAudio(unavailable = admitted())
        return issued
    }

    fun playFromCue(idx: Int) {
        val cue = lesson.cues.getOrNull(idx) ?: return
        if (requestPlayback(cue.startMs, cue.endMs)) selectedCueIndex = idx
    }

    // Bounded prepare/seek; no synthetic success or retry. Closed decoder
    // identity means late messages cannot begin or complete a later request.
    LaunchedEffect(audioIntent, mediaPlayer, audioPrepared) {
        val intent = audioIntent ?: return@LaunchedEffect
        val player = mediaPlayer ?: return@LaunchedEffect
        if (audioPrepared) return@LaunchedEffect
        delay(8000)
        if (ownsPlayer(player, intent) && !audioPrepared) releaseAudio(unavailable = admitted())
    }
    LaunchedEffect(pendingSeek, audioIntent, mediaPlayer) {
        val request = pendingSeek ?: return@LaunchedEffect
        val intent = audioIntent ?: return@LaunchedEffect
        val player = mediaPlayer ?: return@LaunchedEffect
        delay(3000)
        if (pendingSeek == request && ownsPlayer(player, intent)) releaseAudio(unavailable = admitted())
    }

    // Genuine player position, monotonic and bounded by the actual duration.
    // No cue reveal or completion from a backwards/unknown observation.
    LaunchedEffect(isPlaying, playingRequest, audioIntent, mediaPlayer) {
        val request = playingRequest ?: return@LaunchedEffect
        val intent = audioIntent ?: return@LaunchedEffect
        val player = mediaPlayer ?: return@LaunchedEffect
        while (isPlaying && playingRequest == request && ownsPlayer(player, intent)) {
            if (!admitted()) { releaseAudio(); return@LaunchedEffect }
            val position = runCatching { player.currentPosition.toLong() }.getOrDefault(-1L)
            val actualDuration = runCatching { player.duration.toLong() }.getOrDefault(0L)
            if (actualDuration != durationMs || !evidence.observePosition(request, position, actualDuration)) {
                releaseAudio(unavailable = true); return@LaunchedEffect
            }
            if (request.endMs?.let { position >= it } == true) {
                stopPlayback()
                break
            }
            val decoderPlaying = runCatching { player.isPlaying }.getOrDefault(false)
            observedCueIndex = watchObservedCueIndex(lesson.cues, position, decoderPlaying)
            if (observedCueIndex >= 0) selectedCueIndex = observedCueIndex
            if (!decoderPlaying) {
                // Allow a queued genuine completion callback one turn.
                delay(100)
                if (isPlaying && playingRequest == request && ownsPlayer(player, intent)) {
                    releaseAudio(unavailable = admitted())
                }
                break
            }
            delay(100)
        }
    }

    val audioBusy = audioIntent != null && !isPlaying

    ModalBottomSheet(onDismissRequest = {
        releaseAudio()
        onDismiss()
    }) {
        if (!admitted()) {
            Text(stringResource(R.string.wordgame_session_unavailable), modifier = Modifier.padding(20.dp))
            return@ModalBottomSheet
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = lesson.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${lesson.cefrLevel} · ${lesson.objective}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canRequestPlayback(),
                            onClick = {
                                if (!admitted() || !canRequestPlayback()) return@Button
                                if (isPlaying) stopPlayback()
                                else requestPlayback(0L, null)
                            },
                        ) {
                            if (!isPlaying) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(if (isPlaying) stringResource(R.string.watch_stop_audio)
                                else stringResource(R.string.listening_play_audio))
                        }
                        IconButton(enabled = canRequestPlayback(),
                            onClick = { playFromCue(selectedCueIndex) }) {
                            Icon(Icons.Filled.Replay, contentDescription = stringResource(R.string.loc_learning_replay_line))
                        }
                    }
                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = speechRate == 0.75f,
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !audioBusy &&
                                !audioUnavailable && assetPath != null && admitted(),
                            onClick = {
                                if (admitted() && !audioBusy && !audioUnavailable && assetPath != null &&
                                    (audioIntent == null || isPlaying)) {
                                    val next = if (speechRate == 0.75f) 1.0f else 0.75f
                                    val player = mediaPlayer
                                    if (!isPlaying || player != null && applyRate(player, next)) speechRate = next
                                    else releaseAudio(unavailable = true)
                                }
                            },
                            label = { Text(if (speechRate == 0.75f) "0.75x" else "1.0x") },
                        )
                        FilterChip(
                            selected = showCaptions,
                            enabled = admitted(),
                            onClick = {
                                if (admitted()) {
                                    showCaptions = !showCaptions
                                    if (showCaptions) evidence.revealCaptions()
                                }
                            },
                            leadingIcon = { Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (showCaptions) "Captions" else "Show") },
                        )
                    }
                }
            }

            if (audioUnavailable) {
                Text(stringResource(R.string.watch_audio_unavailable_read),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (audioBusy) {
                CircularProgressIndicator(Modifier.size(24.dp))
            }

            if (showCaptions) {
                Text(stringResource(R.string.loc_learning_transcript), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                lesson.cues.forEachIndexed { idx, cue ->
                    val isCurrent = isPlaying && playingRequest != null && pendingSeek == null &&
                        idx == observedCueIndex
                    Surface(
                        onClick = { playFromCue(idx) },
                        enabled = canRequestPlayback(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(cue.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (assetPath != null && !audioUnavailable) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (lesson.questions.isNotEmpty()) {
                HorizontalDivider(thickness = 0.5.dp)
                Text(stringResource(R.string.loc_learning_comprehension), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.watch_local_self_check_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                lesson.questions.forEach { q ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${q.sequenceNo}. ${q.prompt}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                val matchingCue = lesson.cues.indexOfFirst {
                                    it.startMs >= q.segmentStartMs && it.startMs < q.segmentEndMs &&
                                        it.endMs <= q.segmentEndMs
                                }
                                if (matchingCue >= 0) {
                                    TextButton(enabled = canRequestPlayback(),
                                        onClick = { playFromCue(matchingCue) }) {
                                        Text(stringResource(R.string.loc_learning_replay_cue))
                                    }
                                }
                            }
                            if (q.isGapFill) {
                                val input = selectedAnswers[q.id].orEmpty()
                                AssessmentKeyboard {
                                    OutlinedTextField(keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                        value = input,
                                        onValueChange = { if (admitted() && !quizSubmitted) selectedAnswers[q.id] = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = admitted() && !quizSubmitted,
                                        singleLine = true,
                                        label = { Text(stringResource(R.string.diagnostic_blank_number, 1)) },
                                    )
                                }
                                if (quizSubmitted) {
                                    Text(if (q.matches(input)) "✓" else "✗")
                                }
                            }
                            if (!q.isGapFill) q.options.forEach { opt ->
                                val picked = selectedAnswers[q.id] == opt
                                val isAnswer = q.matches(opt)
                                FilterChip(
                                    selected = picked,
                                    enabled = admitted() && !quizSubmitted,
                                    onClick = { if (admitted() && !quizSubmitted && opt in q.options) selectedAnswers[q.id] = opt },
                                    label = {
                                        val suffix = when {
                                            quizSubmitted && isAnswer -> " ✓"
                                            quizSubmitted && picked && !isAnswer -> " ✗"
                                            else -> ""
                                        }
                                        Text("$opt$suffix")
                                    },
                                )
                            }
                            if (quizSubmitted && q.explanation.isNotBlank()) {
                                Text(q.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (!quizSubmitted) {
                    Button(
                        enabled = admitted() && !audioBusy &&
                            lesson.questions.all { it.isAnswered(selectedAnswers[it.id]) },
                        onClick = {
                            if (!admitted() || (audioIntent != null && !isPlaying) || quizSubmitted ||
                                lesson.questions.any { !it.isAnswered(selectedAnswers[it.id]) }) return@Button
                            if (audioIntent != null) stopPlayback()
                            localScore = lesson.questions.count { q -> q.matches(selectedAnswers[q.id]) }
                            quizSubmitted = true
                            // Local comprehension feedback only. Existing
                            // MediaLessonProgress rows lack a lesson/version
                            // identity; no durable score/completion/blind write.
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.submit))
                    }
                } else {
                    Text(stringResource(R.string.placement_score, localScore, lesson.questions.size),
                        style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = {
                            releaseAudio()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.game_done))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
