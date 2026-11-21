package dev.phonerobot.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.camera.view.PreviewView

class RobotScreen(private val context: Context) {
    val rootContainer = FrameLayout(context).apply {
        setBackgroundColor(Color.rgb(9, 19, 26))
    }
    val root: View get() = rootContainer

    val title = label("PHONE ROBOT", 24f)
    val mode = label("Starting", 15f)
    val face = RobotFaceView(context)
    val preview = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FIT_CENTER
        contentDescription = "Front camera preview, processed only on this device"
    }
    val vision = label("Camera paused", 13f)
    val speech = label("Preparing offline voice", 13f)
    val privacy = label("Local camera + voice · AI off · No servos connected", 12f)
    val reply = label("Tap Listen or type a command. Say help for offline commands.", 17f)
    val transcript = label("", 14f)
    val input = EditText(context).apply {
        hint = "Type a command or question"
        contentDescription = "Command or question"
        setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        filters = arrayOf(android.text.InputFilter.LengthFilter(1000))
        minHeight = dp(46)
    }
    val send = button("Send")
    val listen = button("Listen")
    val stop = button("Stop")
    val track = button("Track me")
    val sleep = button("Sleep / Wake")
    val people = button("People")
    val settings = button("AI settings")
    val camera = button("Camera on / off")
    val voiceSetup = button("Install offline voice")

    init {
        mode.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        reply.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        updateOrientation(isLandscape)
    }

    private fun detach(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    fun updateOrientation(isLandscape: Boolean) {
        listOf(
            title, privacy, mode, face, reply, transcript, input,
            listen, send, stop, track, sleep, people, settings,
            speech, voiceSetup, preview, vision, camera
        ).forEach(::detach)

        rootContainer.removeAllViews()

        if (isLandscape) {
            // Horizontal Split Layout: Left is prominent Face, Right is Controls Deck
            val splitLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Color.rgb(9, 19, 26))
            }

            // Left: Dedicated Full-Height Robot Face
            val leftFacePane = FrameLayout(context).apply {
                setPadding(dp(12), dp(12), dp(8), dp(12))
                addView(face, FrameLayout.LayoutParams(-1, -1))
            }
            splitLayout.addView(leftFacePane, LinearLayout.LayoutParams(0, -1, 1.15f))

            // Right: Scrollable Controls Deck
            val rightContent = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(12), dp(16), dp(20))
            }
            rightContent.addView(title)
            rightContent.addView(mode)
            rightContent.addView(reply)
            rightContent.addView(transcript)
            rightContent.addView(input)
            rightContent.addView(row(listen, send, stop))
            rightContent.addView(row(track, sleep))
            rightContent.addView(row(people, settings))
            rightContent.addView(speech)
            rightContent.addView(voiceSetup)
            rightContent.addView(preview, LinearLayout.LayoutParams(-1, dp(130)))
            rightContent.addView(vision)
            rightContent.addView(camera)

            val rightScroll = ScrollView(context).apply {
                isFillViewport = true
                addView(rightContent)
            }
            splitLayout.addView(rightScroll, LinearLayout.LayoutParams(0, -1, 0.85f))

            rootContainer.addView(splitLayout, FrameLayout.LayoutParams(-1, -1))
        } else {
            // Portrait Stack Layout
            val verticalContent = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(12), dp(18), dp(24))
                setBackgroundColor(Color.rgb(9, 19, 26))
            }
            verticalContent.addView(title)
            verticalContent.addView(privacy)
            verticalContent.addView(mode)
            verticalContent.addView(face, LinearLayout.LayoutParams(-1, dp(230)))
            verticalContent.addView(reply)
            verticalContent.addView(transcript)
            verticalContent.addView(input)
            verticalContent.addView(row(listen, send, stop))
            verticalContent.addView(row(track, sleep))
            verticalContent.addView(row(people, settings))
            verticalContent.addView(speech)
            verticalContent.addView(voiceSetup)
            verticalContent.addView(preview, LinearLayout.LayoutParams(-1, dp(150)))
            verticalContent.addView(vision)
            verticalContent.addView(camera)

            val portraitScroll = ScrollView(context).apply {
                isFillViewport = true
                addView(verticalContent)
            }
            rootContainer.addView(portraitScroll, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float) = TextView(context).apply {
        this.text = text; textSize = size; setTextColor(Color.rgb(232, 243, 245)); setPadding(0, 6, 0, 6)
    }

    private fun button(text: String) = Button(context).apply {
        this.text = text; isAllCaps = false; minHeight = dp(46)
    }

    private fun row(vararg views: View): View {
        val r = LinearLayout(context)
        views.forEach { r.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        return r
    }
}
