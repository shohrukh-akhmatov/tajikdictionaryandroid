package com.shohlabs.langlearn.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import androidx.annotation.MainThread
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.domain.model.Language
import java.util.concurrent.Executors

// A single release worker serves both playback paths. The shared allocation
// budget includes queued and executing native release work, so the executor
// can never accumulate more independent native players than the hard bound.
private val audioReleaseExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "BundledAudioRelease").apply { isDaemon = true }
}

/** Revocation and audible silence happen on the player looper before native
 * release work transfers to the serial worker. No caller may use it again. */
@MainThread
internal fun retireBundledAudio(player: MediaPlayer, lifetime: DeferredAudioLifetime) {
    lifetime.retire {
        val allocation = lifetime.takeAllocation()
        runCatching { player.setOnPreparedListener(null) }
        runCatching { player.setOnCompletionListener(null) }
        runCatching { player.setOnErrorListener(null) }
        // Silence even if stop is unavailable for a transitional player state.
        runCatching { player.setVolume(0f, 0f) }
        runCatching { if (player.isPlaying) player.stop() }
        audioReleaseExecutor.execute {
            // Never return capacity on an uncertain native release. A failed
            // release safely reduces future admission instead of permitting
            // unbounded native resource growth.
            if (runCatching { player.release() }.isSuccess) allocation?.confirmReleased()
            else Log.w("BundledAudioRelease", "Native audio release failed")
        }
    }
}

/** One immutable catalog publication. UI capability reads observe this
 * snapshot state directly, while the existing IO warm-up performs parsing.
 * No duplicate catalog, blocking read or polling is needed. */
internal class ObservableSentenceAudioCatalog {
    private val catalog = mutableStateOf<PrebundledAudioCatalog?>(null)
    fun current(): PrebundledAudioCatalog? = catalog.value
    fun publish(value: PrebundledAudioCatalog) {
        Snapshot.withMutableSnapshot { catalog.value = value }
    }
}

/**
 * Manages audio playback for pre-bundled practice sentence assets using `MediaPlayer`.
 * Uses asynchronous preparation and background release to avoid blocking the UI thread.
 */
@MainThread
class SentenceAudioPlayer(
    private val context: Context,
    private val catalogProvider: () -> PrebundledAudioCatalog?,
) {
    constructor(
        context: Context,
        catalog: PrebundledAudioCatalog,
    ) : this(context, { catalog })

    private companion object {
        const val TAG = "SentenceAudioPlayer"
    }

    var isPlaying by mutableStateOf(false)
        private set

    var currentAsset by mutableStateOf<String?>(null)
        private set

    private var mediaPlayer: MediaPlayer? = null
    private var activeLifetime: DeferredAudioLifetime? = null
    private var playbackToken = 0L
    private var activeOnFailure: (() -> Unit)? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    fun hasAudioFor(language: Language, text: String): Boolean =
        catalogProvider()?.hasAudioFor(language, text) == true

    fun hasAudioForEntry(entryId: Long): Boolean =
        catalogProvider()?.audioAssetForEntry(entryId) != null

    fun playSentence(
        language: Language,
        text: String,
        speed: Float = 1.0f,
        onFailure: (() -> Unit)? = null,
        admitPlayback: () -> Boolean = { true },
    ): Boolean {
        val assetPath = catalogProvider()?.audioAssetFor(language, text) ?: return false
        return playAsset(assetPath, speed, onFailure, admitPlayback)
    }

    fun playEntry(
        entryId: Long,
        speed: Float = 1.0f,
        onFailure: (() -> Unit)? = null,
        admitPlayback: () -> Boolean = { true },
    ): Boolean {
        val assetPath = catalogProvider()?.audioAssetForEntry(entryId) ?: return false
        return playAsset(assetPath, speed, onFailure, admitPlayback)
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

    fun playAsset(
        assetPath: String,
        speed: Float = 1.0f,
        onFailure: (() -> Unit)? = null,
        admitPlayback: () -> Boolean = { true },
    ): Boolean {
        val lifetime = DeferredAudioLifetime(admitPlayback)
        if (!lifetime.isCurrent()) return false
        stop()
        if (!lifetime.reserveAllocation()) return false
        playbackToken += 1
        val token = playbackToken
        activeOnFailure = onFailure
        activeLifetime = lifetime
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
            player.setOnCompletionListener { mp ->
                retireBundledAudio(mp, lifetime)
                if (playbackToken == token && mediaPlayer === mp) {
                    mediaPlayer = null
                    activeLifetime = null
                    isPlaying = false
                    currentAsset = null
                    activeOnFailure = null
                    abandonTransientFocus()
                }
            }
            player.setOnErrorListener { mp, what, extra ->
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                val failure = if (lifetime.isCurrent()) activeOnFailure else null
                retireBundledAudio(mp, lifetime)
                if (playbackToken == token && mediaPlayer === mp) {
                    mediaPlayer = null
                    activeLifetime = null
                    isPlaying = false
                    currentAsset = null
                    activeOnFailure = null
                    abandonTransientFocus()
                    failure?.invoke()
                }
                true
            }
            player.setOnPreparedListener { mp ->
                if (playbackToken != token || mediaPlayer !== mp) {
                    retireBundledAudio(mp, lifetime)
                    return@setOnPreparedListener
                }
                if (!lifetime.isCurrent()) {
                    stop()
                    return@setOnPreparedListener
                }
                runCatching {
                    requestTransientFocus()
                    if (!lifetime.startOnce { mp.start() }) {
                        if (!lifetime.isCurrent()) stop()
                        return@setOnPreparedListener
                    }
                    if (!lifetime.isCurrent()) {
                        stop()
                        return@setOnPreparedListener
                    }
                    runCatching {
                        mp.playbackParams = mp.playbackParams.setSpeed(speed.coerceIn(0.5f, 2.0f))
                    }
                    isPlaying = true
                    activeOnFailure = null
                }.onFailure { err ->
                    Log.w(TAG, "Native audio start failed: ${err.javaClass.simpleName}")
                    val failure = if (lifetime.isCurrent()) activeOnFailure else null
                    retireBundledAudio(mp, lifetime)
                    mediaPlayer = null
                    activeLifetime = null
                    isPlaying = false
                    currentAsset = null
                    activeOnFailure = null
                    abandonTransientFocus()
                    failure?.invoke()
                }
            }
            mediaPlayer = player
            currentAsset = assetPath
            player.prepareAsync()
            true
        }.getOrElse { err ->
            Log.w(TAG, "Native audio preparation failed: ${err.javaClass.simpleName}")
            created?.let { retireBundledAudio(it, lifetime) } ?: lifetime.retireUnconstructed()
            abandonTransientFocus()
            mediaPlayer = null
            activeLifetime = null
            isPlaying = false
            currentAsset = null
            activeOnFailure = null
            false
        }
    }

    fun stop() {
        playbackToken += 1
        activeOnFailure = null
        val old = mediaPlayer
        val lifetime = activeLifetime
        mediaPlayer = null
        activeLifetime = null
        isPlaying = false
        currentAsset = null
        if (old != null && lifetime != null) {
            retireBundledAudio(old, lifetime)
        }
        abandonTransientFocus()
    }

    fun release() {
        stop()
    }
}
