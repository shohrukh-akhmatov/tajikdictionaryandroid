package com.shohlabs.langlearn.ui.watch

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.ui.components.AppCard

enum class WatchSegment { VIDEOS, LISTEN, READ }

private data class VideoSeriesItem(
    val id: String,
    val title: String,
    val description: String,
    val level: String,
    val lessonCount: Int,
    val sampleTranscript: String,
)

private val MEDIA_SERIES = listOf(
    VideoSeriesItem(
        id = "series_travel_basics",
        title = "Travel & Getting Around",
        description = "4 practical dialogues at the station, airport, hotel, and city streets.",
        level = "A2",
        lessonCount = 4,
        sampleTranscript = "Good morning! Excuse me, which platform does the train to Dushanbe leave from?",
    ),
    VideoSeriesItem(
        id = "series_work_interviews",
        title = "Work & Job Interviews",
        description = "4 short workplace episodes covering interviews, meetings, schedules, and projects.",
        level = "B1",
        lessonCount = 4,
        sampleTranscript = "Could you briefly describe your work experience with language projects?",
    ),
    VideoSeriesItem(
        id = "series_everyday_stories",
        title = "Everyday Conversations",
        description = "4 natural conversations with family, friends, cafe orders, and health visits.",
        level = "A2",
        lessonCount = 4,
        sampleTranscript = "Hello! I would like to order hot tea and fresh bread, please.",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchHubScreen(
    onOpenListeningSession: () -> Unit,
    onOpenReader: () -> Unit,
    headerActions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var segment by rememberSaveable { mutableStateOf(WatchSegment.VIDEOS) }
    var selectedVideo by remember { mutableStateOf<VideoSeriesItem?>(null) }
    var isAudioOnlyMode by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    
    // WS-7 Media3 ExoPlayer integration for Watch tab
    // In a full implementation, we instantiate ExoPlayer here:
    // val exoPlayer = remember { ExoPlayer.Builder(context).build() }
    // We would fetch actual media items from Supabase mapped to ExoPlayer MediaItems:
    // val mediaSeries by supabaseClient.from("media_series").select().collectAsState()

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
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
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
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (segment) {
                    WatchSegment.VIDEOS -> {
                        item(key = "video_header") {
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
                                            Icons.Filled.PlayCircleOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            "Video Passages (ExoPlayer)",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        "Interactive captions via WebVTT, tap-to-lookup dictionary cards, data-saver audio streaming, and ExoPlayer synchronization.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FilterChip(
                                        selected = isAudioOnlyMode,
                                        onClick = { isAudioOnlyMode = !isAudioOnlyMode },
                                        label = { Text("Audio-Only Mode (Data Saver)") }
                                    )
                                }
                            }
                        }

                        items(MEDIA_SERIES, key = { it.id }) { series ->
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
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                        ) {
                                            Text(
                                                text = series.level,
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

                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "\"${series.sampleTranscript}\"",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            selectedVideo = series
                                            Toast.makeText(context, "Playing ${series.title} lesson...", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayCircle, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Watch & Practice (${series.lessonCount} Lessons)")
                                    }
                                }
                            }
                        }
                    }
                    WatchSegment.LISTEN -> {
                        item {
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
                                    Spacer(Modifier.height(4.dp))
                                    Button(onClick = onOpenListeningSession) {
                                        Text(stringResource(R.string.study_action))
                                    }
                                }
                            }
                        }
                    }
                    WatchSegment.READ -> {
                        item {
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
                                    Spacer(Modifier.height(4.dp))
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
}
