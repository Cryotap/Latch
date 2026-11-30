package com.latch.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** Full-screen password prompt shown on top of a locked app. */
class LockActivity : Activity() {
    companion object {
        /** The app this lock screen is currently covering, so the service never stacks a second one. */
        @Volatile var showingFor: String? = null
    }

    private lateinit var prefs: Prefs
    private lateinit var pad: LockPad
    private lateinit var icon: ImageView
    private lateinit var sub: TextView
    private var target = ""
    private var done = false
    private var resetView: View? = null
    private var focused = false
    private lateinit var content: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        // Keeps the lock screen out of recents thumbnails and screenshots.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val root = FrameLayout(this)
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0B1020.toInt(), 0xFF1B1440.toInt())
        )
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        icon = ImageView(this).apply {
            background = roundRect(this@LockActivity, Ui.CARD2, 22, Ui.HAIR)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        content.addView(icon, LinearLayout.LayoutParams(dp(84), dp(84)))
        content.addView(
            label(this, "Locked", 28f, Ui.TEXT, true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) }
        )
        sub = label(this, "", 15f, Ui.SUB).apply { gravity = Gravity.CENTER }
        content.addView(
            sub,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
                bottomMargin = dp(26)
            }
        )
        pad = LockPad(this, prefs) { unlocked() }
        pad.enableForgot { showReset() }
        content.addView(pad, LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT))
        val notNow = label(this, "Not now", 15f, Ui.SUB).apply {
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setOnClickListener { goHome() }
        }
        content.addView(
            notNow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) }
        )
        scroll.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        // The scroll area itself shrinks above the keyboard / bars, so tall forms can always be scrolled into view.
        root.watchInsets { l, t, r, bt -> scroll.setPadding(l, t, r, bt) }
        content.enter(0)
        load(intent)
    }

    private fun load(i: Intent?) {
        target = i?.getStringExtra("pkg") ?: ""
        showingFor = target
        var name = "this app"
        try {
            val pm = packageManager
            name = pm.getApplicationLabel(pm.getApplicationInfo(target, 0)).toString()
            icon.clearColorFilter()
            icon.setImageDrawable(pm.getApplicationIcon(target))
        } catch (e: Exception) {
            icon.setImageResource(R.drawable.ic_lock)
            icon.setColorFilter(Ui.ACCENT)
        }
        sub.text = "Enter your password to open $name"
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        // Same app asking again (duplicate window events): keep the current screen.
        if (i.getStringExtra("pkg") == target) return
        load(i)
        focused = false
    }

    override fun onResume() {
        super.onResume()
        if (!focused) {
            focused = true
            pad.focusInput()
        }
    }

    /** Swap the password box for the recovery-code form (and back). */
    private fun showReset() {
        val i = content.indexOfChild(pad)
        if (i < 0) return
        content.removeView(pad)
        val reset = ResetPad(this, prefs, { unlocked() }, {
            val rv = resetView
            val at = if (rv != null) content.indexOfChild(rv) else -1
            if (rv != null) content.removeView(rv)
            content.addView(pad, if (at < 0) i else at, LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT))
            pad.focusInput()
        })
        resetView = reset
        content.addView(reset, i, LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT))
        reset.focusInput()
    }

    private fun unlocked() {
        if (done) return
        done = true
        Native.markUnlocked(target)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun goHome() {
        done = true
        val h = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(h)
        finish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        goHome()
    }

    override fun onStop() {
        super.onStop()
        // Leaving the lock screen any other way (Home, recents) ends it.
        if (!isChangingConfigurations && !done) finish()
    }

    override fun onDestroy() {
        if (showingFor == target) showingFor = null
        super.onDestroy()
    }
}
