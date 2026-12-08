package dev.phonerobot.core

import org.junit.Assert.*
import org.junit.Test

class RobotRulesTest {
    @Test fun `ordinary conversation containing stop is not an actuator command`() {
        assertEquals(Command.CHAT, CommandRouter.parse("Why do trains stop?"))
        assertEquals(Command.CHAT, CommandRouter.parse("don't look left"))
    }
    @Test fun `local commands tolerate casing punctuation and whitespace`() {
        assertEquals(Command.STOP, CommandRouter.parse(" STOP! "))
        assertEquals(Command.LEFT, CommandRouter.parse("Look   left."))
        assertEquals(Command.WAKE, CommandRouter.parse("wake up"))
    }
    @Test fun `blank and excessive inputs are rejected before routing`() {
        assertEquals(Command.EMPTY, CommandRouter.parse("   "))
        assertEquals(Command.INVALID, CommandRouter.parse("x".repeat(1001)))
    }
    @Test fun `cloud is optional and never handles local commands`() {
        assertFalse(CommandRouter.needsCloud(Command.LEFT, true, false))
        assertFalse(CommandRouter.needsCloud(Command.CHAT, false, false))
        assertFalse(CommandRouter.needsCloud(Command.CHAT, true, true))
        assertTrue(CommandRouter.needsCloud(Command.CHAT, true, false))
    }
    @Test fun `motion clamps valid targets and rejects nonfinite values`() {
        assertEquals(MotionTarget(1f, -1f), MotionTarget.bounded(9f, -3f))
        assertNull(MotionTarget.bounded(Float.NaN, 0f))
        assertNull(MotionTarget.bounded(0f, Float.POSITIVE_INFINITY))
    }
    @Test fun `timer commands parse seconds correctly`() {
        val action1 = CommandRouter.parseAction("set timer for 5 minutes")
        assertTrue(action1 is RobotAction.SetTimer)
        assertEquals(300, (action1 as RobotAction.SetTimer).seconds)

        val action2 = CommandRouter.parseAction("timer 30 seconds")
        assertTrue(action2 is RobotAction.SetTimer)
        assertEquals(30, (action2 as RobotAction.SetTimer).seconds)

        assertEquals(Command.TIMER_STATUS, CommandRouter.parse("timer status"))
        assertEquals(Command.TIMER_CANCEL, CommandRouter.parse("cancel timer"))
    }
    @Test fun `alarm commands parse hour and minute correctly`() {
        val action = CommandRouter.parseAction("set alarm for 7:30 am")
        assertTrue(action is RobotAction.SetAlarm)
        assertEquals(7, (action as RobotAction.SetAlarm).hour)
        assertEquals(30, action.minute)

        val actionPm = CommandRouter.parseAction("set alarm for 8 pm")
        assertTrue(actionPm is RobotAction.SetAlarm)
        assertEquals(20, (actionPm as RobotAction.SetAlarm).hour)
        assertEquals(0, actionPm.minute)
    }
    @Test fun `stopwatch commands parse correctly`() {
        assertEquals(Command.STOPWATCH_START, CommandRouter.parse("start stopwatch"))
        assertEquals(Command.STOPWATCH_STOP, CommandRouter.parse("stop stopwatch"))
        assertEquals(Command.STOPWATCH_RESET, CommandRouter.parse("reset stopwatch"))
        assertEquals(Command.STOPWATCH_STATUS, CommandRouter.parse("how much time on stopwatch"))
    }
    @Test fun `time and date natural language variants route correctly`() {
        assertEquals(Command.TIME, CommandRouter.parse("tell me the time"))
        assertEquals(Command.TIME, CommandRouter.parse("what's the time"))
        assertEquals(Command.DATE, CommandRouter.parse("what day is it"))
        assertEquals(Command.DATE, CommandRouter.parse("today's date"))
    }
    @Test fun `natural language timer phrases parse correctly`() {
        val action1 = CommandRouter.parseAction("can you set a timer for five minutes")
        assertTrue(action1 is RobotAction.SetTimer)
        assertEquals(300, (action1 as RobotAction.SetTimer).seconds)

        val action2 = CommandRouter.parseAction("set a timer for half an hour")
        assertTrue(action2 is RobotAction.SetTimer)
        assertEquals(1800, (action2 as RobotAction.SetTimer).seconds)

        val action3 = CommandRouter.parseAction("timer for twenty five seconds")
        assertTrue(action3 is RobotAction.SetTimer)
        assertEquals(25, (action3 as RobotAction.SetTimer).seconds)

        val action4 = CommandRouter.parseAction("give me a ten minute timer")
        assertTrue(action4 is RobotAction.SetTimer)
        assertEquals(600, (action4 as RobotAction.SetTimer).seconds)

        val action5 = CommandRouter.parseAction("remind me in 15 minutes")
        assertTrue(action5 is RobotAction.SetTimer)
        assertEquals(900, (action5 as RobotAction.SetTimer).seconds)

        assertEquals(Command.TIMER_STATUS, CommandRouter.parse("how much time left on the timer"))
        assertEquals(Command.TIMER_CANCEL, CommandRouter.parse("please turn off the timer"))
    }
    @Test fun `natural language alarm phrases parse correctly`() {
        val action1 = CommandRouter.parseAction("wake me up at 7 am")
        assertTrue(action1 is RobotAction.SetAlarm)
        assertEquals(7, (action1 as RobotAction.SetAlarm).hour)
        assertEquals(0, (action1 as RobotAction.SetAlarm).minute)

        val action2 = CommandRouter.parseAction("wake me up at 7 in the morning")
        assertTrue(action2 is RobotAction.SetAlarm)
        assertEquals(7, (action2 as RobotAction.SetAlarm).hour)
        assertEquals(0, (action2 as RobotAction.SetAlarm).minute)

        val action3 = CommandRouter.parseAction("wake me up at 6 in the evening")
        assertTrue(action3 is RobotAction.SetAlarm)
        assertEquals(18, (action3 as RobotAction.SetAlarm).hour)
        assertEquals(0, (action3 as RobotAction.SetAlarm).minute)

        val action4 = CommandRouter.parseAction("can you set an alarm for 8:45 pm please")
        assertTrue(action4 is RobotAction.SetAlarm)
        assertEquals(20, (action4 as RobotAction.SetAlarm).hour)
        assertEquals(45, (action4 as RobotAction.SetAlarm).minute)
    }
    @Test fun `natural language stopwatch phrases parse correctly`() {
        assertEquals(Command.STOPWATCH_START, CommandRouter.parse("can you start the stopwatch"))
        assertEquals(Command.STOPWATCH_STOP, CommandRouter.parse("pause the stopwatch"))
        assertEquals(Command.STOPWATCH_RESET, CommandRouter.parse("reset the stopwatch"))
        assertEquals(Command.STOPWATCH_STATUS, CommandRouter.parse("what is the stopwatch at"))
    }
    @Test fun `natural language time and date phrases parse correctly`() {
        assertEquals(Command.DATE, CommandRouter.parse("what day is today"))
        assertEquals(Command.DATE, CommandRouter.parse("what is today"))
        assertEquals(Command.DATE, CommandRouter.parse("what's today"))
        assertEquals(Command.DATE, CommandRouter.parse("tell me the day"))
        assertEquals(Command.TIME, CommandRouter.parse("can you tell me the time"))
        assertEquals(Command.TIME, CommandRouter.parse("what time is it right now"))
        assertEquals(Command.TIME, CommandRouter.parse("do you have the time"))
    }
    @Test fun `natural language battery movement and help phrases parse correctly`() {
        assertEquals(Command.BATTERY, CommandRouter.parse("how much battery do you have"))
        assertEquals(Command.BATTERY, CommandRouter.parse("check battery"))
        assertEquals(Command.LEFT, CommandRouter.parse("turn left"))
        assertEquals(Command.RIGHT, CommandRouter.parse("turn right"))
        assertEquals(Command.HELP, CommandRouter.parse("what can you do"))
    }
    @Test fun `music playback and playlist commands parse correctly`() {
        val s1 = CommandRouter.parseAction("open spotify")
        assertTrue(s1 is RobotAction.OpenApp)
        assertEquals("spotify", (s1 as RobotAction.OpenApp).appName)

        val s2 = CommandRouter.parseAction("open bitchord")
        assertTrue(s2 is RobotAction.OpenApp)
        assertEquals("bitchord", (s2 as RobotAction.OpenApp).appName)

        val s3 = CommandRouter.parseAction("play music on spotify")
        assertTrue(s3 is RobotAction.PlayMusic)
        assertEquals("spotify", (s3 as RobotAction.PlayMusic).targetApp)
        assertNull(s3.query)
        assertFalse(s3.isPlaylist)

        val s4 = CommandRouter.parseAction("play starboy on spotify")
        assertTrue(s4 is RobotAction.PlayMusic)
        assertEquals("spotify", (s4 as RobotAction.PlayMusic).targetApp)
        assertEquals("starboy", s4.query)
        assertFalse(s4.isPlaylist)

        val s5 = CommandRouter.parseAction("play music on bitchord")
        assertTrue(s5 is RobotAction.PlayMusic)
        assertEquals("bitchord", (s5 as RobotAction.PlayMusic).targetApp)
        assertNull(s5.query)
        assertFalse(s5.isPlaylist)

        val s6 = CommandRouter.parseAction("play rap on bitchord")
        assertTrue(s6 is RobotAction.PlayMusic)
        assertEquals("bitchord", (s6 as RobotAction.PlayMusic).targetApp)
        assertEquals("rap", s6.query)
        assertFalse(s6.isPlaylist)

        val p1 = CommandRouter.parseAction("play my playlist on spotify")
        assertTrue(p1 is RobotAction.PlayMusic)
        assertEquals("spotify", (p1 as RobotAction.PlayMusic).targetApp)
        assertEquals("my playlist", p1.query)
        assertTrue(p1.isPlaylist)

        val p2 = CommandRouter.parseAction("play my workout playlist on spotify")
        assertTrue(p2 is RobotAction.PlayMusic)
        assertEquals("spotify", (p2 as RobotAction.PlayMusic).targetApp)
        assertTrue((p2.query ?: "").contains("workout"))
        assertTrue(p2.isPlaylist)

        val p3 = CommandRouter.parseAction("play my liked songs on spotify")
        assertTrue(p3 is RobotAction.PlayMusic)
        assertEquals("spotify", (p3 as RobotAction.PlayMusic).targetApp)
        assertEquals("liked songs", p3.query)
        assertTrue(p3.isPlaylist)

        val p4 = CommandRouter.parseAction("play my playlist on bitchord")
        assertTrue(p4 is RobotAction.PlayMusic)
        assertEquals("bitchord", (p4 as RobotAction.PlayMusic).targetApp)
        assertEquals("my playlist", p4.query)
        assertTrue(p4.isPlaylist)

        val p5 = CommandRouter.parseAction("play some music")
        assertTrue(p5 is RobotAction.PlayMusic)
        assertEquals("bitchord", (p5 as RobotAction.PlayMusic).targetApp)
        assertNull(p5.query)

        val a1 = CommandRouter.parseAction("launch youtube")
        assertTrue(a1 is RobotAction.OpenApp)
        assertEquals("youtube", (a1 as RobotAction.OpenApp).appName)
    }
    @Test fun `media control phrases and face display toggle route correctly`() {
        assertEquals(Command.MEDIA_PAUSE, CommandRouter.parse("pause music"))
        assertEquals(Command.MEDIA_PAUSE, CommandRouter.parse("pause song"))
        assertEquals(Command.MEDIA_PAUSE, CommandRouter.parse("pause the music"))
        assertEquals(Command.MEDIA_PAUSE, CommandRouter.parse("stop the music"))
        assertEquals(Command.MEDIA_PLAY, CommandRouter.parse("resume music"))
        assertEquals(Command.MEDIA_PLAY, CommandRouter.parse("unpause"))
        assertEquals(Command.MEDIA_PLAY, CommandRouter.parse("resume playback"))
        assertEquals(Command.MEDIA_NEXT, CommandRouter.parse("next song"))
        assertEquals(Command.MEDIA_NEXT, CommandRouter.parse("skip track"))
        assertEquals(Command.MEDIA_NEXT, CommandRouter.parse("skip"))
        assertEquals(Command.MEDIA_PREVIOUS, CommandRouter.parse("previous song"))
        assertEquals(Command.SHOW_FACE, CommandRouter.parse("show face"))
        assertEquals(Command.SHOW_FACE, CommandRouter.parse("hide player"))
        assertEquals(Command.SHOW_FACE, CommandRouter.parse("close timer"))
        assertEquals(Command.TIMER_ADD_MINUTE, CommandRouter.parse("add a minute"))
    }
    @Test fun `hyphenated number words and compound timer durations parse completely`() {
        val hyphenated = CommandRouter.parseAction("set a timer for twenty-five minutes")
        assertTrue(hyphenated is RobotAction.SetTimer)
        assertEquals(1500, (hyphenated as RobotAction.SetTimer).seconds)

        val compound = CommandRouter.parseAction("set a timer for 1 hour and 30 minutes")
        assertTrue(compound is RobotAction.SetTimer)
        assertEquals(5400, (compound as RobotAction.SetTimer).seconds)
    }
    @Test fun `stopped hardware gate rejects tracking until explicit resume`() {
        val active = MotionGate().resume()
        assertEquals(MotionTarget(0.2f, 0.4f), active.accept(0.2f, 0.4f))
        assertNull(active.stop().accept(0.2f, 0.4f))
        assertNull(MotionGate().accept(0f, 0f))
    }
}
