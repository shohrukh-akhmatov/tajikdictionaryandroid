package com.shohlabs.langlearn.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.domain.model.Language

/**
 * Manages audio playback for pre-bundled practice sentence assets using `MediaPlayer`.
 */
class SentenceAudioPlayer(
    private val context: Context,
    private val catalog: PrebundledAudioCatalog,
) {
    var isPlaying by mutableStateOf(false)
        private set

    var currentAsset by mutableStateOf<String?>(null)
        private set

    private var mediaPlayer: MediaPlayer? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    fun hasAudioFor(language: Language, text: String): Boolean =
        catalog.hasAudioFor(language, text)

    fun hasAudioForEntry(entryId: Long): Boolean =
        catalog.audioAssetForEntry(entryId) != null

    fun playSentence(language: Language, text: String, speed: Float = 1.0f): Boolean {
        val assetPath = catalog.audioAssetFor(language, text) ?: return false
        return playAsset(assetPath, speed)
    }

    fun playEntry(entryId: Long, speed: Float = 1.0f): Boolean {
        val assetPath = catalog.audioAssetForEntry(entryId) ?: return false
        return playAsset(assetPath, speed)
    }

    private fun requestTransientFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
        }
    }

    private fun abandonTransientFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
    }

    fun playAsset(assetPath: String, speed: Float = 1.0f): Boolean {
        stop()
        var created: MediaPlayer? = null
        return runCatching {
            val player = MediaPlayer().also { created = it }
            context.assets.openFd(assetPath).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.prepare()
            player.setOnCompletionListener { mp ->
                runCatching { mp.release() }
                if (mediaPlayer === mp) {
                    mediaPlayer = null
                    isPlaying = false
                    currentAsset = null
                    abandonTransientFocus()
                }
            }
            player.setOnErrorListener { mp, _, _ ->
                runCatching { mp.release() }
                if (mediaPlayer === mp) {
                    mediaPlayer = null
                    isPlaying = false
                    currentAsset = null
                    abandonTransientFocus()
                }
                true
            }
            requestTransientFocus()
            player.start()
            runCatching {
                player.playbackParams = player.playbackParams.setSpeed(speed.coerceIn(0.5f, 2.0f))
            }
            mediaPlayer = player
            currentAsset = assetPath
            isPlaying = true
            true
        }.getOrElse {
            runCatching { created?.release() }
            abandonTransientFocus()
            mediaPlayer = null
            isPlaying = false
            currentAsset = null
            false
        }
    }

    fun stop() {
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
        }
        mediaPlayer = null
        isPlaying = false
        currentAsset = null
        abandonTransientFocus()
    }

    fun release() {
        stop()
    }
}
