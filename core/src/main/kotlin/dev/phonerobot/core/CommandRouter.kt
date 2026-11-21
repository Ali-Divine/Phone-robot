package dev.phonerobot.core

import java.util.Locale

enum class Command {
    EMPTY, INVALID, STOP, SLEEP, WAKE, LEFT, RIGHT, UP, DOWN, CENTER,
    TRACK, HELLO, HELP, TIME, DATE, BATTERY,
    TIMER_STATUS, TIMER_CANCEL, TIMER_ADD_MINUTE,
    STOPWATCH_START, STOPWATCH_STOP, STOPWATCH_RESET, STOPWATCH_STATUS,
    MEDIA_PLAY, MEDIA_PAUSE, MEDIA_NEXT, MEDIA_PREVIOUS, SHOW_FACE,
    CHAT
}

sealed class RobotAction {
    data class Simple(val command: Command) : RobotAction()
    data class SetTimer(val seconds: Int, val label: String) : RobotAction()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : RobotAction()
    data class PlayMusic(val targetApp: String?, val query: String?, val isPlaylist: Boolean = false) : RobotAction()
    data class OpenApp(val appName: String) : RobotAction()
}

object CommandRouter {
    private val spaces = Regex("""\s+""")
    private val conversationalPrefixes = Regex(
        """\b(can you please|could you please|can you|could you|please|hey robot|hey|robot|would you|i want you to|help me|tell me)\b""",
        RegexOption.IGNORE_CASE
    )

