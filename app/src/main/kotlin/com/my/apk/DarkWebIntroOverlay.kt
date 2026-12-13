package com.my.apk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 7-second cyber/hacking boot animation + synthesized terminal audio overlay
 * for the standalone Dark Web browser. Auto-dismisses cleanly into the 2-tab UI.
 */
class DarkWebIntroOverlay(
    context: Context,
    private val customLang: String,
    private val enableSynthAudio: Boolean = false,
    private val onFinished: () -> Unit
) : FrameLayout(context) {

    companion object {
        private const val TOTAL_DURATION_MS = 6800L
        private const val SAMPLE_RATE = 22050
    }

    private val handler = Handler(Looper.getMainLooper())
    private val startTimeMs = System.currentTimeMillis()
    @Volatile
    private var finished = false
    @Volatile
    private var audioStopRequested = false

    private val rainView: MatrixRainCanvasView
    private val tvHeadline: TextView
    private val tvStatusBadge: TextView
    private val tvTerminalLog: TextView
    private val tvPercent: TextView
    private val bootProgress: ProgressBar
    private val ringContainer: FrameLayout

    private var audioThread: Thread? = null
    private var activeAudioTrack: AudioTrack? = null

    private data class BootStep(val atMs: Long, val line: String)

    private val bootSteps = listOf(
        BootStep(100L, "> BOOTING DARK_WEB_OS v2.0 [STEALTH_KERNEL]"),
        BootStep(850L, "> ISOLATING ZERO-TRACE STEALTH SANDBOX... OK"),
        BootStep(1750L, "> RANDOMIZING CANVAS, WEBGL, AUDIO, TZ & HW ID... OK"),
        BootStep(2700L, "> INJECTING CUSTOM LOCALE: $customLang"),
        BootStep(3700L, "> LOCKING WEBRTC, SENSORS & PROXY/DNS TUNNEL... OK"),
        BootStep(4700L, "> SCRUBBING REAL PHONE SIGNATURE... 100%"),
        BootStep(5750L, "> ZERO-TRACE SESSION ACTIVE — ACCESS GRANTED")
    )

    private var shownStepCount = 0

    init {
        setBackgroundColor(Color.parseColor("#6A020508"))
        isClickable = true
        isFocusable = true

        val monoFont = try {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono)
        } catch (_: Throwable) {
            Typeface.MONOSPACE
        } ?: Typeface.MONOSPACE

        val sansFont = try {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
        } catch (_: Throwable) {
            Typeface.SANS_SERIF
        } ?: Typeface.SANS_SERIF

        // 1. Live Matrix Falling Code & Scanline Canvas
        rainView = MatrixRainCanvasView(context, monoFont).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        addView(rainView)

        // 2. Center Cyber Terminal Card
        val centerCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20f), dp(24f), dp(20f), dp(20f))
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topSpacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 0.35f)
        }
        centerCol.addView(topSpacer)

        ringContainer = FrameLayout(context).apply {
            background = makeCardDrawable("#04130B", "#22FF66", 18f, 2f)
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            layoutParams = LinearLayout.LayoutParams(dp(84f), dp(84f)).apply {
                bottomMargin = dp(14f)
            }
        }
        val ivLogo = ImageView(context).apply {
            setImageResource(R.drawable.ic_darkweb_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Dark Web Security Emblem"
            background = makeCardDrawable("#010A11", "#10B981", 12f, 1f)
            clipToOutline = true
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        ringContainer.addView(ivLogo)
        centerCol.addView(ringContainer)

        tvStatusBadge = TextView(context).apply {
            text = "[ BREACH PROTOCOL ACTIVE ]"
            textSize = 11f
            setTextColor(Color.parseColor("#22FF66"))
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#071F12", "#16A34A", 999f, 1f)
            setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10f) }
        }
        centerCol.addView(tvStatusBadge)

        tvHeadline = TextView(context).apply {
            text = "DARK WEB // ROOT"
            textSize = 23f
            setTextColor(Color.parseColor("#F8FAFC"))
            setTypeface(monoFont, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14f) }
        }
        centerCol.addView(tvHeadline)

        // Terminal Box
        val terminalBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardDrawable("#AA04090E", "#1E3A2F", 12f, 1.4f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14f) }
        }

        val termHeader = TextView(context).apply {
            text = "root@darkweb:~# ./init_secure_browser.sh"
            textSize = 11f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(monoFont, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dp(8f))
        }
        terminalBox.addView(termHeader)

        tvTerminalLog = TextView(context).apply {
            text = "> ESTABLISHING ENCRYPTED SESSION..."
            textSize = 11.5f
            lineHeight = dp(17f)
            setTextColor(Color.parseColor("#4ADE80"))
            setTypeface(monoFont, Typeface.NORMAL)
            minLines = 7
        }
        terminalBox.addView(tvTerminalLog)
        centerCol.addView(terminalBox)

        // Progress + Percent Row
        val progHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6f) }
        }
        progHeader.addView(TextView(context).apply {
            text = "DECRYPTING SHELL"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvPercent = TextView(context).apply {
            text = "0%"
            textSize = 12f
            setTextColor(Color.parseColor("#22FF66"))
            setTypeface(monoFont, Typeface.BOLD)
        }
        progHeader.addView(tvPercent)
        centerCol.addView(progHeader)

        bootProgress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(8f)
            ).apply { bottomMargin = dp(16f) }
        }
        centerCol.addView(bootProgress)

        val bottomSpacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 0.35f)
        }
        centerCol.addView(bottomSpacer)

        val btnSkip = Button(context).apply {
            text = "SKIP >>"
            contentDescription = "Skip Intro Animation"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#0B1118", "#1E293B", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            minWidth = dp(48f)
            setPadding(dp(18f), 0, dp(18f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48f)
            )
            setOnClickListener { finishIntro() }
        }
        centerCol.addView(btnSkip)

        addView(centerCol)
    }

    private val tickRunnable: Runnable = object : Runnable {
        override fun run() {
            if (finished) return
            val elapsed = System.currentTimeMillis() - startTimeMs
            val pct = ((elapsed.toFloat() / (TOTAL_DURATION_MS - 600L)) * 100f)
                .toInt()
                .coerceIn(0, 100)

            bootProgress.progress = pct
            tvPercent.text = "$pct%"

            // Reveal terminal lines progressively
            var updated = false
            while (shownStepCount < bootSteps.size && elapsed >= bootSteps[shownStepCount].atMs) {
                shownStepCount++
                updated = true
            }
            if (updated) {
                val lines = bootSteps.take(shownStepCount).joinToString("\n") { it.line }
                val cursor = if (elapsed < TOTAL_DURATION_MS - 500L) " _" else ""
                tvTerminalLog.text = lines + cursor
            }

            // Subtle glitch/pulse on title & ring
            if (elapsed >= 5750L) {
                tvStatusBadge.text = "[ ACCESS GRANTED ]"
                tvStatusBadge.setTextColor(Color.parseColor("#041E15"))
                tvStatusBadge.background = makeCardDrawable("#22FF66", "#22FF66", 999f, 0f)
                tvHeadline.text = "DARK WEB // ONLINE"
                tvHeadline.setTextColor(Color.parseColor("#22FF66"))
                ringContainer.alpha = 1f
            } else {
                val pulse = 0.72f + 0.28f * sin(elapsed * 0.012).toFloat()
                ringContainer.alpha = pulse
                val glitchPhase = (elapsed / 140L) % 9L
                tvHeadline.text = when (glitchPhase) {
                    2L -> "D4RK W3B // R00T"
                    5L -> "D@RK WEB // 0xFF"
                    else -> "DARK WEB // ROOT"
                }
            }

            if (elapsed >= TOTAL_DURATION_MS) {
                finishIntro()
            } else {
                handler.postDelayed(this, 45L)
            }
        }
    }

    init {
        if (enableSynthAudio) {
            startHackingSound()
        }
        handler.post(tickRunnable)
    }

    private fun startHackingSound() {
        audioStopRequested = false
        val t = Thread {
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(2048)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                activeAudioTrack = track
                track.play()

                val chunkSamples = 512
                val pcm = ShortArray(chunkSamples)
                var sampleIdx = 0L
                val totalSamples = (TOTAL_DURATION_MS * SAMPLE_RATE) / 1000L

                // Simple one-pole low-pass filter state to keep sound deep, dark, and warm
                var lp1 = 0.0
                var lp2 = 0.0
                var noiseSeed = 0x5A17C3

                while (!audioStopRequested && sampleIdx < totalSamples) {
                    for (i in 0 until chunkSamples) {
                        val s = sampleIdx + i
                        val sec = s.toDouble() / SAMPLE_RATE

                        if (s >= totalSamples) {
                            pcm[i] = 0
                            continue
                        }

                        // Global smooth envelope (fade-in 0.35s, fade-out 0.45s)
                        val globalEnv = when {
                            sec < 0.35 -> sec / 0.35
                            sec > 6.35 -> ((6.80 - sec) / 0.45).coerceIn(0.0, 1.0)
                            else -> 1.0
                        }

                        // 1. Deep dark cinematic sub-bass drone (E1 41.2Hz + E2 82.4Hz + dark B1 61.7Hz)
                        val breath = 0.70 + 0.30 * sin(2.0 * PI * 0.42 * sec)
                        val subBass = (sin(2.0 * PI * 41.20 * sec) * 0.36 +
                            sin(2.0 * PI * 61.74 * sec) * 0.18 +
                            sin(2.0 * PI * 82.41 * sec) * 0.22) * breath

                        // 2. Eerie dark E-minor atmospheric pad (B2 123.47Hz + D3 146.83Hz + F#3 185.0Hz)
                        val padRise = (sec / 3.8).coerceIn(0.0, 1.0)
                        val padVibrato = 1.0 + 0.0025 * sin(2.0 * PI * 1.8 * sec)
                        val darkPad = (sin(2.0 * PI * 123.47 * padVibrato * sec) * 0.14 +
                            sin(2.0 * PI * 146.83 * sec) * 0.11 +
                            sin(2.0 * PI * 185.00 * sec) * 0.08) * padRise

                        // 3. Heavy slow sonar / cyber heartbeat thump every 0.90s before lock
                        var thump = 0.0
                        if (sec < 5.75) {
                            val beatPos = sec % 0.90
                            if (beatPos < 0.28) {
                                val thumpFreq = 95.0 - (beatPos / 0.28) * 58.0
                                val thumpEnv = (1.0 - beatPos / 0.28)
                                thump = sin(2.0 * PI * thumpFreq * beatPos) * thumpEnv * thumpEnv * 0.34
                            }
                        }

                        // 4. Whisper-soft dark static / Geiger data micro-clicks (no toy beeps)
                        noiseSeed = (noiseSeed * 1103515245 + 12345) and 0x7fffffff
                        val white = ((noiseSeed and 0xFFFF) / 32768.0) - 1.0
                        val clickSlot = (sec * 1000.0) % 240.0
                        val clickEnv = if (sec < 5.65 && clickSlot < 9.0) (1.0 - clickSlot / 9.0) else 0.0
                        val darkStatic = white * (0.018 + 0.055 * clickEnv)

                        // 5. Final dark "Access Granted" low bass power-lock resolve (5.75s - 6.80s)
                        var lockChord = 0.0
                        if (sec >= 5.75) {
                            val rel = sec - 5.75
                            val lockEnv = (1.0 - (rel / 1.05)).coerceIn(0.0, 1.0)
                            lockChord = (sin(2.0 * PI * 82.41 * sec) * 0.34 +
                                sin(2.0 * PI * 123.47 * sec) * 0.22 +
                                sin(2.0 * PI * 164.81 * sec) * 0.16) * lockEnv
                        }

                        val rawMix = subBass + darkPad + thump + darkStatic + lockChord
                        // Two-stage warm low-pass filter so sound is heavy, moody, and dark
                        lp1 += 0.18 * (rawMix - lp1)
                        lp2 += 0.22 * (lp1 - lp2)

                        val clamped = (lp2 * globalEnv * 19500.0).toInt().coerceIn(-32767, 32767)
                        pcm[i] = clamped.toShort()
                    }

                    if (audioStopRequested) break
                    val written = track.write(pcm, 0, chunkSamples)
                    if (written < 0) break
                    sampleIdx += chunkSamples
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                } catch (_: Throwable) {
                }
                if (activeAudioTrack === track) {
                    activeAudioTrack = null
                }
            }
        }.apply {
            isDaemon = true
            name = "DarkWebIntroAudio"
        }
        audioThread = t
        t.start()
    }

    fun stopImmediately() {
        if (finished) return
        finished = true
        audioStopRequested = true
        handler.removeCallbacksAndMessages(null)
        rainView.stopAnimation()
        try {
            activeAudioTrack?.pause()
        } catch (_: Throwable) {
        }
        try {
            audioThread?.interrupt()
        } catch (_: Throwable) {
        }
    }

    private fun finishIntro() {
        if (finished) return
        stopImmediately()
        animate()
            .alpha(0f)
            .setDuration(240L)
            .withEndAction {
                visibility = View.GONE
                onFinished()
            }
            .start()
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeCardDrawable(
        fillHex: String,
        strokeHex: String,
        radiusDp: Float,
        strokeWidthDp: Float
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * resources.displayMetrics.density
            setColor(Color.parseColor(fillHex))
            if (strokeWidthDp > 0f) {
                setStroke(
                    (strokeWidthDp * resources.displayMetrics.density).toInt().coerceAtLeast(1),
                    Color.parseColor(strokeHex)
                )
            }
        }
    }

    private class MatrixRainCanvasView(
        context: Context,
        monoFont: Typeface
    ) : View(context) {

        private var running = true
        private val glyphs = "01ABCDEF#*$%@<>/{}[]79ZX"
        private val stepPx = (16f * resources.displayMetrics.density).coerceAtLeast(24f)

        private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#BBFFCC")
            textSize = 13f * resources.displayMetrics.density
            typeface = monoFont
        }
        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#22FF66")
            textSize = 13f * resources.displayMetrics.density
            typeface = monoFont
        }
        private val scanlinePaint = Paint().apply {
            color = Color.argb(30, 34, 255, 102)
            strokeWidth = 1.5f
        }

        private var colDrops: FloatArray = FloatArray(0)
        private var colSpeeds: FloatArray = FloatArray(0)

        fun stopAnimation() {
            running = false
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val cols = (w / stepPx).toInt().coerceAtLeast(1)
            colDrops = FloatArray(cols) { Random.nextFloat() * (h / stepPx) }
            colSpeeds = FloatArray(cols) { 0.45f + Random.nextFloat() * 0.9f }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            // Subtle horizontal CRT scanlines
            var yLine = 0f
            val lineGap = 6f * resources.displayMetrics.density
            while (yLine < h) {
                canvas.drawLine(0f, yLine, w, yLine, scanlinePaint)
                yLine += lineGap
            }

            // Matrix falling characters
            for (c in colDrops.indices) {
                val x = c * stepPx
                val dropRow = colDrops[c]
                val headY = dropRow * stepPx

                val headChar = glyphs[Random.nextInt(glyphs.length)].toString()
                headPaint.alpha = 210
                canvas.drawText(headChar, x, headY, headPaint)

                for (t in 1..8) {
                    val ty = headY - t * stepPx
                    if (ty < 0f || ty > h) continue
                    trailPaint.alpha = (160 - t * 18).coerceIn(15, 160)
                    val ch = glyphs[(c * 3 + t + dropRow.toInt()) and 15].toString()
                    canvas.drawText(ch, x, ty, trailPaint)
                }

                colDrops[c] += colSpeeds[c]
                if (colDrops[c] * stepPx > h + stepPx * 9f) {
                    colDrops[c] = -Random.nextFloat() * 6f
                }
            }

            if (running) {
                postInvalidateOnAnimation()
            }
        }
    }
}
