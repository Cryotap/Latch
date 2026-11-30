package com.latch.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView

/** Password box with a growing delay after wrong tries. */
class LockPad(ctx: Context, private val prefs: Prefs, private val onSuccess: () -> Unit) : LinearLayout(ctx) {
    private val input = field(ctx, "Password", true)
    private val error: TextView = label(ctx, "", 13f, Ui.BAD)
    private val ui = Handler(Looper.getMainLooper())
    private var checking = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        input.gravity = Gravity.CENTER
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setOnEditorActionListener { _, _, _ ->
            submit()
            true
        }
        addView(input, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        error.gravity = Gravity.CENTER
        addView(error, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(8) })

        val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER }
        val unlock = pill(ctx, "Unlock", true) { submit() }
        row.addView(unlock, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(10) })
    }

    fun focusInput() {
        input.requestFocus()
        input.postDelayed({
            try {
                context.getSystemService(InputMethodManager::class.java)?.showSoftInput(input, 0)
            } catch (e: Exception) { }
        }, 200)
    }

    private fun succeed() {
        prefs.failures = 0
        prefs.lockedUntil = 0L
        input.hideKeyboard()
        input.setText("")
        onSuccess()
    }

    private fun submit() {
        if (checking) return
        val wait = prefs.lockedUntil - System.currentTimeMillis()
        if (wait > 0) {
            error.text = "Too many tries. Wait ${(wait + 999) / 1000}s."
            shake()
            return
        }
        val pw = input.text.toString()
        if (pw.isEmpty()) return
        checking = true
        val record = prefs.record
        Thread {
            val ok = Native.verifyPassword(pw, record)
            ui.post {
                checking = false
                if (ok) {
                    error.text = ""
                    succeed()
                } else {
                    val n = prefs.failures + 1
                    prefs.failures = n
                    val delay = Native.lockoutMs(n)
                    if (delay > 0) prefs.lockedUntil = System.currentTimeMillis() + delay
                    error.text = if (delay > 0) "Wrong password. Wait ${delay / 1000}s." else "Wrong password."
                    input.setText("")
                    shake()
                }
            }
        }.start()
    }
}