    private val numberWords = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
        "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30,
        "forty" to 40, "fifty" to 50, "sixty" to 60
    )

    private val compoundTens = listOf("twenty", "thirty", "forty", "fifty")
    private val ones = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

    private val exactCommands = mapOf(
        "stop" to Command.STOP, "emergency stop" to Command.STOP, "stop moving" to Command.STOP,
        "sleep" to Command.SLEEP, "go to sleep" to Command.SLEEP,
        "wake up" to Command.WAKE, "wake" to Command.WAKE,
        "look left" to Command.LEFT, "turn left" to Command.LEFT,
        "look right" to Command.RIGHT, "turn right" to Command.RIGHT,
        "look up" to Command.UP, "turn up" to Command.UP,
        "look down" to Command.DOWN, "turn down" to Command.DOWN,
        "look center" to Command.CENTER, "look centre" to Command.CENTER, "center" to Command.CENTER,
        "track me" to Command.TRACK, "follow my face" to Command.TRACK, "start tracking" to Command.TRACK, "track face" to Command.TRACK,
        "hello" to Command.HELLO, "hi" to Command.HELLO, "hey" to Command.HELLO,
        "help" to Command.HELP, "what can you do" to Command.HELP,
        "battery" to Command.BATTERY, "battery level" to Command.BATTERY,
    )

    private fun normalize(text: String): String {
        var t = text.trim().trimEnd('.', '!', '?').lowercase(Locale.ROOT).replace(spaces, " ")
        t = t.replace(Regex("""\bhalf\s+an?\s+hour\b"""), "30 minutes")
        t = t.replace(Regex("""\bhalf\s+a\s+minute\b"""), "30 seconds")
        t = t.replace(Regex("""\b(a|an)\s+(second|minute|hour|sec|min|hr)\b"""), "1 $2")

        for (tens in compoundTens) {
            for (one in ones) {
                val compound = "$tens $one"
                if (compound in t) {
                    val num = (numberWords[tens] ?: 0) + (numberWords[one] ?: 0)
                    t = t.replace(compound, num.toString())
                }
            }
        }
        for ((word, num) in numberWords) {
            t = t.replace(Regex("""\b$word\b"""), num.toString())
        }
        return t.replace(spaces, " ").trim()
    }

    private fun stripPrefixes(text: String): String {
        return text.replace(conversationalPrefixes, " ").replace(spaces, " ").trim()
    }

    fun parseAction(text: String): RobotAction {
        if (text.length > 1000) return RobotAction.Simple(Command.INVALID)
        val rawCleaned = text.trim().trimEnd('.', '!', '?').lowercase(Locale.ROOT).replace(spaces, " ")
        if (rawCleaned.isBlank()) return RobotAction.Simple(Command.EMPTY)

        // Exact physical commands check first
        exactCommands[rawCleaned]?.let { return RobotAction.Simple(it) }

        val normalized = normalize(rawCleaned)
        val stripped = stripPrefixes(normalized)

        // Check if exact commands match stripped version (e.g. "please stop" -> "stop")
        exactCommands[stripped]?.let { return RobotAction.Simple(it) }

        // Help matching
        if (normalized in listOf("help", "what can you do", "commands", "show commands", "list commands", "help me") ||
            normalized.contains("what can you do") || normalized.contains("what commands")) {
            return RobotAction.Simple(Command.HELP)
        }

        // Battery matching
        if (normalized.contains("battery") || normalized.contains("power level")) {
            return RobotAction.Simple(Command.BATTERY)
        }

        // Face display toggle
        if (normalized in listOf("show face", "show eyes", "hide player", "hide timer", "close player", "close timer", "close stopwatch", "back to face", "robot face") ||
            normalized.contains("show face") || normalized.contains("show robot face") || normalized.contains("show eyes")) {
            return RobotAction.Simple(Command.SHOW_FACE)
        }

        // Add minute to timer
        if (normalized in listOf("add a minute", "add 1 minute", "add one minute", "add minute", "plus 1 minute", "plus one minute", "+1 minute") ||
            normalized.contains("add 1 minute") || normalized.contains("add a minute") ||
            normalized.contains("add one minute") || normalized.contains("add minute") ||
            rawCleaned.contains("add a minute")) {
            return RobotAction.Simple(Command.TIMER_ADD_MINUTE)
        }

        // Media controls (pause, play/resume, next, previous)
        if (normalized in listOf("pause music", "pause song", "stop music", "pause track", "pause the music", "stop the music", "pause playback") ||
            stripped in listOf("pause", "pause music", "pause song", "stop music", "pause the music", "stop the music", "pause playback")) {
            return RobotAction.Simple(Command.MEDIA_PAUSE)
        }
        if (normalized in listOf("resume music", "resume song", "unpause", "continue music", "resume playback", "continue playback") ||
            stripped in listOf("resume", "unpause", "continue music", "resume playback", "continue playback")) {
            return RobotAction.Simple(Command.MEDIA_PLAY)
        }
        if (normalized in listOf("next song", "next track", "skip song", "skip track", "next track please") ||
            stripped in listOf("next song", "next track", "skip", "next", "skip song", "skip track")) {
            return RobotAction.Simple(Command.MEDIA_NEXT)
        }
        if (normalized in listOf("previous song", "previous track", "last song", "back song", "prev song") ||
            stripped in listOf("previous song", "previous track", "last song", "previous", "prev")) {
            return RobotAction.Simple(Command.MEDIA_PREVIOUS)
        }

        // 1. Timer matching
        if ("timer" in normalized || "time me" in normalized || "countdown" in normalized ||
            "remind me in" in normalized || "reminder for" in normalized) {
            if (Regex("""\b(cancel|stop|clear|delete|reset|kill|end|turn off|shut off)\b""").containsMatchIn(normalized)) {
                return RobotAction.Simple(Command.TIMER_CANCEL)
            }
            if (Regex("""\b(status|how much|remaining|left|how long|check|where is)\b""").containsMatchIn(normalized)) {
                return RobotAction.Simple(Command.TIMER_STATUS)
            }
            val m = Regex("""(\d+)\s*(second|sec|minute|min|hour|hr)s?""").find(normalized)
            if (m != null) {
                val count = m.groupValues[1].toIntOrNull() ?: 0
                val unit = m.groupValues[2]
                val seconds = when {
                    unit.startsWith("sec") -> count
                    unit.startsWith("min") -> count * 60
                    unit.startsWith("hour") || unit.startsWith("hr") -> count * 3600
                    else -> count
                }
                if (seconds > 0) {
                    val label = "$count $unit${if (count > 1) "s" else ""}"
                    return RobotAction.SetTimer(seconds, label)
                }
            }
            // If user just said "timer" or "check the timer"
            return RobotAction.Simple(Command.TIMER_STATUS)
        }

        // 2. Stopwatch matching
        if ("stopwatch" in normalized || "stop watch" in normalized) {
            if (Regex("""\b(reset|clear|zero|restart)\b""").containsMatchIn(normalized)) {
                return RobotAction.Simple(Command.STOPWATCH_RESET)
            }
            if (Regex("""\b(start|begin|resume|go|run|turn on)\b""").containsMatchIn(normalized)) {
                return RobotAction.Simple(Command.STOPWATCH_START)
            }
            if (Regex("""\b(stop|pause|halt|end)\b""").containsMatchIn(normalized)) {
                return RobotAction.Simple(Command.STOPWATCH_STOP)
            }
            return RobotAction.Simple(Command.STOPWATCH_STATUS)
        }

        // 3. Alarm matching
        if ("alarm" in normalized || "wake me" in normalized || "wake up at" in normalized) {
            val m = Regex("""(?:at|for)?\s*(\d{1,2})(?::(\d{2})|\s+(\d{2}))?\s*(am|pm|o'?clock)?""").find(normalized)
            if (m != null) {
                val rawHour = m.groupValues[1].toIntOrNull() ?: -1
                val rawMin = m.groupValues[2].ifEmpty { m.groupValues[3] }.toIntOrNull() ?: 0
                var ampm = m.groupValues[4].lowercase()
                if (ampm.isEmpty() || ampm.startsWith("o")) {
                    if (Regex("""\b(morning)\b""").containsMatchIn(normalized)) ampm = "am"
                    else if (Regex("""\b(evening|night|afternoon)\b""").containsMatchIn(normalized)) ampm = "pm"
                }
                if (rawHour in 0..23 && rawMin in 0..59) {
                    var hour = rawHour
                    if (ampm == "pm" && hour < 12) hour += 12
                    if (ampm == "am" && hour == 12) hour = 0
                    val formatted = String.format(Locale.US, "%d:%02d %s",
                        if (hour == 0) 12 else if (hour > 12) hour - 12 else hour,
                        rawMin,
                        if (hour >= 12) "PM" else "AM"
                    )
                    return RobotAction.SetAlarm(hour, rawMin, formatted)
                }
            }
        }

        // 4. Time query matching
        val timeTriggers = listOf(
            "what time", "what's the time", "whats the time", "what is the time", "tell me the time",
            "current time", "got the time", "have the time", "know the time", "the time now",
            "time is it", "check the time", "time please", "time right now", "tell me time"
        )
        if (timeTriggers.any { it in normalized } ||
            (normalized.contains("time") && (normalized.contains("what") || normalized.contains("tell") ||
             normalized.contains("current") || normalized.contains("now") || normalized.contains("check")))) {
            return RobotAction.Simple(Command.TIME)
        }

        // 5. Date / Day query matching
        val dateTriggers = listOf(
            "what day", "what's the day", "whats the day", "which day", "today's day", "day is it",
            "day is today", "what date", "what's the date", "whats the date", "which date",
            "today's date", "todays date", "date today", "tell me the date", "what is the date",
            "what is today date", "what day are we", "tell me today's date", "what is today",
            "what's today", "whats today", "tell me the day", "day of the week", "current date"
        )
        if (dateTriggers.any { it in normalized } ||
            ((normalized.contains("date") || normalized.contains("day")) &&
             (normalized.contains("what") || normalized.contains("today") || normalized.contains("tell") || normalized.contains("which")))) {
            return RobotAction.Simple(Command.DATE)
        }

        // 6. Music commands (Spotify, BitChord, generic music playback & playlists)
        val isPlaylistIntent = "playlist" in normalized || "liked songs" in normalized || "favorites" in normalized
        fun extractPlaylistName(text: String): String {
            if ("liked songs" in text) return "liked songs"
            if ("favorites" in text) return "favorites"
            var q = text.replace(Regex("""\b(can you please|could you please|please|play|start|listen to)\b"""), " ")
            q = q.replace(Regex("""\bon\s+(spotify|bitchord)\b"""), " ")
            q = q.replace(Regex("""\bmy\s+playlist\b"""), "my playlist")
            q = q.replace(spaces, " ").trim()
            return if (q.isBlank() || q == "playlist") "my playlist" else q
        }

        if ("spotify" in normalized) {
            if (isPlaylistIntent) {
                return RobotAction.PlayMusic("spotify", extractPlaylistName(normalized), isPlaylist = true)
            }
            val m = Regex("""\bplay\s+(.*?)\s+on\s+spotify\b""").find(normalized)
            if (m != null) {
                val q = m.groupValues[1].trim()
                val query = if (q in listOf("music", "some music", "songs", "a song", "track", "tracks")) null else q
                return RobotAction.PlayMusic("spotify", query, isPlaylist = false)
            }
            if (Regex("""\b(play|listen|hear)\b""").containsMatchIn(normalized) || "to play" in normalized) {
                return RobotAction.PlayMusic("spotify", null, isPlaylist = false)
            }
        }

        if ("bitchord" in normalized) {
            if (isPlaylistIntent) {
                return RobotAction.PlayMusic("bitchord", extractPlaylistName(normalized), isPlaylist = true)
            }
            val m = Regex("""\bplay\s+(.*?)\s+on\s+bitchord\b""").find(normalized)
            if (m != null) {
                val q = m.groupValues[1].trim()
                val query = if (q in listOf("music", "some music", "songs", "a song", "track", "tracks")) null else q
                return RobotAction.PlayMusic("bitchord", query, isPlaylist = false)
            }
            if (Regex("""\b(play|listen|hear)\b""").containsMatchIn(normalized) || "to play" in normalized) {
                return RobotAction.PlayMusic("bitchord", null, isPlaylist = false)
            }
        }

        if (isPlaylistIntent && ("play" in normalized || "listen" in normalized)) {
            return RobotAction.PlayMusic("bitchord", extractPlaylistName(normalized), isPlaylist = true)
        }

        if (stripped.matches(Regex("""^play\s+(?:some\s+)?(?:music|songs|tracks)$""")) ||
            normalized.matches(Regex("""^(?:please\s+)?play\s+(?:some\s+)?(?:music|songs|tracks)$"""))) {
            return RobotAction.PlayMusic("bitchord", null, isPlaylist = false)
        }

        if (stripped.startsWith("play song ") || stripped.startsWith("play track ")) {
            val q = stripped.removePrefix("play song ").removePrefix("play track ").trim()
            if (q.isNotEmpty()) return RobotAction.PlayMusic("bitchord", q, isPlaylist = false)
        }

        val byMatch = Regex("""^play\s+(?:music|song|track)?\s*by\s+(.+)$""").find(stripped)
        if (byMatch != null) {
            val artist = byMatch.groupValues[1].trim()
            if (artist.isNotEmpty()) return RobotAction.PlayMusic("bitchord", artist, isPlaylist = false)
        }

        // 7. Open / Launch app commands
        val openMatch = Regex("""^(?:open|launch)\s+(?:the\s+app\s+|app\s+)?([a-z0-9_ -]+)$""").find(stripped)
        if (openMatch != null) {
            val appName = openMatch.groupValues[1].trim()
            if (appName.isNotEmpty()) {
                return RobotAction.OpenApp(appName)
            }
        }

        return RobotAction.Simple(Command.CHAT)
    }

    fun parse(text: String): Command {
        val action = parseAction(text)
        return if (action is RobotAction.Simple) action.command else Command.CHAT
    }

    fun needsCloud(command: Command, enabled: Boolean, sleeping: Boolean): Boolean =
        command == Command.CHAT && enabled && !sleeping
}
