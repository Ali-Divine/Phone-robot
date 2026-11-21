package dev.phonerobot.speech

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Continuous offline speech recognition and offline TTS with acoustic echo suppression. */
class RobotSpeech(
    context: Context,
    private val onText: (String) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit,
    private val onListening: (Boolean) -> Unit = {},
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "robot-speech-worker") }
    private val closed = AtomicBoolean(false)
    private var model: Model? = null
    private var preparing = false
    private var modelReady = false
    private var continuousEnabled = true
    private var activeCapture: ContinuousCapture? = null
    private var captureThread: Thread? = null
    private var androidEngine: AndroidSpeechEngine? = null
    private var preferredGoogleSpeech = true
    private var mediaPlaying = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var speaking = false
    private var listening = false
    @Volatile private var pendingSpeech = false
    @Volatile private var cooldownUntilMillis = 0L
    private var generation = 0L
    private var utteranceId: String? = null

    val isListening: Boolean get() = listening
    val isContinuous: Boolean get() = continuousEnabled
    val isGoogleSpeechAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(app)
    val isGoogleSpeechPreferred: Boolean get() = preferredGoogleSpeech
    val isUsingGoogleSpeech: Boolean get() = preferredGoogleSpeech && isGoogleSpeechAvailable && !mediaPlaying

    fun setSpeechEngine(googleEngine: Boolean) = onMain {
        val target = googleEngine && isGoogleSpeechAvailable
        if (preferredGoogleSpeech == target) return@onMain
        preferredGoogleSpeech = target
        if (continuousEnabled) {
            stopContinuousCapture()
            startContinuousCapture()
        }
    }

    fun setMediaPlaying(playing: Boolean) = onMain {
        if (mediaPlaying == playing) return@onMain
        mediaPlaying = playing
        if (continuousEnabled) {
            stopContinuousCapture()
            startContinuousCapture()
        }
    }

    fun prepare() = onMain {
        prepareVoice()
        if (preparing || modelReady) return@onMain
        preparing = true
        onStatus("Loading speech engine…")
        worker.execute {
            try {
                val directory = SpeechModelStore.unpack(app) { closed.get() }
                if (closed.get()) return@execute
                model = Model(directory.absolutePath)
                onMain {
                    preparing = false
                    modelReady = true
                    val engineName = if (isUsingGoogleSpeech) "Google Speech" else "Vosk Offline"
                    onStatus("Speech engine ($engineName) ready. Continuous listening active.")
                    if (continuousEnabled && !speaking && !pendingSpeech &&
                        app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startContinuousCapture()
                    }
                }
            } catch (error: Exception) {
                reportPreparationFailure(error)
            } catch (error: LinkageError) {
                reportPreparationFailure(error)
            }
        }
    }

    fun startListening() = onMain {
        continuousEnabled = true
        when {
            app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                onStatus("Microphone permission is required. Allow it to enable listening.")
            !isUsingGoogleSpeech && !modelReady ->
                onStatus("Offline speech model is loading…")
            activeCapture != null || androidEngine != null -> Unit
            else -> startContinuousCapture()
        }
    }

    fun stopListening() = onMain {
        continuousEnabled = false
        stopContinuousCapture()
        onStatus("Microphone paused.")
    }

    fun toggleListening() = onMain {
        if (continuousEnabled && (activeCapture != null || androidEngine != null)) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun listen() = startListening()

    fun stopSpeaking() = onMain {
        generation += 1
        pendingSpeech = false
        utteranceId = null
        tts?.stop()
        if (speaking) {
            speaking = false
            cooldownUntilMillis = SystemClock.elapsedRealtime() + COOLDOWN_MS
            onSpeaking(false)
            androidEngine?.resumeAfterSpeaking(COOLDOWN_MS)
        }
    }

    fun speak(text: String) = onMain {
        val message = text.trim()
        if (message.isEmpty()) return@onMain
        val engine = tts
        if (!ttsReady || engine == null) {
            onStatus("Offline English voice unavailable. Install an offline English voice in Android text-to-speech settings.")
            return@onMain
        }
        androidEngine?.pause()
        generation += 1
        val request = generation
        pendingSpeech = true
        speaking = true
        onSpeaking(true)
        worker.execute {
            onMain {
                if (request != generation) return@onMain
                pendingSpeech = false
                speakOffline(engine, message, request)
            }
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        main.post {
            generation += 1
            stopContinuousCapture()
            pendingSpeech = false
            utteranceId = null
            ttsReady = false
            tts?.stop()
            tts?.shutdown()
            tts = null
            if (speaking) {
                speaking = false
                onSpeaking(false)
            }
            worker.execute {
                model?.close()
                model = null
            }
            worker.shutdown()
        }
    }

    private fun startContinuousCapture() {
        stopContinuousCapture()
        if (isUsingGoogleSpeech) {
            onStatus("Listening (Google Speech)…")
            val engine = AndroidSpeechEngine()
            androidEngine = engine
            engine.start()
        } else {
            if (!modelReady) {
                onStatus("Offline speech model is loading…")
                return
            }
            val statusNote = if (mediaPlaying) "Listening (Vosk Offline · Music Safe)…" else "Listening (Vosk Offline)…"
            onStatus(statusNote)
            val session = ContinuousCapture()
            activeCapture = session
            captureThread = Thread(session, "robot-speech-capture").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun stopContinuousCapture() {
        androidEngine?.stop()
        androidEngine = null
        activeCapture?.cancel()
        activeCapture = null
        captureThread?.interrupt()
        captureThread = null
        setListening(false)
    }

    private fun reportPreparationFailure(error: Throwable) {
        Log.e(TAG, "Offline model loading failed", error)
        onMain {
            preparing = false
            onStatus("Cannot load offline speech: ${error.message ?: "model initialization failed"}")
        }
    }

    private fun prepareVoice() {
        if (tts != null) return
        tts = TextToSpeech(app) { result ->
            main.post {
                if (closed.get()) return@post
                val engine = tts ?: return@post
                if (result != TextToSpeech.SUCCESS) {
                    engine.shutdown()
                    tts = null
                    onStatus("Android text-to-speech could not start. Install and enable an offline English voice.")
                    return@post
                }
                val voice = engine.voices.orEmpty()
                    .filter { it.locale.language == Locale.ENGLISH.language && !it.isNetworkConnectionRequired }
                    .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                    .sortedWith(compareBy({ it.locale != Locale.US }, { it.name }))
                    .firstOrNull()
                if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS || !hasOfflineVoice(engine)) {
                    engine.shutdown()
                    tts = null
                    onStatus("No installed offline English voice. Install one in Android text-to-speech settings; network voices are not used.")
                    return@post
                }
                ttsReady = true
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) = finishSpeaking(id, false)
                    @Deprecated("Android legacy callback")
                    override fun onError(id: String?) = finishSpeaking(id, true)
                    override fun onError(id: String?, errorCode: Int) = finishSpeaking(id, true)
                    override fun onStop(id: String?, interrupted: Boolean) = finishSpeaking(id, false)
                })
                onStatus("Offline English voice ready.")
            }
        }
    }

    private fun hasOfflineVoice(engine: TextToSpeech): Boolean {
        val voice = engine.voice ?: return false
        return !voice.isNetworkConnectionRequired && voice.locale.language == Locale.ENGLISH.language &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()
    }

    private fun speakOffline(engine: TextToSpeech, text: String, request: Long) {
        if (!hasOfflineVoice(engine)) {
            ttsReady = false
            engine.stop()
            engine.shutdown()
            tts = null
            utteranceId = null
            if (speaking) {
                speaking = false
                cooldownUntilMillis = SystemClock.elapsedRealtime() + COOLDOWN_MS
                onSpeaking(false)
            }
            onStatus("Offline English voice is no longer available. Network speech is disabled.")
            return
        }
        if (text.length > TextToSpeech.getMaxSpeechInputLength()) {
            onStatus("Reply is too long for the installed speech engine.")
            return
        }
        val id = "robot-$request"
        utteranceId = id
        speaking = true
        onSpeaking(true)
        if (closed.get()) return
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            finishSpeaking(id, true)
        }
    }

    private fun finishSpeaking(id: String?, failed: Boolean) = onMain {
        if (id != utteranceId || id == null) return@onMain
        utteranceId = null
        speaking = false
        cooldownUntilMillis = SystemClock.elapsedRealtime() + COOLDOWN_MS
        onSpeaking(false)
        if (failed) {
            onStatus("Offline voice could not speak this reply. Check Android text-to-speech settings.")
        } else if (continuousEnabled) {
            if (isUsingGoogleSpeech) {
                onStatus("Listening (Google Speech)…")
                androidEngine?.resumeAfterSpeaking(COOLDOWN_MS)
            } else {
                if (activeCapture == null) {
                    startContinuousCapture()
                } else {
                    val statusNote = if (mediaPlaying) "Listening (Vosk Offline · Music Safe)…" else "Listening (Vosk Offline)…"
                    onStatus(statusNote)
                }
            }
        }
    }

    private fun onMain(action: () -> Unit) {
        if (closed.get()) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            main.post { if (!closed.get()) action() }
        }
    }

    private fun setListening(active: Boolean) {
        if (listening == active) return
        listening = active
        onListening(active)
    }

    private inner class AndroidSpeechEngine : RecognitionListener {
        private var recognizer: SpeechRecognizer? = null
        private var shouldRun = false

        fun start() {
            shouldRun = true
            restart()
        }

        fun stop() {
            shouldRun = false
            cleanup()
        }

        fun pause() {
            try {
                recognizer?.stopListening()
                recognizer?.cancel()
            } catch (_: Exception) {}
            setListening(false)
        }

        fun resumeAfterSpeaking(delayMs: Long) {
            if (!shouldRun || closed.get()) return
            main.postDelayed({
                if (shouldRun && !speaking && !pendingSpeech && !closed.get()) {
                    restart()
                }
            }, delayMs)
        }

        private fun restart() {
            if (!shouldRun || closed.get() || speaking || pendingSpeech) return
            if (SystemClock.elapsedRealtime() < cooldownUntilMillis) {
                main.postDelayed({ restart() }, COOLDOWN_MS)
                return
            }
            try {
                if (recognizer == null) {
                    recognizer = SpeechRecognizer.createSpeechRecognizer(app).apply {
                        setRecognitionListener(this@AndroidSpeechEngine)
                    }
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                }
                recognizer?.startListening(intent)
                setListening(true)
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer start failed", e)
                cleanup()
                main.postDelayed({ if (shouldRun) restart() }, 500L)
            }
        }

        private fun cleanup() {
            try {
                recognizer?.stopListening()
                recognizer?.cancel()
                recognizer?.destroy()
            } catch (_: Exception) {}
            recognizer = null
            setListening(false)
        }

        override fun onReadyForSpeech(params: Bundle?) {
            if (shouldRun && !speaking && !pendingSpeech) onStatus("Listening (Google Speech)…")
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            if (shouldRun && !closed.get() && !speaking && !pendingSpeech) {
                main.postDelayed({ restart() }, 250L)
            }
        }
        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim()
            if (!text.isNullOrEmpty() && !speaking && !pendingSpeech) {
                onStatus("Heard: $text")
                onText(text)
            }
            if (shouldRun && !closed.get() && !speaking && !pendingSpeech) {
                main.postDelayed({ restart() }, 100L)
            }
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim()
            if (!text.isNullOrEmpty() && !speaking && !pendingSpeech) {
                onStatus("Listening: \"$text\"…")
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private inner class ContinuousCapture : Runnable {
        private val cancelled = AtomicBoolean(false)
        private var recorder: AudioRecord? = null

        fun cancel() {
            cancelled.set(true)
            stopMicrophone()
        }

        @Synchronized
        private fun stopMicrophone() {
            val audio = recorder ?: return
            if (audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                try {
                    audio.stop()
                } catch (error: IllegalStateException) {
                    Log.w(TAG, "Microphone stop failed", error)
                }
            }
        }

        @SuppressLint("MissingPermission")
        @Synchronized
        private fun openMicrophone(): AudioRecord? {
            if (cancelled.get() || closed.get()) return null
            val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) return null
            val audio = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, SAMPLE_RATE / 2),
            )
            recorder = audio
            if (audio.state != AudioRecord.STATE_INITIALIZED) return null
            audio.startRecording()
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) return null
            onMain {
                if (activeCapture === this@ContinuousCapture && !cancelled.get()) setListening(true)
            }
            return audio
        }

        override fun run() {
            val loaded = model ?: return
            val audio = try {
                openMicrophone()
            } catch (e: Exception) {
                Log.w(TAG, "Microphone open failed", e)
                onMain {
                    if (activeCapture === this@ContinuousCapture) {
                        activeCapture = null
                        setListening(false)
                        onStatus("Microphone access failed. Check permission.")
                    }
                }
                return
            }
            if (audio == null) {
                onMain {
                    if (activeCapture === this@ContinuousCapture) {
                        activeCapture = null
                        setListening(false)
                        onStatus("Microphone unavailable.")
                    }
                }
                return
            }

            val recognizer = try {
                Recognizer(loaded, SAMPLE_RATE.toFloat())
            } catch (e: Exception) {
                Log.w(TAG, "Recognizer init failed", e)
                try {
                    audio.stop()
                    audio.release()
                } catch (_: Exception) {}
                return
            }

            try {
                val samples = ShortArray(SAMPLE_RATE / 10)
                var lastPartialText = ""
                var lastPartialTime = 0L

                while (!cancelled.get() && !closed.get()) {
                    val now = SystemClock.elapsedRealtime()
                    if (speaking || pendingSpeech || now < cooldownUntilMillis) {
                        recognizer.reset()
                        lastPartialText = ""
                        lastPartialTime = 0L
                        audio.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
                        Thread.sleep(40)
                        continue
                    }

                    val read = audio.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
                    if (cancelled.get() || closed.get()) break
                    if (read < 0) {
                        Log.w(TAG, "AudioRecord read error: $read")
                        Thread.sleep(50)
                        continue
                    }
                    if (read == 0) continue

                    // Adaptive soft-gain boost for sensitivity
                    for (i in 0 until read) {
                        val boosted = (samples[i] * 1.6f).toInt()
                        samples[i] = boosted.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }

                    if (speaking || pendingSpeech || SystemClock.elapsedRealtime() < cooldownUntilMillis) {
                        recognizer.reset()
                        lastPartialText = ""
                        lastPartialTime = 0L
                        continue
                    }

                    val currentTime = SystemClock.elapsedRealtime()
                    if (recognizer.acceptWaveForm(samples, read)) {
                        val text = JSONObject(recognizer.result).optString("text").trim()
                        lastPartialText = ""
                        lastPartialTime = 0L
                        if (text.isNotEmpty()) {
                            onMain {
                                if (!closed.get() && !speaking && !pendingSpeech) {
                                    onStatus("Heard: $text")
                                    onText(text)
                                }
                            }
                        }
                    } else {
                        val partial = JSONObject(recognizer.partialResult).optString("partial").trim()
                        if (partial.isNotEmpty()) {
                            if (partial != lastPartialText) {
                                lastPartialText = partial
                                lastPartialTime = currentTime
                            }
                            onMain {
                                if (!closed.get() && !speaking && !pendingSpeech) {
                                    onStatus("Listening: \"$partial\"…")
                                }
                            }
                        }

                        // Silence endpointing timeout: force-finalize if user paused for 750ms
                        if (lastPartialText.isNotEmpty() && currentTime - lastPartialTime > 750L) {
                            val text = JSONObject(recognizer.result).optString("text").trim().ifEmpty { lastPartialText }
                            recognizer.reset()
                            lastPartialText = ""
                            lastPartialTime = 0L
                            if (text.isNotEmpty()) {
                                onMain {
                                    if (!closed.get() && !speaking && !pendingSpeech) {
                                        onStatus("Heard: $text")
                                        onText(text)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Continuous recognition error", e)
            } finally {
                try { recognizer.close() } catch (_: Exception) {}
                synchronized(this) {
                    try {
                        recorder?.stop()
                        recorder?.release()
                    } catch (_: Exception) {}
                    recorder = null
                }
                onMain {
                    if (activeCapture === this@ContinuousCapture) {
                        activeCapture = null
                        setListening(false)
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "RobotSpeech"
        const val SAMPLE_RATE = 16_000
        const val COOLDOWN_MS = 400L
    }
}
