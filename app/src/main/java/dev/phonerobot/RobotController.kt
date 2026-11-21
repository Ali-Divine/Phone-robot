package dev.phonerobot

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.view.KeyEvent
import dev.phonerobot.cloud.CloudClient
import dev.phonerobot.cloud.CloudSettings
import dev.phonerobot.core.Command
import dev.phonerobot.core.CommandRouter
import dev.phonerobot.core.MotionGate
import dev.phonerobot.core.MotionTarget
import dev.phonerobot.core.RobotAction
import dev.phonerobot.core.RobotHardware
import dev.phonerobot.speech.RobotSpeech
import dev.phonerobot.ui.FaceVisualMode
import dev.phonerobot.vision.FaceObservation
import java.text.DateFormat
import java.util.Date

/** Main-thread coordinator. Only explicit local commands can produce movement requests. */
class RobotController(
    private val context: Context,
    private val speech: RobotSpeech,
    private val cloud: CloudClient,
    private val hardware: RobotHardware,
    private val onMode: (String) -> Unit,
    private val onReply: (String) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val setCamera: (Boolean) -> Unit,
) {
    var settings = CloudSettings()
    var onFaceVisual: ((FaceVisualMode, String, Int, Int) -> Unit)? = null
    var onStopwatchTick: ((Long, Boolean) -> Unit)? = null

    private var gate = MotionGate()
    private var tracking = false
    private var sleeping = false
    val isSleeping: Boolean get() = sleeping
    private var foreground = false
    private var thinking = false
    private var speaking = false
    private var listening = false

    // Timer state
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timerEndTime = 0L
    private var timerTotalSeconds = 0
    private var timerLabel = ""
    private var timerRunnable: Runnable? = null

    // Stopwatch state
    private var stopwatchRunning = false
    private var stopwatchStart = 0L
    private var stopwatchAccumulated = 0L
    private var stopwatchTicker: Runnable? = null

    // Media playback state
    private var isMediaPlaying = false

    fun resume() {
        foreground = true
        setCamera(!sleeping)
        if (!sleeping) speech.startListening()
        updateMode()
    }
    fun pause() {
        foreground = false
        interrupt()
        speech.stopListening()
        gate = gate.stop(); tracking = false; hardware.stop(); setCamera(false)
    }
    fun beginListening() {
        if (!foreground || sleeping) return
        speech.startListening()
    }
    fun toggleListening() {
        if (!foreground || sleeping) return
        speech.toggleListening()
    }
    fun listeningChanged(value: Boolean) { listening = value; updateMode() }
    fun speakingChanged(value: Boolean) { speaking = value; updateMode() }
    fun face(face: FaceObservation?) {
        if (!foreground || sleeping || !tracking) return
        if (face == null) {
            hardware.look(MotionTarget(0f, 0f))
            return
        }
        gate.accept(face.x, face.y)?.let(hardware::look)
    }
    fun submit(text: String) {
        if (!foreground) return
        val action = CommandRouter.parseAction(text)
        val command = if (action is RobotAction.Simple) action.command else Command.CHAT
        if (command == Command.EMPTY) return
        interrupt()
        onTranscript(text.take(1000))
        if (command == Command.INVALID) { onReply("Please keep requests under 1000 characters."); return }
        if (command == Command.STOP) { stop(); return }
        if (command == Command.WAKE) {
            sleeping = false
            setCamera(true)
            speech.startListening()
            reply("I'm awake. Say track me to follow your face.")
            return
        }
        if (sleeping) { reply("I'm sleeping. Say wake up to resume."); return }

        when (action) {
            is RobotAction.SetTimer -> { setTimer(action.seconds, action.label); return }
            is RobotAction.SetAlarm -> { setAlarm(action.hour, action.minute, action.label); return }
            is RobotAction.PlayMusic -> { playMusic(action.targetApp, action.query, action.isPlaylist); return }
            is RobotAction.OpenApp -> { openApp(action.appName); return }
            is RobotAction.Simple -> Unit
        }

        when (command) {
            Command.SLEEP -> {
                sleeping = true
                stopMotion()
                setCamera(false)
                speech.stopListening()
                reply("Going to sleep.")
            }
            Command.LEFT -> look(-1f, 0f)
            Command.RIGHT -> look(1f, 0f)
            Command.UP -> look(0f, -1f)
            Command.DOWN -> look(0f, 1f)
            Command.CENTER -> look(0f, 0f)
            Command.TRACK -> { gate = gate.resume(); tracking = true; reply("Following faces on screen. No servos are connected.") }
            Command.HELLO -> reply("Hello! I'm your phone robot.")
            Command.HELP -> reply("Try track me, set timer for 5 minutes, start stopwatch, set alarm for 7 AM, time, date, battery, sleep, wake up, or stop.")
            Command.TIME -> reply("It's ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())}.")
            Command.DATE -> reply("Today is ${DateFormat.getDateInstance(DateFormat.FULL).format(Date())}.")
            Command.TIMER_STATUS -> timerStatus()
            Command.TIMER_CANCEL -> cancelTimer()
            Command.TIMER_ADD_MINUTE -> addTimerMinute()
            Command.STOPWATCH_START -> startStopwatch()
            Command.STOPWATCH_STOP -> stopStopwatch()
            Command.STOPWATCH_RESET -> resetStopwatch()
            Command.STOPWATCH_STATUS -> stopwatchStatus()
            Command.MEDIA_PLAY -> {
                isMediaPlaying = true
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                speech.setMediaPlaying(true)
                onFaceVisual?.invoke(FaceVisualMode.MEDIA, "Music Playing", 1, 0)
                reply("Resuming music playback.")
            }
            Command.MEDIA_PAUSE -> {
                isMediaPlaying = false
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
                speech.setMediaPlaying(false)
                onFaceVisual?.invoke(FaceVisualMode.MEDIA, "Music Paused", 0, 0)
                reply("Pausing music.")
            }
            Command.MEDIA_NEXT -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                onFaceVisual?.invoke(FaceVisualMode.MEDIA, "Next Track", if (isMediaPlaying) 1 else 0, 0)
                reply("Skipping to next track.")
            }
            Command.MEDIA_PREVIOUS -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                onFaceVisual?.invoke(FaceVisualMode.MEDIA, "Previous Track", if (isMediaPlaying) 1 else 0, 0)
                reply("Playing previous track.")
            }
            Command.SHOW_FACE -> {
                onFaceVisual?.invoke(FaceVisualMode.ROBOT, "Robot Face", 0, 0)
                reply("Showing robot face.")
            }
            Command.BATTERY -> reply(battery())
            Command.CHAT -> converse(text)
            else -> Unit
        }
    }

    fun dispatchMediaKey(keyCode: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        } catch (_: Exception) {}

        try {
            val downIntent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            }
            context.sendOrderedBroadcast(downIntent, null)
            val upIntent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, keyCode))
            }
            context.sendOrderedBroadcast(upIntent, null)
        } catch (_: Exception) {}
    }

    fun addTimerMinute() {
        if (timerTotalSeconds > 0 && timerEndTime > SystemClock.elapsedRealtime()) {
            timerTotalSeconds += 60
            timerEndTime += 60_000L
            val rem = maxOf(0L, (timerEndTime - SystemClock.elapsedRealtime() + 999) / 1000).toInt()
            onFaceVisual?.invoke(FaceVisualMode.TIMER, timerLabel, rem, timerTotalSeconds)
            reply("Added 1 minute. $rem seconds remaining.")
        } else {
            setTimer(60, "1 minute")
        }
    }

    private fun setTimer(seconds: Int, label: String) {
        cancelTimerInternal()
        timerTotalSeconds = seconds
        timerLabel = label
        timerEndTime = SystemClock.elapsedRealtime() + seconds * 1000L
        onFaceVisual?.invoke(FaceVisualMode.TIMER, timerLabel, seconds, timerTotalSeconds)

        val ticker = object : Runnable {
            override fun run() {
                val rem = maxOf(0L, (timerEndTime - SystemClock.elapsedRealtime() + 999) / 1000).toInt()
                if (rem <= 0) {
                    timerEndTime = 0L
                    timerRunnable = null
                    onFaceVisual?.invoke(FaceVisualMode.ROBOT, "Finished", 0, 0)
                    reply("Time's up! Your $timerLabel timer has finished!")
                } else {
                    onFaceVisual?.invoke(FaceVisualMode.TIMER, timerLabel, rem, timerTotalSeconds)
                    mainHandler.postDelayed(this, 500L)
                }
            }
        }
        timerRunnable = ticker
        mainHandler.postDelayed(ticker, 500L)
        reply("Timer set for $label.")
    }

    private fun timerStatus() {
        if (timerEndTime == 0L || SystemClock.elapsedRealtime() >= timerEndTime) {
            reply("There is no timer currently running.")
            return
        }
        val remaining = maxOf(0L, (timerEndTime - SystemClock.elapsedRealtime() + 999) / 1000)
        val mins = remaining / 60
        val secs = remaining % 60
        val timeString = when {
            mins > 0 && secs > 0 -> "$mins minute${if (mins > 1) "s" else ""} and $secs second${if (secs > 1) "s" else ""}"
            mins > 0 -> "$mins minute${if (mins > 1) "s" else ""}"
            else -> "$secs second${if (secs > 1) "s" else ""}"
        }
        onFaceVisual?.invoke(FaceVisualMode.TIMER, timerLabel, remaining.toInt(), timerTotalSeconds)
        reply("You have $timeString left on your timer.")
    }

    private fun cancelTimerInternal() {
        timerRunnable?.let { mainHandler.removeCallbacks(it) }
        timerRunnable = null
        timerEndTime = 0L
    }

    fun cancelTimer() {
        if (timerEndTime == 0L) {
            reply("There is no active timer to cancel.")
        } else {
            cancelTimerInternal()
            onFaceVisual?.invoke(FaceVisualMode.ROBOT, "Robot Face", 0, 0)
            reply("Your timer has been cancelled.")
        }
    }

    fun toggleStopwatch() {
        if (stopwatchRunning) stopStopwatch() else startStopwatch()
    }

    fun startStopwatch() {
        if (stopwatchRunning) {
            reply("The stopwatch is already running.")
            return
        }
        stopwatchRunning = true
        stopwatchStart = SystemClock.elapsedRealtime()
        onFaceVisual?.invoke(FaceVisualMode.STOPWATCH, "Stopwatch", 0, 0)
        startStopwatchTicker()
        reply("Stopwatch started.")
    }

    private fun startStopwatchTicker() {
        stopwatchTicker?.let { mainHandler.removeCallbacks(it) }
        val ticker = object : Runnable {
            override fun run() {
                if (stopwatchRunning) {
                    val current = stopwatchAccumulated + (SystemClock.elapsedRealtime() - stopwatchStart)
                    onStopwatchTick?.invoke(current, true)
                    mainHandler.postDelayed(this, 60L)
                }
            }
        }
        stopwatchTicker = ticker
        mainHandler.post(ticker)
    }

    fun stopStopwatch() {
        if (!stopwatchRunning) {
            reply("The stopwatch is not currently running.")
            return
        }
        stopwatchAccumulated += SystemClock.elapsedRealtime() - stopwatchStart
        stopwatchRunning = false
        stopwatchTicker?.let { mainHandler.removeCallbacks(it) }
        onStopwatchTick?.invoke(stopwatchAccumulated, false)
        val totalSec = stopwatchAccumulated / 1000
        val mins = totalSec / 60
        val secs = totalSec % 60
        reply("Stopwatch stopped at ${if (mins > 0) "$mins minutes and " else ""}$secs seconds.")
    }

    fun resetStopwatch() {
        stopwatchRunning = false
        stopwatchStart = 0L
        stopwatchAccumulated = 0L
        stopwatchTicker?.let { mainHandler.removeCallbacks(it) }
        onStopwatchTick?.invoke(0L, false)
        reply("Stopwatch reset to zero.")
    }

    private fun stopwatchStatus() {
        val currentElapsed = stopwatchAccumulated + if (stopwatchRunning) {
            SystemClock.elapsedRealtime() - stopwatchStart
        } else 0L
        val totalSec = currentElapsed / 1000
        val mins = totalSec / 60
        val secs = totalSec % 60
        val statusText = if (stopwatchRunning) "running" else "stopped"
        reply("The stopwatch is $statusText at ${if (mins > 0) "$mins minutes and " else ""}$secs seconds.")
    }

    private fun setAlarm(hour: Int, minute: Int, label: String) {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "Robot Alarm")
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val success = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (success) {
            reply("Alarm set for $label in your Clock app.")
        } else {
            reply("Could not set system alarm. Please check clock app permissions.")
        }
    }
    fun stop() {
        if (isMediaPlaying) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            isMediaPlaying = false
            speech.setMediaPlaying(false)
        }
        interrupt(); stopMotion(); speech.stopListening(); updateMode()
        if (sleeping) {
            onReply("Stopped. Robot is currently sleeping; say wake up to resume.")
        } else {
            onReply("Stopped. Tracking and speech are off; camera remains available. Sleep turns the camera off.")
        }
    }
    fun settingsChanged(value: CloudSettings) { interrupt(); settings = value }
    private fun interrupt() {
        cloud.cancel(); thinking = false
        speech.stopSpeaking()
        speaking = false; updateMode()
    }
    private fun stopMotion() { gate = gate.stop(); tracking = false; hardware.stop() }
    private fun look(x: Float, y: Float) {
        tracking = false; gate = gate.resume()
        gate.accept(x, y)?.let(hardware::look)
        reply("Moving my eyes on screen. No servos are connected.")
    }
    private fun converse(text: String) {
        if (!CommandRouter.needsCloud(Command.CHAT, settings.enabled, sleeping)) {
            reply("That needs online AI. Enable a backend in AI settings, or say help for offline commands.")
            return
        }
        thinking = true; updateMode()
        cloud.ask(settings, text) { result ->
            thinking = false
            if (foreground) result.fold(::reply) { onReply(it.message ?: "AI request failed."); updateMode() }
        }
    }
    private fun reply(text: String) { onReply(text); updateMode(); speech.speak(text) }
    private fun updateMode() {
        onMode(when { !foreground -> "Paused"; speaking -> "Speaking"; listening -> "Listening";
            thinking -> "Thinking"; sleeping -> "Sleeping"; else -> "Ready" })
    }
    private fun battery(): String = runCatching {
        val info = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = info?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = info?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) "Battery is ${100 * level / scale} percent." else "Battery level is unavailable."
    }.getOrDefault("Battery level is unavailable.")

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun findInstalledPackage(name: String): String? {
        val lower = name.trim().lowercase()
        val aliases = mapOf(
            "spotify" to listOf("com.spotify.music"),
            "bitchord" to listOf("com.music.bitchord", "com.bitchord", "org.bitchord", "io.bitchord", "net.bitchord"),
            "bit chord" to listOf("com.music.bitchord", "com.bitchord", "org.bitchord", "io.bitchord", "net.bitchord"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "yt music" to listOf("com.google.android.apps.youtube.music"),
            "youtube" to listOf("com.google.android.youtube"),
            "chrome" to listOf("com.android.chrome"),
            "camera" to listOf("com.android.camera", "com.google.android.GoogleCamera"),
            "settings" to listOf("com.android.settings"),
            "clock" to listOf("com.google.android.deskclock", "com.android.deskclock"),
            "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
            "whatsapp" to listOf("com.whatsapp")
        )

        aliases[lower]?.forEach { pkg ->
            if (isPackageInstalled(pkg)) return pkg
        }

        try {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val activities = pm.queryIntentActivities(launcherIntent, 0)
            for (resolveInfo in activities) {
                val label = resolveInfo.loadLabel(pm).toString().lowercase()
                val pkg = resolveInfo.activityInfo.packageName
                if (label == lower || label.contains(lower) || pkg.lowercase().contains(lower)) {
                    return pkg
                }
            }
        } catch (_: Exception) {}

        return null
    }

    private fun bringAppToFront() {
        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    private fun openApp(appName: String) {
        val pkg = findInstalledPackage(appName)
        if (pkg != null) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(launchIntent)
                reply("Opening ${appName.replaceFirstChar { it.uppercase() }}.")
                return
            }
        }
        reply("Could not find $appName installed on this device.")
    }

    private fun playMusic(targetApp: String?, query: String?, isPlaylist: Boolean) {
        val target = targetApp?.lowercase() ?: "bitchord"
        val bitchordPkg = findInstalledPackage("bitchord")
        val isExplicitBitchord = target == "bitchord"
        val isExplicitSpotify = target == "spotify"

        // 1. BitChord (Primary default & prioritized)
        if (isExplicitBitchord || (!isExplicitSpotify && bitchordPkg != null)) {
            if (bitchordPkg != null) {
                isMediaPlaying = true
                speech.setMediaPlaying(true)
                val label = if (isPlaylist) "playlist $query" else (query ?: "BitChord Music")
                onFaceVisual?.invoke(FaceVisualMode.MEDIA, label, 1, 0)

                val launchIntent = context.packageManager.getLaunchIntentForPackage(bitchordPkg)?.apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                if (launchIntent != null) {
                    try {
                        context.startActivity(launchIntent)
                    } catch (_: Exception) {}
                }

                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)

                // Keep Phone Robot in foreground so playback remains inside robot interface
                mainHandler.postDelayed({ bringAppToFront() }, 400L)

                if (!query.isNullOrBlank()) {
                    reply("Playing $label on BitChord.")
                } else {
                    reply("Playing music on BitChord.")
                }
                return
            } else if (isExplicitBitchord && targetApp != null) {
                reply("BitChord is not installed on this device.")
                return
            }
        }

        // 2. Spotify
        val spotifyPkg = "com.spotify.music"
        if (target == "spotify" || isPackageInstalled(spotifyPkg)) {
            if (isPackageInstalled(spotifyPkg)) {
                isMediaPlaying = true
                speech.setMediaPlaying(true)
                if (query.isNullOrBlank()) {
                    val intent = context.packageManager.getLaunchIntentForPackage(spotifyPkg)?.apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    if (intent != null) {
                        try {
                            context.startActivity(intent)
                        } catch (_: Exception) {}
                        onFaceVisual?.invoke(FaceVisualMode.MEDIA, "Spotify Music", 1, 0)
                        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                        mainHandler.postDelayed({ bringAppToFront() }, 400L)
                        reply("Playing music on Spotify.")
                        return
                    }
                } else {
                    val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                        setPackage(spotifyPkg)
                        if (isPlaylist) {
                            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/playlist")
                            putExtra("android.intent.extra.focus", "vnd.android.cursor.item/playlist")
                        } else {
                            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                        }
                        putExtra(SearchManager.QUERY, query)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try {
                        context.startActivity(playIntent)
                        val label = if (isPlaylist) "playlist $query" else query
                        onFaceVisual?.invoke(FaceVisualMode.MEDIA, label, 1, 0)
                        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                        mainHandler.postDelayed({ bringAppToFront() }, 400L)
                        reply("Playing $label on Spotify.")
                        return
                    } catch (_: Exception) {
                        val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${Uri.encode(query)}")).apply {
                            setPackage(spotifyPkg)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        try {
                            context.startActivity(uriIntent)
                            onFaceVisual?.invoke(FaceVisualMode.MEDIA, query, 1, 0)
                            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                            mainHandler.postDelayed({ bringAppToFront() }, 400L)
                            reply("Opening $query on Spotify.")
                            return
                        } catch (_: Exception) {}
                    }
                }
            } else if (target == "spotify") {
                reply("Spotify is not installed on this device.")
                return
            }
        }

        // 3. YouTube Music
        val ytMusicPkg = "com.google.android.apps.youtube.music"
        if (isPackageInstalled(ytMusicPkg)) {
            val intent = context.packageManager.getLaunchIntentForPackage(ytMusicPkg)?.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            if (intent != null) {
                isMediaPlaying = true
                speech.setMediaPlaying(true)
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {}
                onFaceVisual?.invoke(FaceVisualMode.MEDIA, query ?: "YouTube Music", 1, 0)
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                mainHandler.postDelayed({ bringAppToFront() }, 400L)
                reply("Playing music on YouTube Music.")
                return
            }
        }

        // 4. Fallback system media intent
        try {
            isMediaPlaying = true
            speech.setMediaPlaying(true)
            val mediaIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                if (isPlaylist) {
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/playlist")
                }
                if (!query.isNullOrBlank()) {
                    putExtra(SearchManager.QUERY, query)
                }
            }
            context.startActivity(mediaIntent)
            onFaceVisual?.invoke(FaceVisualMode.MEDIA, query ?: "Music", 1, 0)
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            mainHandler.postDelayed({ bringAppToFront() }, 400L)
            reply(if (isPlaylist) "Playing playlist." else "Playing music.")
        } catch (_: Exception) {
            isMediaPlaying = false
            speech.setMediaPlaying(false)
            reply("No music app found on this device.")
        }
    }
}
