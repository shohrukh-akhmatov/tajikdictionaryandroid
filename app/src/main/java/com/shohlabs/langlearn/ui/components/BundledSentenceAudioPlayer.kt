package com.shohlabs.langlearn.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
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
import com.shohlabs.langlearn.core.audio.DeferredAudioLifetime
import com.shohlabs.langlearn.core.audio.retireBundledAudio
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun BundledSentenceAudioPlayer(
    audioFileName: String,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    playbackVisit: Any? = null,
    admitPlayback: () -> Boolean = { true },
) {
    BundledSentenceAudioPlayerWithCompletion(
        audioFileName, modifier, autoPlay, playbackVisit, admitPlayback, null,
    )
}

/** Completion-sensitive callers must supply their exact visit and admission guard. */
@Composable
internal fun BundledSentenceAudioPlayerWithCompletion(
    audioFileName: String,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    playbackVisit: Any?,
    admitPlayback: () -> Boolean,
    onPlaybackCompleted: (() -> Unit)?,
) {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val assetPath = remember(audioFileName) {
        val trimmed = audioFileName.trim().removePrefix("/")
        if (trimmed.startsWith("audio/")) trimmed else "audio/$trimmed"
    }
    var retryGeneration by remember(context, assetPath, playbackVisit, autoPlay) { mutableIntStateOf(0) }
    val retryVersion = retryGeneration
    val generation = remember(context, assetPath, playbackVisit, autoPlay, retryVersion) { Any() }
    // Keep authorization tied to this exact generation, not a newly rendered
    // generation's closure while an older player callback is still queued.
    val latestAdmission = remember(generation) { mutableStateOf(admitPlayback) }
    val latestCompletion = remember(generation) { mutableStateOf(onPlaybackCompleted) }
    androidx.compose.runtime.SideEffect {
        latestAdmission.value = admitPlayback
        latestCompletion.value = onPlaybackCompleted
    }
    val lifetime = remember(generation) { DeferredAudioLifetime { latestAdmission.value() } }
    var mediaPlayer by remember(generation) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(generation) { mutableStateOf(false) }
    var loadError by remember(generation) { mutableStateOf(false) }
    var isPlaying by remember(generation) { mutableStateOf(false) }
    var replayCount by remember(generation) { mutableIntStateOf(0) }
    var currentSpeed by remember(generation) { mutableFloatStateOf(1f) }
    var progress by remember(generation) { mutableFloatStateOf(0f) }
    val focusRequestHolder = remember(generation) { arrayOfNulls<AudioFocusRequest>(1) }

    fun requestFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequestHolder[0] ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
                .also { focusRequestHolder[0] = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequestHolder[0]?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
    }

    fun applySpeed(player: MediaPlayer, speed: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                player.playbackParams = PlaybackParams().apply { setSpeed(speed) }
            }
        }
    }

    DisposableEffect(generation) {
        var disposed = false
        val player: MediaPlayer? = if (lifetime.reserveAllocation()) {
            runCatching { MediaPlayer() }.getOrElse { err ->
                Log.w("BundledSentenceAudio", "Native audio allocation failed: ${err.javaClass.simpleName}")
                null
            }
        } else null
        mediaPlayer = player
        isPrepared = false
        loadError = player == null
        isPlaying = false
        progress = 0f
        if (player == null) {
            lifetime.retireUnconstructed()
            // No native handle exists; this visit can be retried explicitly.
            return@DisposableEffect onDispose { disposed = true }
        }

        val startedPrepare = runCatching {
            context.assets.openFd(assetPath).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.setOnCompletionListener { completed ->
                if (disposed || mediaPlayer !== completed) return@setOnCompletionListener
                val earnedCompletion = isPrepared && isPlaying && !loadError && lifetime.isCurrent()
                isPlaying = false
                progress = 1f
                replayCount += 1
                abandonFocus()
                runCatching { completed.seekTo(0) }
                if (earnedCompletion && lifetime.isCurrent()) latestCompletion.value?.invoke()
            }
            player.setOnErrorListener { mp, what, extra ->
                Log.w("BundledSentenceAudio", "MediaPlayer error what=$what extra=$extra")
                if (!disposed && mediaPlayer === mp) {
                    mediaPlayer = null
                    isPrepared = false
                    isPlaying = false
                    loadError = true
                    abandonFocus()
                }
                retireBundledAudio(mp, lifetime)
                true
            }
            player.setOnPreparedListener { mp ->
                if (disposed || mediaPlayer !== mp || !lifetime.isCurrent()) {
                    if (!disposed && mediaPlayer === mp) {
                        mediaPlayer = null
                        isPrepared = false
                        isPlaying = false
                    }
                    retireBundledAudio(mp, lifetime)
                    return@setOnPreparedListener
                }
                isPrepared = true
                if (autoPlay) {
                    runCatching {
                        requestFocus()
                        if (!lifetime.startOnce { mp.start() }) {
                            mediaPlayer = null
                            isPrepared = false
                            retireBundledAudio(mp, lifetime)
                            abandonFocus()
                            return@setOnPreparedListener
                        }
                        if (!lifetime.isCurrent()) {
                            mediaPlayer = null
                            isPrepared = false
                            retireBundledAudio(mp, lifetime)
                            abandonFocus()
                            return@setOnPreparedListener
                        }
                        applySpeed(mp, currentSpeed)
                        isPlaying = true
                    }.onFailure { err ->
                        Log.w("BundledSentenceAudio", "Native audio start failed: ${err.javaClass.simpleName}")
                        mediaPlayer = null
                        isPrepared = false
                        isPlaying = false
                        loadError = true
                        retireBundledAudio(mp, lifetime)
                        abandonFocus()
                    }
                }
            }
            player.prepareAsync()
            true
        }.getOrElse { err ->
            Log.w("BundledSentenceAudio", "Native audio preparation failed: ${err.javaClass.simpleName}")
            false
        }

        if (!startedPrepare) {
            mediaPlayer = null
            loadError = true
            retireBundledAudio(player, lifetime)
        }

        onDispose {
            disposed = true
            mediaPlayer = null
            isPrepared = false
            isPlaying = false
            retireBundledAudio(player, lifetime)
            abandonFocus()
        }
    }

    LaunchedEffect(generation, isPlaying, isPrepared) {
        while (isActive && isPlaying && isPrepared) {
            if (!lifetime.isCurrent()) {
                val player = mediaPlayer
                mediaPlayer = null
                isPlaying = false
                isPrepared = false
                if (player != null) retireBundledAudio(player, lifetime)
                abandonFocus()
                break
            }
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
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.nav_audio_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp),
                    onClick = {
                        if (retryGeneration == retryVersion &&
                            runCatching { latestAdmission.value() }.getOrDefault(false)) retryGeneration += 1
                    },
                ) { Text(stringResource(R.string.search_retry)) }
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                enabled = isPrepared,
                onClick = {
                    val player = mediaPlayer ?: return@IconButton
                    if (!isPrepared || !lifetime.isCurrent()) return@IconButton
                    runCatching {
                        if (player.isPlaying) {
                            player.pause()
                            isPlaying = false
                            abandonFocus()
                        } else {
                            if (progress >= 0.99f) {
                                player.seekTo(0)
                                progress = 0f
                            }
                            requestFocus()
                            if (!lifetime.isCurrent()) {
                                abandonFocus()
                                return@IconButton
                            }
                            player.start()
                            if (!lifetime.isCurrent()) {
                                mediaPlayer = null
                                isPrepared = false
                                isPlaying = false
                                retireBundledAudio(player, lifetime)
                                abandonFocus()
                                return@IconButton
                            }
                            applySpeed(player, currentSpeed)
                            isPlaying = true
                        }
                    }.onFailure { err ->
                        Log.w("BundledSentenceAudio", "Native audio toggle failed: ${err.javaClass.simpleName}")
                        mediaPlayer = null
                        isPrepared = false
                        isPlaying = false
                        loadError = true
                        retireBundledAudio(player, lifetime)
                        abandonFocus()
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
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                    if (player != null && isPrepared && lifetime.isCurrent() && runCatching { player.isPlaying }.getOrDefault(false)) {
                        applySpeed(player, newSpeed)
                    }
                },
            ) {
                val label = when (currentSpeed) {
                    0.75f -> "0.75×"
                    1.15f -> "1.15×"
                    else -> "1.0×"
                }
                Text(label)
            }
        }
    }
}
