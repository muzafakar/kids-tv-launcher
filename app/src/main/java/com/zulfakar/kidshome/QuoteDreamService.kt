package com.zulfakar.kidshome

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlin.random.Random

/**
 * Screensaver: one quote at a time, full screen, in shuffled order, changing every
 * [Config.SCREENSAVER_QUOTE_MS]. The text drifts a little each time so nothing burns into the TV.
 */
class QuoteDreamService : DreamService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var block: LinearLayout
    private lateinit var idText: TextView
    private lateinit var enText: TextView

    private var deck = ArrayDeque<Quote>()
    private var last: Quote? = null

    private val next = object : Runnable {
        override fun run() {
            showNext()
            main.postDelayed(this, Config.SCREENSAVER_QUOTE_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        setContentView(buildView())
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        showNext(animate = false)
        main.postDelayed(next, Config.SCREENSAVER_QUOTE_MS)
    }

    override fun onDreamingStopped() {
        main.removeCallbacks(next)
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(next)
        super.onDetachedFromWindow()
    }

    /** Draws from a shuffled deck; reshuffles when empty, never repeating the quote just shown. */
    private fun nextQuote(): Quote {
        if (deck.isEmpty()) {
            val all = Quotes.load(this).shuffled()
            deck = ArrayDeque(if (all.size > 1 && all.first() == last) all.drop(1) + all.first() else all)
        }
        return deck.removeFirst().also { last = it }
    }

    private fun showNext(animate: Boolean = true) {
        val q = nextQuote()
        val dx = dp(Random.nextInt(-40, 41)).toFloat()
        val dy = dp(Random.nextInt(-24, 25)).toFloat()
        val apply = {
            idText.text = q.id
            enText.text = q.en
            block.translationX = dx
            block.translationY = dy
        }
        if (!animate) {
            apply()
            return
        }
        block.animate().alpha(0f).setDuration(450).withEndAction {
            apply()
            block.animate().alpha(1f).setDuration(650).start()
        }.start()
    }

    private fun buildView(): FrameLayout {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF1E1B3A.toInt(), 0xFF2D2357.toInt(), 0xFF153A52.toInt()),
            )
        }
        block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(120), 0, dp(120), 0)
        }
        block.addView(text("💡", 56f, Color.WHITE))
        idText = text("", 46f, Color.WHITE, bold = true).apply { setPadding(0, dp(16), 0, dp(14)) }
        enText = text("", 26f, 0xFFC9BEF2.toInt())
        block.addView(idText)
        block.addView(enText)
        root.addView(block, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        // Small clock at the bottom.
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            timeZone = null // follow the TV's time zone
            setTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        }
        root.addView(clock, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply { bottomMargin = dp(28) })
        return root
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setLineSpacing(0f, 1.1f)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
