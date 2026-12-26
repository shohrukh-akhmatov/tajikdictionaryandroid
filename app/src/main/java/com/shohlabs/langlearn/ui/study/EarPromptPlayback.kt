package com.shohlabs.langlearn.ui.study

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.UUID

/**
 * Screen-owned Ear output. The recovered admission contract acknowledges only
 * an actual native start. Keep the current app's prepareAsync + asynchronous
 * release lifetime; never restore the historical synchronous prepare path.
 */
internal class EarPromptPlayback(
    private val context: Context,
    private val releasePlayer: (MediaPlayer) -> Unit,
) {
    private class Request(
        val word: String,
        val rate: Float,
        val authorizeNativeStart: (() -> Unit) -> Unit,
        val acquireFocus: () -> Unit,
        val abandonFocus: () -> Unit,
        val onStarted: () -> Unit,
        val onFailed: () -> Unit,
    ) {
        val utteranceId = UUID.randomUUID().toString()
        var waitingForSpeech = false
        var sentToSpeech = false
        var started = false
        var focusHeld = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var current: Request? = null
    private var asset: MediaPlayer? = null
    private var speech: TextToSpeech? = null
    private var speechReady = false
    private var speechGeneration = 0
    private var closed = false

    fun start(word: String, rate: Float, authorizeNativeStart: (() -> Unit) -> Unit,
              acquireFocus: () -> Unit, abandonFocus: () -> Unit,
              onStarted: () -> Unit, onFailed: () -> Unit) {
        if (closed) return
        cancel()
        val request = Request(word, rate, authorizeNativeStart, acquireFocus, abandonFocus, onStarted, onFailed)
        current = request
        val player = try { MediaPlayer() } catch (_: Exception) { null }
        if (player == null) { fallback(request); return }
        asset = player
        val preparing = runCatching {
            context.assets.openFd("audio/pron_lab/" + word.trim().lowercase() + ".mp3").use { fd ->
                player.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            player.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            player.setOnErrorListener { _, _, _ ->
                onMain {
                    if (current === request && asset === player) {
                        releaseAsset()
                        releaseFocus(request)
                        if (request.started) failed(request) else fallback(request)
                    }
                }
                true
            }
            player.setOnCompletionListener {
                onMain {
                    if (current === request && asset === player) {
                        releaseAsset()
                        releaseFocus(request)
                    }
                }
            }
            player.setOnPreparedListener {
                onMain {
                    if (current !== request || asset !== player || closed) return@onMain
                    // Async prepare can finish after owner, pair or navigation changed.
                    // Re-admit the actual start at the precise mounted owner fence.
                    request.authorizeNativeStart {
                        if (current === request && asset === player && !closed && !request.started) {
                            val started = runCatching {
                                acquireFocus(request)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    runCatching { player.playbackParams = PlaybackParams().apply { setSpeed(rate) } }
                                }
                                player.start()
                            }.isSuccess
                            if (started && current === request && asset === player) {
                                request.started = true
                                request.onStarted()
                            } else if (!started && current === request && asset === player) {
                                releaseAsset()
                                releaseFocus(request)
                                fallback(request)
                            }
                        }
                    }
                }
            }
            player.prepareAsync()
        }.isSuccess
        if (!preparing && current === request && asset === player) {
            releaseAsset()
            fallback(request)
        }
    }

    private fun fallback(request: Request) {
        if (closed || current !== request || request.started || request.waitingForSpeech) return
        request.waitingForSpeech = true
        if (speechReady) {
            playSpeech(request)
        } else if (speech == null) {
            val generation = ++speechGeneration
            try {
                speech = TextToSpeech(context) { result ->
                    main.post { if (!closed && speechGeneration == generation) speechInitialized(result) }
                }
            } catch (_: Exception) {
                failed(request)
            }
        }
    }

    private fun speechInitialized(result: Int) {
        val engine = speech ?: return
        val listener = object : UtteranceProgressListener() {
            override fun onStart(id: String?) = deliverSpeech(id, started = true)
            override fun onDone(id: String?) = deliverSpeech(id, done = true)
            override fun onError(id: String?) = deliverSpeech(id)
            override fun onError(id: String?, errorCode: Int) = deliverSpeech(id)
            override fun onStop(id: String?, interrupted: Boolean) = deliverSpeech(id)
        }
        speechReady = result == TextToSpeech.SUCCESS &&
            runCatching { engine.setOnUtteranceProgressListener(listener) == TextToSpeech.SUCCESS }.getOrDefault(false)
        if (speechReady) {
            current?.takeIf { it.waitingForSpeech }?.let(::playSpeech)
        } else {
            speech = null
            runCatching { engine.shutdown() }
            current?.takeIf { it.waitingForSpeech }?.let(::failed)
        }
    }

    private fun installedEnglish(voice: Voice): Boolean {
        val features = voice.features ?: return false
        return isInstalledEarEnglishVoice(voice.locale.language, voice.locale.country,
            voice.isNetworkConnectionRequired, TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in features)
    }

    private fun playSpeech(request: Request) {
        if (current !== request || !request.waitingForSpeech || request.sentToSpeech) return
        val engine = speech ?: return failed(request)
        val voice = runCatching {
            engine.voice?.takeIf(::installedEnglish)
                ?: engine.voices?.filter(::installedEnglish)?.minByOrNull { it.name }
        }.getOrNull() ?: return failed(request)
        request.authorizeNativeStart {
            if (current === request && speech === engine && !request.sentToSpeech && !closed) {
                val enqueued = runCatching {
                    if (engine.setVoice(voice) != TextToSpeech.SUCCESS) return@runCatching false
                    if (engine.setSpeechRate(request.rate) != TextToSpeech.SUCCESS) return@runCatching false
                    acquireFocus(request)
                    request.sentToSpeech = true
                    engine.speak(request.word, TextToSpeech.QUEUE_FLUSH, null, request.utteranceId) == TextToSpeech.SUCCESS
                }.getOrDefault(false)
                if (!enqueued) failed(request)
            }
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() === Looper.getMainLooper()) action() else main.post { action() }
    }

    private fun deliverSpeech(id: String?, started: Boolean = false, done: Boolean = false) {
        onMain {
            val request = current ?: return@onMain
            if (id != request.utteranceId || !request.sentToSpeech) return@onMain
            when {
                started && !request.started -> { request.started = true; request.onStarted() }
                done && request.started -> releaseFocus(request)
                !started -> failed(request)
            }
        }
    }

    private fun acquireFocus(request: Request) {
        if (!request.focusHeld) {
            request.focusHeld = true
            request.acquireFocus()
        }
    }

    private fun releaseFocus(request: Request) {
        if (request.focusHeld) {
            request.focusHeld = false
            request.abandonFocus()
        }
    }

    private fun failed(request: Request) {
        if (current !== request) return
        current = null
        releaseAsset()
        releaseFocus(request)
        if (request.sentToSpeech) runCatching { speech?.stop() }
        request.onFailed()
    }

    private fun releaseAsset() {
        val old = asset ?: return
        asset = null
        // Screen callback detaches listeners and releases on its existing executor.
        releasePlayer(old)
    }

    fun cancel() {
        val previous = current
        current = null
        releaseAsset()
        if (previous != null) {
            releaseFocus(previous)
            if (previous.sentToSpeech) runCatching { speech?.stop() }
        }
    }

    fun close() {
        closed = true
        speechGeneration++
        cancel()
        runCatching { speech?.shutdown() }
        speech = null
        speechReady = false
    }
}
