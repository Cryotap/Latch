package com.latch.app

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * Watches which app comes to the front (window changes only, never screen content)
 * and shows the lock screen when the Rust core says that app must be locked.
 */
class GuardService : AccessibilityService() {
    private val ui = Handler(Looper.getMainLooper())
    private var lastApp: String? = null
    private var receiver: BroadcastReceiver? = null

    private val tick = object : Runnable {
        override fun run() {
            checkAuto()
            ui.postDelayed(this, 30_000)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Guardian.sync(this)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                when (i?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        Native.resetSession()
                        ui.removeCallbacks(tick)
                    }
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        ui.removeCallbacks(tick)
                        ui.post(tick)
                        lastApp?.let { handle(it) }
                    }
                }
            }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(r, f)
        receiver = r
        ui.post(tick)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        val cls = e.className?.toString() ?: ""
        // Our own lock screen must not trigger itself.
        if (pkg == packageName && cls.endsWith("LockActivity")) return

        if (pkg in Guardian.home) lastApp = null
        else if (pkg !in Guardian.exempt) lastApp = pkg
        handle(pkg)
    }

    private fun handle(pkg: String) {
        if (Native.onForeground(pkg) == 1) showLock(pkg)
    }

    private fun showLock(pkg: String) {
        if (LockActivity.showingFor == pkg) return
        try {
            val i = Intent(this, LockActivity::class.java)
                .putExtra("pkg", pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(i)
        } catch (e: Exception) { }
    }

    private fun checkAuto() {
        Thread {
            if (Guardian.checkAutoLock(this)) {
                ui.post { lastApp?.let { handle(it) } }
            }
        }.start()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        ui.removeCallbacks(tick)
        try {
            receiver?.let { unregisterReceiver(it) }
        } catch (e: Exception) { }
        super.onDestroy()
    }
}
