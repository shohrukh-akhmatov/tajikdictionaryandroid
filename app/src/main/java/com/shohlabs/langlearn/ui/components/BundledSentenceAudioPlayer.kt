package com.shohlabs.langlearn.ui.components

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun BundledSentenceAudioPlayer(
    audioFileName: String,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true
) {
    val context = LocalContext.current
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var replayCount by remember { mutableStateOf(0) }
    var currentSpeed by remember { mutableStateOf(1f) }
    var progress by remember { mutableStateOf(0f) }

    // Cleanup on dispose
    DisposableEffect(audioFileName) {
        val player = MediaPlayer()
        mediaPlayer = player

        try {
            val descriptor: AssetFileDescriptor = context.assets.openFd("audio/$audioFileName")
            player.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
            descriptor.close()

            player.prepare()

            player.setOnCompletionListener {
                isPlaying = false
                progress = 1f
                replayCount++
                it.seekTo(0)
            }

            if (autoPlay) {
                player.start()
                isPlaying = true
            }
        } catch (e: Exception) {
            Log.e("AudioPlayer", "Error playing audio $audioFileName: ${e.message}")
        }

        onDispose {
            player.stop()
            player.release()
            mediaPlayer = null
        }
    }

    // Update progress
    LaunchedEffect(isPlaying) {
        while (isActive && isPlaying) {
            mediaPlayer?.let { player ->
                if (player.duration > 0) {
                    progress = player.currentPosition.toFloat() / player.duration
                }
            }
            delay(50)
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    mediaPlayer?.let { player ->
                        if (player.isPlaying) {
                            player.pause()
                            isPlaying = false
                        } else {
                            if (progress >= 1f) {
                                player.seekTo(0)
                                progress = 0f
                            }
                            player.start()
                            isPlaying = true
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.FastForward else Icons.Default.PlayArrow, // Replace with proper pause icon if available
                    contentDescription = if (isPlaying) "Pause" else "Play"
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Replays: $replayCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            TextButton(
                onClick = {
                    mediaPlayer?.let { player ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            val newSpeed = if (currentSpeed == 1f) 0.75f else 1f
                            currentSpeed = newSpeed
                            if (player.isPlaying) {
                                val params = PlaybackParams()
                                params.speed = newSpeed
                                player.playbackParams = params
                            }
                        }
                    }
                }
            ) {
                Text("${currentSpeed}x")
            }
        }
    }
}
