package com.shohlabs.langlearn.ui.watch

import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.media.MediaCatalog
import com.shohlabs.langlearn.data.media.MediaCatalogRepository
import com.shohlabs.langlearn.data.media.MediaLesson
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.MediaLessonProgressEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.TtsSpeaker
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

enum class WatchSegment { VIDEOS, LISTEN, READ }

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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speaker = rememberTtsSpeaker()
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val mediaProgressList by userData.mediaProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val progressByLesson = remember(mediaProgressList) { mediaProgressList.associateBy { it.lessonId } }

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
    var activeLesson by remember(mediaCatalog, requestedAttempt) { mutableStateOf<MediaLesson?>(null) }
    var tokenLookupDetail by remember { mutableStateOf<EntryDetail?>(null) }

    val loadedWatchCatalog = catalogState as? WatchCatalogState.Loaded
    LaunchedEffect(initialLessonId, requestedAttempt, loadedWatchCatalog) {
        val loaded = loadedWatchCatalog?.catalog ?: return@LaunchedEffect
        if (initialLessonId.isBlank()) return@LaunchedEffect
        val found = loaded.findLesson(initialLessonId)
            ?: loaded.lessonsForSeries(initialLessonId).firstOrNull()
        currentCoroutineContext().ensureActive()
        if (ownsCatalogAttempt() && catalogState === loadedWatchCatalog && currentLessonId == initialLessonId) {
            if (found != null) activeLesson = found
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
                    onClick = { segment = WatchSegment.VIDEOS },
                    label = { Text(stringResource(R.string.watch_segment_videos)) },
                )
                FilterChip(
                    selected = segment == WatchSegment.LISTEN,
                    onClick = { segment = WatchSegment.LISTEN },
                    label = { Text(stringResource(R.string.watch_segment_listen)) },
                )
                FilterChip(
                    selected = segment == WatchSegment.READ,
                    onClick = { segment = WatchSegment.READ },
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
                                            text = "Audio & Dialogue Passages",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = "Offline situational dialogues with synchronized captions, tap-to-save vocabulary, and cue-level comprehension checks.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FilterChip(
                                        selected = blindListenFirst,
                                        onClick = { blindListenFirst = !blindListenFirst },
                                        label = { Text("Blind Listen First (hide captions initially)") },
                                    )
                                }
                            }
                        }

                        val loadedCatalog = loadedWatchCatalog?.catalog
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
                                val completedCount = seriesLessons.count { progressByLesson[it.id]?.completed == true }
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
                                                    text = "${series.cefrLevel} · $completedCount/${seriesLessons.size}",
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
                                            val prog = progressByLesson[lesson.id]
                                            Surface(
                                                onClick = {
                                                    if (ownsCatalogAttempt() && catalogState === loadedWatchCatalog) {
                                                        activeLesson = lesson
                                                    }
                                                },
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
                                                    if (prog?.completed == true) {
                                                        Icon(
                                                            Icons.Filled.CheckCircle,
                                                            contentDescription = "Completed",
                                                            tint = LocalExtendedColors.current.success,
                                                            modifier = Modifier.size(20.dp),
                                                        )
                                                    } else {
                                                        Icon(
                                                            Icons.Filled.PlayArrow,
                                                            contentDescription = "Open Lesson",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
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
                                    Button(onClick = onOpenListeningSession) {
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
                                    Button(onClick = onOpenReader) {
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

    activeLesson?.let { lesson ->
        MediaLessonPlayerSheet(
            lesson = lesson,
            speaker = speaker,
            initialShowCaptions = !blindListenFirst,
            onDismiss = { activeLesson = null },
            onTapToken = { entryId, word ->
                scope.launch {
                    val detail = if (entryId > 0) {
                        dictionary.detail(entryId, mode)
                    } else null
                    val resolved = detail ?: dictionary.search(word, mode, limit = 1)
                        .results.firstOrNull()?.let { dictionary.detail(it.id, mode) }
                    if (resolved != null) {
                        tokenLookupDetail = resolved
                    } else {
                        Toast.makeText(context, "No dictionary match for '$word'", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onSaveProgress = { scorePct, lastPositionMs, blindListenDone ->
                scope.launch {
                    val existing = progressByLesson[lesson.id]
                    userData.saveMediaLessonProgress(
                        MediaLessonProgressEntity(
                            lessonId = lesson.id,
                            seriesId = lesson.seriesId,
                            lastPositionMs = lastPositionMs,
                            blindListenDone = (existing?.blindListenDone ?: false) || blindListenDone,
                            comprehensionScorePct = maxOf(existing?.comprehensionScorePct ?: 0, scorePct),
                            completed = true,
                            downloadedBytes = existing?.downloadedBytes ?: 0L,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    Toast.makeText(context, "Saved '${lesson.title}' ($scorePct%)", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    tokenLookupDetail?.let { detail ->
        ModalBottomSheet(onDismissRequest = { tokenLookupDetail = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = detail.entry.headword,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                val transList = detail.translations[mode.translationTarget(detail.entry.language)].orEmpty()
                if (transList.isNotEmpty()) {
                    Text(
                        text = transList.joinToString(", ") { it.headword },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                val preview = transList.firstOrNull()?.headword ?: detail.entry.headword
                                userData.queueWordForPractice(
                                    entryId = detail.entry.id,
                                    language = detail.entry.language,
                                    headword = detail.entry.headword,
                                    preview = preview,
                                )
                                Toast.makeText(context, "Saved '${detail.entry.headword}' to FSRS", Toast.LENGTH_SHORT).show()
                                tokenLookupDetail = null
                            }
                        },
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save to Flashcards")
                    }
                    OutlinedButton(
                        onClick = {
                            val id = detail.entry.id
                            tokenLookupDetail = null
                            activeLesson = null
                            onOpenEntry(id)
                        },
                    ) {
                        Text("Full Entry")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MediaLessonPlayerSheet(
    lesson: MediaLesson,
    speaker: TtsSpeaker,
    initialShowCaptions: Boolean,
    onDismiss: () -> Unit,
    onTapToken: (entryId: Long, word: String) -> Unit,
    onSaveProgress: (scorePct: Int, lastPositionMs: Long, blindListenDone: Boolean) -> Unit,
) {
    val context = LocalContext.current
    var activeCueIndex by remember(lesson.id) { mutableIntStateOf(0) }
    var isPlaying by remember(lesson.id) { mutableStateOf(false) }
    var speechRate by remember(lesson.id) { mutableFloatStateOf(1.0f) }
    var showCaptions by remember(lesson.id) { mutableStateOf(initialShowCaptions) }
    val selectedAnswers = remember(lesson.id) { mutableStateMapOf<String, String>() }
    var quizSubmitted by remember(lesson.id) { mutableStateOf(false) }

    var mediaPlayer by remember(lesson.id) { mutableStateOf<MediaPlayer?>(null) }
    var audioPrepared by remember(lesson.id) { mutableStateOf(false) }
    var cueStopAtMs by remember(lesson.id) { mutableStateOf<Long?>(null) }

    fun applyRate(player: MediaPlayer, rate: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { player.playbackParams = PlaybackParams().apply { setSpeed(rate) } }
        }
    }

    DisposableEffect(lesson.id) {
        val assetPath = lesson.audioOnlyUrl.trim().removePrefix("/").let {
            if (it.isBlank()) "" else if (it.startsWith("audio/")) it else "audio/$it"
        }
        val player = MediaPlayer()
        val ready = if (assetPath.isNotBlank()) {
            runCatching {
                context.assets.openFd(assetPath).use { afd ->
                    player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
                player.prepare()
                player.setOnCompletionListener {
                    isPlaying = false
                    cueStopAtMs = null
                    showCaptions = true
                }
                true
            }.getOrDefault(false)
        } else false

        if (ready) {
            mediaPlayer = player
            audioPrepared = true
        } else {
            runCatching { player.release() }
            mediaPlayer = null
            audioPrepared = false
        }

        onDispose {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
            mediaPlayer = null
            audioPrepared = false
            isPlaying = false
        }
    }

    fun playFromCue(idx: Int, singleCueOnly: Boolean) {
        val cue = lesson.cues.getOrNull(idx) ?: return
        activeCueIndex = idx
        val mp = mediaPlayer
        if (audioPrepared && mp != null) {
            runCatching {
                cueStopAtMs = if (singleCueOnly) cue.endMs else null
                mp.seekTo(cue.startMs.toInt().coerceAtLeast(0))
                mp.start()
                applyRate(mp, speechRate)
                isPlaying = true
                return
            }
        }
        speaker.speak(cue.text, Language.ENGLISH, speechRate, "watch_cue_${lesson.id}_$idx")
    }

    LaunchedEffect(isPlaying, audioPrepared, speechRate) {
        val mp = mediaPlayer
        if (!isPlaying) {
            if (audioPrepared && mp != null) {
                runCatching { if (mp.isPlaying) mp.pause() }
            }
            return@LaunchedEffect
        }
        if (audioPrepared && mp != null) {
            runCatching {
                if (!mp.isPlaying) {
                    mp.start()
                }
                applyRate(mp, speechRate)
            }
            while (isPlaying) {
                val posMs = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                val stopAt = cueStopAtMs
                if (stopAt != null && posMs >= stopAt) {
                    runCatching { mp.pause() }
                    cueStopAtMs = null
                    isPlaying = false
                    break
                }
                val matchingIdx = lesson.cues.indexOfLast { posMs >= it.startMs }
                if (matchingIdx >= 0 && matchingIdx != activeCueIndex) {
                    activeCueIndex = matchingIdx
                }
                if (runCatching { !mp.isPlaying }.getOrDefault(true)) {
                    isPlaying = false
                    showCaptions = true
                    break
                }
                delay(70L)
            }
        } else {
            // Fallback only when bundled lesson MP3 is unavailable
            while (isPlaying) {
                val cue = lesson.cues.getOrNull(activeCueIndex)
                if (cue == null) {
                    isPlaying = false
                    break
                }
                speaker.speak(cue.text, Language.ENGLISH, speechRate, "watch_${lesson.id}_$activeCueIndex")
                val durationMs = ((cue.endMs - cue.startMs).coerceIn(2400L, 6500L) / speechRate).toLong()
                delay(durationMs)
                if (!isPlaying) break
                if (activeCueIndex < lesson.cues.lastIndex) {
                    activeCueIndex += 1
                } else {
                    isPlaying = false
                    showCaptions = true
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = {
        isPlaying = false
        onDismiss()
    }) {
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
                            onClick = {
                                if (!isPlaying) {
                                    if (activeCueIndex >= lesson.cues.size) activeCueIndex = 0
                                    cueStopAtMs = null
                                    if (audioPrepared && mediaPlayer != null) {
                                        val startMs = lesson.cues.getOrNull(activeCueIndex)?.startMs?.toInt() ?: 0
                                        runCatching {
                                            if (mediaPlayer!!.currentPosition >= mediaPlayer!!.duration - 200) {
                                                mediaPlayer!!.seekTo(0)
                                                activeCueIndex = 0
                                            } else if (activeCueIndex == 0 && mediaPlayer!!.currentPosition == 0) {
                                                mediaPlayer!!.seekTo(startMs)
                                            }
                                        }
                                    }
                                }
                                isPlaying = !isPlaying
                            },
                        ) {
                            Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPlaying) "Pause" else "Play Dialogue")
                        }
                        IconButton(onClick = {
                            playFromCue(activeCueIndex, singleCueOnly = true)
                        }) {
                            Icon(Icons.Filled.Replay, contentDescription = "Replay line")
                        }
                    }
                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = speechRate == 0.75f,
                            onClick = { speechRate = if (speechRate == 0.75f) 1.0f else 0.75f },
                            label = { Text(if (speechRate == 0.75f) "0.75x" else "1.0x") },
                        )
                        FilterChip(
                            selected = showCaptions,
                            onClick = { showCaptions = !showCaptions },
                            leadingIcon = { Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (showCaptions) "Captions" else "Show") },
                        )
                    }
                }
            }

            if (showCaptions) {
                Text("Transcript (tap key words to look up & save):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                lesson.cues.forEachIndexed { idx, cue ->
                    val isCurrent = idx == activeCueIndex
                    Surface(
                        onClick = {
                            playFromCue(idx, singleCueOnly = true)
                        },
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
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            if (cue.tokens.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    cue.tokens.forEach { tok ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { onTapToken(tok.entryId, tok.word) },
                                            label = { Text(tok.word) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (lesson.questions.isNotEmpty()) {
                HorizontalDivider(thickness = 0.5.dp)
                Text("Comprehension Check", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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
                                TextButton(onClick = {
                                    val matchingCue = lesson.cues.indexOfFirst { it.startMs >= q.segmentStartMs && it.startMs <= q.segmentEndMs }
                                    playFromCue(if (matchingCue >= 0) matchingCue else 0, singleCueOnly = true)
                                }) {
                                    Text("Replay cue")
                                }
                            }
                            if (q.isGapFill) {
                                val input = selectedAnswers[q.id].orEmpty()
                                OutlinedTextField(
                                    value = input,
                                    onValueChange = { if (!quizSubmitted) selectedAnswers[q.id] = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !quizSubmitted,
                                    singleLine = true,
                                    label = { Text(stringResource(R.string.diagnostic_blank_number, 1)) },
                                )
                                if (quizSubmitted) {
                                    Text(if (q.matches(input)) "✓" else "✗")
                                }
                            }
                            if (!q.isGapFill) q.options.forEach { opt ->
                                val picked = selectedAnswers[q.id] == opt
                                val isAnswer = q.matches(opt)
                                FilterChip(
                                    selected = picked,
                                    enabled = !quizSubmitted,
                                    onClick = { selectedAnswers[q.id] = opt },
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
                        enabled = lesson.questions.all { it.isAnswered(selectedAnswers[it.id]) },
                        onClick = {
                            if (quizSubmitted || lesson.questions.any { !it.isAnswered(selectedAnswers[it.id]) }) return@Button
                            quizSubmitted = true
                            val correctCount = lesson.questions.count { q -> q.matches(selectedAnswers[q.id]) }
                            val pct = ((correctCount * 100) / lesson.questions.size.coerceAtLeast(1)).coerceIn(0, 100)
                            val lastPositionMs = runCatching { mediaPlayer?.currentPosition?.toLong() }.getOrNull()
                                ?: lesson.cues.getOrNull(activeCueIndex)?.startMs
                                ?: 0L
                            onSaveProgress(pct, lastPositionMs, !initialShowCaptions)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Submit & Complete Lesson")
                    }
                } else {
                    TextButton(
                        onClick = {
                            isPlaying = false
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Done")
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
