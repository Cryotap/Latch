package com.latch.app

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** First-run guide, also reachable from the menu ("How to use"). */
class Tutorial(private val ctx: Context, private val onDone: () -> Unit) {
    private class Page(val icon: Int, val title: String, val body: String)

    private val pages = listOf(
        Page(
            R.drawable.ic_lock, "Welcome to Latch",
            "Latch locks the apps you choose behind your password. It only does this while Lock mode is on, so the rest of the time your phone works exactly as normal."
        ),
        Page(
            R.drawable.ic_check, "Finish setup",
            "On Home, tick off the setup steps: create your password, turn on the Latch service in Accessibility settings (it only sees which app opens, never what is on screen), and allow usage access so Latch can show your daily screen time.\n\nIf the service switch is greyed out, open Latch's App info, tap the menu and choose Allow restricted settings."
        ),
        Page(
            R.drawable.ic_apps, "Choose your apps",
            "Open Apps from the menu. Under Lock these, switch on every app you want protected. Keep open lists the apps that stay unlocked.\n\nLatch itself and Settings are always locked while Lock mode is on, so nobody can simply switch it off."
        ),
        Page(
            R.drawable.ic_clock, "Lock mode and auto-lock",
            "Use the big switch on Home to turn Lock mode on. Opening a locked app then asks for your password, and turning Lock mode off needs it too.\n\nWant a daily limit? Turn on Auto-lock and set the screen time. Lock mode switches on by itself once you pass it."
        ),
        Page(
            R.drawable.ic_wifi, "Remote control (optional)",
            "Under Remote, switch on Remote control to let another phone with Latch lock or unlock this one over the same Wi-Fi. Approve that phone under Devices.\n\nOn the other phone, open Control another phone, tap Add a phone and pick this one from the list."
        ),
        Page(
            R.drawable.ic_shield, "You're all set",
            "Create your password on Home, pick your apps, then switch on Lock mode.\n\nYou can open this guide again any time from the menu under How to use."
        )
    )

    private var index = 0
    private lateinit var content: LinearLayout
    private lateinit var iconBox: FrameLayout
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var dots: LinearLayout
    private lateinit var back: TextView
    private lateinit var next: TextView

    fun build(): View {
        val root = FrameLayout(ctx)
        root.setBackgroundColor(Ui.BG)
        root.isClickable = true

        content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val skip = label(ctx, "Skip", 15f, Ui.SUB, true).apply {
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
            isClickable = true
            setOnClickListener { onDone() }
        }
        val top = LinearLayout(ctx).apply { gravity = Gravity.END }
        top.addView(skip)

        iconBox = FrameLayout(ctx).apply { background = gradientRect(ctx, Ui.ACCENT, Ui.ACCENT2, 36) }
        title = label(ctx, "", 28f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }
        body = label(ctx, "", 16f, Ui.SUB).apply {
            gravity = Gravity.CENTER
            setLineSpacing(ctx.dpf(3f), 1f)
        }
        dots = LinearLayout(ctx).apply { gravity = Gravity.CENTER }

        val middle = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        middle.addView(iconBox, LinearLayout.LayoutParams(ctx.dp(112), ctx.dp(112)))
        middle.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(32) })
        middle.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(14) })
        val scroller = android.widget.ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        scroller.addView(middle, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))

        val buttons = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        back = pill(ctx, "Back", false) { go(index - 1) }
        next = pill(ctx, "Next", true) {
            if (index == pages.size - 1) onDone() else go(index + 1)
        }
        buttons.addView(back, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = ctx.dp(10) })
        buttons.addView(next, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        content.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(12); bottomMargin = ctx.dp(18) })
        content.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.watchInsets { l, t, r, bt -> content.setPadding(ctx.dp(26) + l, ctx.dp(8) + t, ctx.dp(26) + r, ctx.dp(24) + bt) }
        bind()
        return root
    }

    private fun go(to: Int) {
        if (to < 0 || to >= pages.size || to == index) return
        val dir = if (to > index) 1f else -1f
        index = to
        val page = content.getChildAt(1)
        page.animate().alpha(0f).translationX(-dir * ctx.dpf(36f)).setDuration(140).withEndAction {
            bind()
            page.translationX = dir * ctx.dpf(36f)
            page.animate().alpha(1f).translationX(0f).setDuration(240).start()
        }.start()
    }

    private fun bind() {
        val p = pages[index]
        iconBox.removeAllViews()
        iconBox.addView(iconView(ctx, p.icon, 0xFFFFFFFF.toInt()), FrameLayout.LayoutParams(ctx.dp(52), ctx.dp(52), Gravity.CENTER))
        title.text = p.title
        body.text = p.body
        back.visibility = if (index == 0) View.INVISIBLE else View.VISIBLE
        next.text = if (index == pages.size - 1) "Get started" else "Next"
        dots.removeAllViews()
        for (i in pages.indices) {
            val active = i == index
            val d = View(ctx).apply {
                background = if (active) gradientRect(ctx, Ui.ACCENT, Ui.ACCENT2, 4) else roundRect(ctx, 0x33FFFFFF, 4)
            }
            dots.addView(d, LinearLayout.LayoutParams(ctx.dp(if (active) 22 else 8), ctx.dp(8)).apply { leftMargin = ctx.dp(4); rightMargin = ctx.dp(4) })
        }
    }
}
