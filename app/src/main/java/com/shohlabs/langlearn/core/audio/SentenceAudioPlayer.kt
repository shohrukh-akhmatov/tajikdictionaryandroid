package com.shohlabs.langlearn.core.audio

import android.content.Context
import android.media.MediaPlayer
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

    fun playAsset(assetPath: String, speed: Float = 1.0f): Boolean {
        stop()
        return runCatching {
            val afd = context.assets.openFd(assetPath)
            val player = MediaPlayer().apply {
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                prepare()
                playbackParams = playbackParams.setSpeed(speed.coerceIn(0.5f, 2.0f))
                setOnCompletionListener {
                    this@SentenceAudioPlayer.isPlaying = false
                    this@SentenceAudioPlayer.currentAsset = null
                }
                setOnErrorListener { _, _, _ ->
                    this@SentenceAudioPlayer.isPlaying = false
                    this@SentenceAudioPlayer.currentAsset = null
                    true
                }
                start()
            }
            mediaPlayer = player
            currentAsset = assetPath
            isPlaying = true
            true
        }.getOrElse {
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
                player.release()
            }
        }
        mediaPlayer = null
        isPlaying = false
        currentAsset = null
    }

    fun release() {
        stop()
    }
}
