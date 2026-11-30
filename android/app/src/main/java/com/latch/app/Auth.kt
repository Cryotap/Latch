package com.latch.app

import android.content.Context
import android.content.DialogInterface
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView

object Bio {
    @Suppress("DEPRECATION")
    fun available(ctx: Context): Boolean {
        return try {
            val bm = ctx.getSystemService(BiometricManager::class.java) ?: return false
            val r = if (Build.VERSION.SDK_INT >= 30) {
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            } else {
                bm.canAuthenticate()
            }
            r == BiometricManager.BIOMETRIC_SUCCESS
        } catch (e: Exception) {
            false
        }
    }

    /** Shows the system fingerprint prompt. onFail covers cancel, "use password" and errors. */
    fun prompt(ctx: Context, title: String, sub: String, onOk: () -> Unit, onFail: () -> Unit): CancellationSignal? {
        return try {
            val exec = ctx.mainExecutor
            val cs = CancellationSignal()
            val b = BiometricPrompt.Builder(ctx)
                .setTitle(title)
                .setSubtitle(sub)
                .setNegativeButton("Use password", exec, DialogInterface.OnClickListener { _, _ -> onFail() })
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            b.build().authenticate(cs, exec, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onOk()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onFail()
                }
            })
            cs
        } catch (e: Exception) {
            onFail()
            null
        }
    }
}

/** Password box + fingerprint button, with a growing delay after wrong tries. */
class LockPad(ctx: Context, private val prefs: Prefs, private val onSuccess: () -> Unit) : LinearLayout(ctx) {
    private val input = field(ctx, "Password", true)
    private val error: TextView = label(ctx, "", 13f, Ui.BAD)
    private val ui = Handler(Looper.getMainLooper())
    private var cancel: CancellationSignal? = null
    private var checking = false
    var bioActive = false
        private set
    private val bioReady = prefs.biometric && Bio.available(ctx)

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
        if (bioReady) {
            val fp = iconView(ctx, R.drawable.ic_fingerprint, Ui.ACCENT).apply {
                setPadding(ctx.dp(12), ctx.dp(12), ctx.dp(12), ctx.dp(12))
                background = roundRect(ctx, 0x225B8CFF, 16)
                isClickable = true
                setOnClickListener { startBio("Unlock", "Touch the fingerprint sensor") }
                pressFx()
            }
            row.addView(fp, LayoutParams(ctx.dp(50), ctx.dp(50)).apply { leftMargin = ctx.dp(10) })
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(10) })
    }

    fun focusInput() {
        input.requestFocus()
    }

    fun startBio(title: String, sub: String) {
        if (!bioReady || bioActive) return
        bioActive = true
        cancel = Bio.prompt(context, title, sub, {
            bioActive = false
            succeed()
        }, {
            bioActive = false
        })
        if (cancel == null) bioActive = false
    }

    fun release() {
        try {
            cancel?.cancel()
        } catch (e: Exception) { }
        bioActive = false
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
