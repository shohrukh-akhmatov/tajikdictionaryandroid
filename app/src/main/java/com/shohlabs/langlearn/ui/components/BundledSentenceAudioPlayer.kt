package com.shohlabs.langlearn.ui.components

import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.shohlabs.langlearn.R
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun BundledSentenceAudioPlayer(
    audioFileName: String,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
) {
    val context = LocalContext.current
    val assetPath = remember(audioFileName) {
        val trimmed = audioFileName.trim().removePrefix("/")
        if (trimmed.startsWith("audio/")) trimmed else "audio/$trimmed"
    }
    var mediaPlayer by remember(assetPath) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(assetPath) { mutableStateOf(false) }
    var loadError by remember(assetPath) { mutableStateOf(false) }
    var isPlaying by remember(assetPath) { mutableStateOf(false) }
    var replayCount by remember(assetPath) { mutableIntStateOf(0) }
    var currentSpeed by remember(assetPath) { mutableFloatStateOf(1f) }
    var progress by remember(assetPath) { mutableFloatStateOf(0f) }

    fun applySpeed(player: MediaPlayer, speed: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                player.playbackParams = PlaybackParams().apply { setSpeed(speed) }
            }
        }
    }

    DisposableEffect(assetPath) {
        val player = MediaPlayer()
        mediaPlayer = player
        isPrepared = false
        loadError = false
        isPlaying = false
        progress = 0f

        val ready = runCatching {
            context.assets.openFd(assetPath).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.prepare()
            player.setOnCompletionListener { completed ->
                isPlaying = false
                progress = 1f
                replayCount += 1
                runCatching { completed.seekTo(0) }
            }
            true
        }.getOrDefault(false)

        if (ready) {
            isPrepared = true
            if (autoPlay) {
                runCatching {
                    player.start()
                    applySpeed(player, currentSpeed)
                    isPlaying = true
                }.onFailure { loadError = true }
            }
        } else {
            loadError = true
        }

        onDispose {
            runCatching {
                if (isPrepared && player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
            mediaPlayer = null
            isPrepared = false
            isPlaying = false
        }
    }

    LaunchedEffect(isPlaying, isPrepared) {
        while (isActive && isPlaying && isPrepared) {
            mediaPlayer?.let { player ->
                runCatching {
                    val dur = player.duration
                    if (dur > 0) {
                        progress = (player.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
                    }
                }
            }
            delay(50)
        }
    }

    if (loadError) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        ) {
            Text(
                text = stringResource(R.string.nav_audio_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                enabled = isPrepared,
                onClick = {
                    val player = mediaPlayer ?: return@IconButton
                    if (!isPrepared) return@IconButton
                    runCatching {
                        if (player.isPlaying) {
                            player.pause()
                            isPlaying = false
                        } else {
                            if (progress >= 0.99f) {
                                player.seekTo(0)
                                progress = 0f
                            }
                            player.start()
                            applySpeed(player, currentSpeed)
                            isPlaying = true
                        }
                    }
                },
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.listening_pause_audio else R.string.listening_play_audio),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.nav_audio_replays, replayCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            TextButton(
                enabled = isPrepared,
                onClick = {
                    val newSpeed = when (currentSpeed) {
                        1.0f -> 0.75f
                        0.75f -> 1.15f
                        else -> 1.0f
                    }
                    currentSpeed = newSpeed
                    val player = mediaPlayer
                    if (player != null && isPrepared && runCatching { player.isPlaying }.getOrDefault(false)) {
                        applySpeed(player, newSpeed)
                    }
                },
            ) {
                val label = when (currentSpeed) {
                    0.75f -> "0.75x"
                    1.15f -> "1.15x"
                    else -> "1.0x"
                }
                Text(label)
            }
        }
    }
}
