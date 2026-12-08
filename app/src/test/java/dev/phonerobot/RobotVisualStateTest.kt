package dev.phonerobot

import android.os.Looper
import dev.phonerobot.core.MotionTarget
import dev.phonerobot.core.RobotHardware
import dev.phonerobot.speech.RobotSpeech
import dev.phonerobot.ui.FaceVisualMode
import dev.phonerobot.ui.RobotFaceView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class RobotVisualStateTest {
    @Test fun startStopwatchEmitsRunningFlag() {
        val context = RuntimeEnvironment.getApplication()
        val speech = RobotSpeech(context, onText = {}, onStatus = {}, onSpeaking = {})
        val hardware = object : RobotHardware {
            override fun look(target: MotionTarget) {}
            override fun stop() {}
        }
        val visuals = mutableListOf<Triple<FaceVisualMode, String, Int>>()
        val controller = RobotController(
            context = context,
            speech = speech,
            cloud = dev.phonerobot.cloud.CloudClient(),
            hardware = hardware,
            onMode = {},
            onReply = {},
            onTranscript = {},
            setCamera = {},
        )
        controller.onFaceVisual = { mode, title, val1, val2 ->
            visuals.add(Triple(mode, title, if (mode == FaceVisualMode.STOPWATCH) val2 else val1))
        }
        controller.resume()
        controller.startStopwatch()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()

        val swEvent = visuals.last { it.first == FaceVisualMode.STOPWATCH }
        assertEquals("startStopwatch must signal running (val2 == 1)", 1, swEvent.third)
        speech.close()
    }

    @Test fun nextTrackWhilePausedKeepsMediaPlayingFalse() {
        val context = RuntimeEnvironment.getApplication()
        val speech = RobotSpeech(context, onText = {}, onStatus = {}, onSpeaking = {})
        val hardware = object : RobotHardware {
            override fun look(target: MotionTarget) {}
            override fun stop() {}
        }
        val face = RobotFaceView(context)
        val controller = RobotController(
            context = context,
            speech = speech,
            cloud = dev.phonerobot.cloud.CloudClient(),
            hardware = hardware,
            onMode = {},
            onReply = {},
            onTranscript = {},
            setCamera = {},
        )
        controller.onFaceVisual = { mode, title, val1, val2 ->
            MainActivity.applyFaceVisual(face, mode, title, val1, val2)
        }
        controller.resume()
        controller.submit("pause music")
        assertFalse(face.mediaPlaying)
        controller.submit("next song")
        assertFalse("next song while paused must not flip mediaPlaying to true", face.mediaPlaying)
        speech.close()
    }
}
