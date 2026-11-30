package com.latch.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Password box with a growing delay after wrong tries. */
class LockPad(ctx: Context, private val prefs: Prefs, private val onSuccess: () -> Unit) : LinearLayout(ctx) {
    private val input = field(ctx, "Password", true)
    private val error: TextView = label(ctx, "", 13f, Ui.BAD)
    private val ui = Handler(Looper.getMainLooper())
    private var checking = false
    private val forgot: TextView = label(ctx, "Forgot password?", 14f, Ui.ACCENT, true)

    /** Shows a "Forgot password?" link that calls [cb]. */
    fun enableForgot(cb: () -> Unit) {
        forgot.visibility = VISIBLE
        forgot.setOnClickListener { cb() }
    }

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
        forgot.gravity = Gravity.CENTER
        forgot.setPadding(ctx.dp(12), ctx.dp(14), ctx.dp(12), ctx.dp(6))
        forgot.isClickable = true
        forgot.visibility = GONE
        addView(forgot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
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

/** Shows a recovery code once, with a copy button. */
class RecoveryView(ctx: Context, code: String, heading: String, onSaved: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        addView(label(ctx, heading, 22f, Ui.TEXT, true))
        addView(
            label(ctx, "If you forget your password, this code lets you set a new one. It is shown only once.", 14f, Ui.SUB),
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(6); bottomMargin = ctx.dp(16) }
        )
        val box = label(ctx, code, 22f, Ui.TEXT, true).apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
            background = roundRect(ctx, Ui.CARD2, 16, Ui.HAIR)
            setPadding(ctx.dp(10), ctx.dp(18), ctx.dp(10), ctx.dp(18))
            setTextIsSelectable(true)
        }
        addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(
            pill(ctx, "Copy code", false) {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Latch recovery code", code))
                Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(12) }
        )
        addView(
            label(ctx, "Write it down or keep it somewhere safe that is not on this phone. Anyone with this code can reset your password.", 13f, Ui.WARN),
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(14); bottomMargin = ctx.dp(16) }
        )
        addView(pill(ctx, "I've saved it", true) { onSaved() }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}

/** Reset a forgotten password with the recovery code. Ends by showing a fresh recovery code. */
class ResetPad(private val ctx: Context, private val prefs: Prefs, private val onDone: () -> Unit, private val onBack: () -> Unit) : LinearLayout(ctx) {
    private val code = field(ctx, "Recovery code", false).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    private val n1 = field(ctx, "New password", true)
    private val n2 = field(ctx, "Repeat new password", true)
    private val error: TextView = label(ctx, "", 13f, Ui.BAD)
    private val ui = Handler(Looper.getMainLooper())
    private var busy = false

    init {
        orientation = VERTICAL
        addView(label(ctx, "Reset password", 22f, Ui.TEXT, true))
        addView(
            label(
                ctx,
                if (prefs.hasRecovery) "Enter the recovery code you saved when you made your password, then choose a new password."
                else "No recovery code was set up on this phone, so the password can't be reset from here.",
                14f, Ui.SUB
            ),
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(6); bottomMargin = ctx.dp(16) }
        )
        val gap = { LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = ctx.dp(10) } }
        addView(code, gap())
        addView(n1, gap())
        addView(n2, gap())
        addView(error)
        addView(pill(ctx, "Reset password", true) { submit() }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(10) })
        addView(
            label(ctx, "Back", 14f, Ui.SUB, true).apply {
                gravity = Gravity.CENTER
                setPadding(ctx.dp(12), ctx.dp(14), ctx.dp(12), ctx.dp(6))
                isClickable = true
                setOnClickListener { onBack() }
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
    }

    fun focusInput() {
        code.requestFocus()
    }

    private fun submit() {
        if (busy) return
        if (!prefs.hasRecovery) {
            error.text = "No recovery code is set up on this phone."
            return
        }
        val wait = prefs.recLockedUntil - System.currentTimeMillis()
        if (wait > 0) {
            error.text = "Too many tries. Wait ${(wait + 999) / 1000}s."
            shake()
            return
        }
        val a = n1.text.toString()
        val b = n2.text.toString()
        val c = code.text.toString()
        when {
            c.isBlank() -> { error.text = "Enter your recovery code."; return }
            a.length < 4 -> { error.text = "Use at least 4 characters."; return }
            a != b -> { error.text = "The two passwords do not match."; shake(); return }
        }
        busy = true
        error.text = ""
        val rec = prefs.recovery
        Thread {
            val ok = Native.verifyRecovery(c, rec)
            var newRecord = ""
            var newCode = ""
            var newRecHash = ""
            if (ok) {
                newRecord = Native.hashPassword(a)
                newCode = Native.newRecoveryCode()
                newRecHash = Native.hashRecovery(newCode)
            }
            ui.post {
                busy = false
                if (!ok) {
                    val n = prefs.recFailures + 1
                    prefs.recFailures = n
                    val delay = Native.lockoutMs(n)
                    if (delay > 0) prefs.recLockedUntil = System.currentTimeMillis() + delay
                    error.text = if (delay > 0) "Wrong recovery code. Wait ${delay / 1000}s." else "Wrong recovery code."
                    shake()
                } else {
                    prefs.record = newRecord
                    prefs.recovery = newRecHash
                    prefs.failures = 0
                    prefs.lockedUntil = 0L
                    prefs.recFailures = 0
                    prefs.recLockedUntil = 0L
                    Guardian.sync(ctx)
                    hideKeyboard()
                    removeAllViews()
                    addView(RecoveryView(ctx, newCode, "Password changed. Here is your new recovery code") { onDone() })
                }
            }
        }.start()
    }
}
