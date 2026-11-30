package com.latch.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One step of the walkthrough. [target] is the real control to highlight; [done] says when the person has
 * actually done the step (the guide then moves on by itself). A step with no [done] has a Next button.
 */
class GuideStep(
    val title: String,
    val body: String,
    val section: Int,
    val target: (() -> View?)? = null,
    val done: (() -> Boolean)? = null,
    val onEnter: (() -> Unit)? = null,
    val primary: String = "Next"
)

/** Hands-on walkthrough drawn over the real app: pulses a ring around the control to use and waits for you to do it. */
class Guide(
    ctx: Context,
    private val steps: List<GuideStep>,
    private val goSection: (Int) -> Unit,
    private val insets: () -> IntArray,
    private val onClose: () -> Unit
) : FrameLayout(ctx) {

    private class Ring(ctx: Context, val target: () -> View?) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ctx.dpf(3f)
            color = Ui.ACCENT
        }
        private var phase = 0f
        private var anim: ValueAnimator? = null
        private val me = IntArray(2)
        private val at = IntArray(2)

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            anim?.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val t = target() ?: return
            if (!t.isShown || t.width == 0) return
            t.getLocationOnScreen(at)
            getLocationOnScreen(me)
            val pad = context.dpf(5f + 5f * phase)
            val r = RectF(
                (at[0] - me[0]).toFloat() - pad, (at[1] - me[1]).toFloat() - pad,
                (at[0] - me[0] + t.width).toFloat() + pad, (at[1] - me[1] + t.height).toFloat() + pad
            )
            paint.alpha = (255 * (1f - 0.7f * phase)).toInt()
            c.drawRoundRect(r, context.dpf(20f), context.dpf(20f), paint)
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private var index = -1
    private var manual = false
    private var lastIns = IntArray(4)
    private val ring = Ring(ctx) { steps.getOrNull(index)?.target?.invoke() }
    private val card = LinearLayout(ctx)
    private val counter = label(ctx, "", 12f, Ui.ACCENT, true)
    private val titleView = label(ctx, "", 19f, Ui.TEXT, true)
    private val bodyView = label(ctx, "", 14f, Ui.SUB).apply { setLineSpacing(ctx.dpf(2f), 1f) }
    private val primaryBtn: TextView
    private val skipBtn: TextView

    private val tick = object : Runnable {
        override fun run() {
            poll()
            ui.postDelayed(this, 400)
        }
    }

    init {
        addView(ring, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.orientation = LinearLayout.VERTICAL
        card.background = roundRect(ctx, Ui.CARD, 26, 0x33FFFFFF)
        card.setPadding(ctx.dp(20), ctx.dp(16), ctx.dp(20), ctx.dp(18))
        card.isClickable = true

        val head = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(counter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val close = label(ctx, "Close guide", 13f, Ui.SUB, true).apply {
            setPadding(ctx.dp(8), ctx.dp(6), 0, ctx.dp(6))
            isClickable = true
            setOnClickListener { onClose() }
        }
        head.addView(close)
        card.addView(head)
        card.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        card.addView(bodyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(8) })

        val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        skipBtn = pill(ctx, "Skip step", false) { go(index + 1) }
        primaryBtn = pill(ctx, "Next", true) { go(index + 1) }
        row.addView(skipBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(primaryBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(14) })

        addView(card, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        placeCard(true)
    }

    fun start() {
        go(0)
        ui.removeCallbacks(tick)
        ui.postDelayed(tick, 400)
    }

    override fun onDetachedFromWindow() {
        ui.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    private fun placeCard(bottom: Boolean) {
        val i = insets()
        lastIns = i.copyOf()
        val lp = card.layoutParams as LayoutParams
        val g = if (bottom) Gravity.BOTTOM else Gravity.TOP
        lp.gravity = g
        lp.leftMargin = context.dp(14) + i[0]
        lp.rightMargin = context.dp(14) + i[2]
        lp.bottomMargin = context.dp(14) + i[3]
        lp.topMargin = context.dp(74) + i[1]
        card.layoutParams = lp
    }

    private fun go(to: Int) {
        if (to >= steps.size) {
            onClose()
            return
        }
        index = to
        val s = steps[to]
        goSection(s.section)
        s.onEnter?.invoke()
        val already = s.done?.invoke() == true
        manual = s.done == null || already

        val last = steps.size - 1
        counter.text = if (to in 1 until last) "STEP $to OF ${last - 1}" else ""
        counter.visibility = if (counter.text.isEmpty()) View.INVISIBLE else View.VISIBLE
        titleView.text = if (already && s.done != null) "${s.title} (already done)" else s.title
        bodyView.text = s.body
        primaryBtn.text = if (manual) s.primary else "Next"
        primaryBtn.visibility = if (manual) View.VISIBLE else View.GONE
        skipBtn.visibility = if (manual) View.GONE else View.VISIBLE

        placeCard((card.layoutParams as LayoutParams).gravity == Gravity.BOTTOM)
        card.alpha = 0f
        card.translationY = context.dpf(18f)
        card.animate().alpha(1f).translationY(0f).setDuration(260).start()
        // Bring the highlighted control into view once the new section has laid out.
        ui.postDelayed({
            val t = steps.getOrNull(index)?.target?.invoke()
            if (t != null && t.isShown) t.requestRectangleOnScreen(Rect(0, 0, t.width, t.height), false)
        }, 350)
    }

    private fun poll() {
        val s = steps.getOrNull(index) ?: return
        // System bar sizes can arrive after the guide starts: keep the card clear of them.
        if (!insets().contentEquals(lastIns)) placeCard((card.layoutParams as LayoutParams).gravity == Gravity.BOTTOM)
        if (!manual && s.done?.invoke() == true) {
            go(index + 1)
            return
        }
        // Keep the card away from the control being pointed at.
        val t = s.target?.invoke()
        if (t != null && t.isShown) {
            val at = IntArray(2)
            t.getLocationOnScreen(at)
            val cy = at[1] + t.height / 2
            val h = resources.displayMetrics.heightPixels
            val wantBottom = cy < h * 0.5
            val isBottom = (card.layoutParams as LayoutParams).gravity == Gravity.BOTTOM
            if (wantBottom != isBottom) placeCard(wantBottom)
        } else if ((card.layoutParams as LayoutParams).gravity != Gravity.BOTTOM) {
            placeCard(true)
        }
    }
}
