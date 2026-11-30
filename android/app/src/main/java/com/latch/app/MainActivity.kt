package com.latch.app

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private class AppRow(val app: AppEntry, val view: View, val toggle: ToggleView, val sub: TextView)

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var scroll: ScrollView
    private lateinit var col: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val iconIo = Executors.newSingleThreadExecutor()

    private var insetL = 0
    private var insetT = 0
    private var insetR = 0
    private var insetB = 0

    // cards and live views
    private lateinit var setupCard: LinearLayout
    private lateinit var lockCard: LinearLayout
    private lateinit var lockBg: FadeGradient
    private lateinit var lockToggle: ToggleView
    private lateinit var lockIcon: ImageView
    private lateinit var lockTitle: TextView
    private lateinit var lockSub: TextView
    private lateinit var ring: RingView
    private lateinit var usageTitle: TextView
    private lateinit var usageSub: TextView
    private lateinit var usageBtn: TextView
    private lateinit var autoToggle: ToggleView
    private lateinit var autoBox: LinearLayout
    private lateinit var limitText: TextView
    private lateinit var secBox: LinearLayout
    private lateinit var segOpen: TextView
    private lateinit var segLock: TextView
    private lateinit var modeHint: TextView
    private lateinit var countText: TextView
    private lateinit var appsBox: LinearLayout

    private var apps: List<AppEntry> = emptyList()
    private val rows = ArrayList<AppRow>()
    private var usedMs = 0L
    private var showLocked = true
    private var query = ""

    // bottom sheet
    private var sheet: FrameLayout? = null
    private var sheetPanel: LinearLayout? = null
    private var pad: LockPad? = null

    private val tick = object : Runnable {
        override fun run() {
            refreshUsage()
            main.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        Guardian.sync(this)

        root = FrameLayout(this)
        root.setBackgroundColor(Ui.BG)
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        root.watchInsets { l, t, r, bt ->
            insetL = l; insetT = t; insetR = r; insetB = bt
            col.setPadding(dp(18) + l, dp(20) + t, dp(18) + r, dp(40) + bt)
            sheetPanel?.setPadding(dp(22) + l, dp(14), dp(22) + r, dp(26) + bt)
        }

        var idx = 0
        buildHeader().also { col.addView(it, lp(bottom = 18)); it.enter(idx++) }
        buildSetupCard().also { col.addView(it, lp()); it.enter(idx++) }
        buildLockCard().also { col.addView(it, lp()); it.enter(idx++) }
        buildUsageCard().also { col.addView(it, lp()); it.enter(idx++) }
        buildAutoCard().also { col.addView(it, lp()); it.enter(idx++) }
        buildSecurityCard().also { col.addView(it, lp()); it.enter(idx++) }
        buildAppsCard().also { col.addView(it, lp()); it.enter(idx++) }

        io.execute {
            val list = Guardian.launchableApps(this)
            main.post {
                apps = list
                buildRows()
                renderCount()
                renderLock(false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Guardian.sync(this)
        renderAll(false)
        main.removeCallbacks(tick)
        main.post(tick)
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        pad?.release()
        super.onDestroy()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (sheet != null) hideSheet() else super.onBackPressed()
    }

    // ---------- layout helpers ----------

    private fun lp(bottom: Int = 14): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(bottom) }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = gradientRect(this@MainActivity, Ui.CARD, Ui.CARD2, 26).also { it.setStroke(dp(1), Ui.HAIR) }
        setPadding(dp(20), dp(20), dp(20), dp(20))
    }

    private fun titleRow(res: Int, title: String, right: View? = null): LinearLayout {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val chip = FrameLayout(this).apply { background = roundRect(this@MainActivity, 0x225B8CFF, 12) }
        chip.addView(iconView(this, res, Ui.ACCENT), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        row.addView(chip, LinearLayout.LayoutParams(dp(36), dp(36)))
        row.addView(
            label(this, title, 17f, Ui.TEXT, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) }
        )
        if (right != null) row.addView(right)
        return row
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------- header ----------

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val logo = FrameLayout(this).apply { background = gradientRect(this@MainActivity, Ui.ACCENT, Ui.ACCENT2, 16) }
        logo.addView(iconView(this, R.drawable.ic_lock, 0xFFFFFFFF.toInt()), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        row.addView(logo, LinearLayout.LayoutParams(dp(46), dp(46)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(label(this, "Latch", 28f, Ui.TEXT, true))
        t.addView(label(this, "Your apps, behind a lock", 14f, Ui.SUB))
        row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(14) })
        return row
    }

    // ---------- setup ----------

    private fun buildSetupCard(): View {
        setupCard = card()
        return setupCard
    }

    private fun renderSetup() {
        val steps = listOf(
            Triple("Create a password", if (prefs.hasPassword) "Password is set" else "Needed to unlock your apps", prefs.hasPassword),
            Triple("Turn on the Latch service", if (Guardian.serviceEnabled(this)) "Service is running" else "Settings > Accessibility > Latch. If it is greyed out: App info > menu > Allow restricted settings", Guardian.serviceEnabled(this)),
            Triple("Allow usage access", if (Guardian.usageAccess(this)) "Daily usage is available" else "Needed to show and limit daily usage", Guardian.usageAccess(this))
        )
        val allDone = steps.all { it.third }
        if (allDone) {
            if (setupCard.visibility != View.GONE) {
                setupCard.animate().alpha(0f).setDuration(250).withEndAction { setupCard.visibility = View.GONE }.start()
            }
            return
        }
        setupCard.animate().cancel()
        setupCard.alpha = 1f
        setupCard.visibility = View.VISIBLE
        setupCard.removeAllViews()
        setupCard.addView(label(this, "Finish setting up", 17f, Ui.TEXT, true))
        steps.forEachIndexed { i, st ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(4))
                isClickable = true
                pressFx()
                setOnClickListener {
                    when (i) {
                        0 -> passwordSheet()
                        1 -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        else -> startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                }
            }
            val badge = FrameLayout(this).apply {
                background = roundRect(this@MainActivity, if (st.third) Ui.GOOD else 0x225B8CFF, 14)
            }
            if (st.third) badge.addView(iconView(this, R.drawable.ic_check, 0xFF06241B.toInt()), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            else badge.addView(label(this, "${i + 1}", 13f, Ui.ACCENT, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
            row.addView(badge, LinearLayout.LayoutParams(dp(28), dp(28)))
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(label(this, st.first, 15f, Ui.TEXT, true))
            tx.addView(label(this, st.second, 12f, Ui.SUB))
            row.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) })
            if (!st.third) row.addView(iconView(this, R.drawable.ic_chevron, Ui.SUB), LinearLayout.LayoutParams(dp(22), dp(22)))
            setupCard.addView(row)
        }
    }

    // ---------- lock mode card ----------

    private fun buildLockCard(): View {
        lockCard = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(22))
        }
        lockBg = FadeGradient(this, Ui.CARD, Ui.CARD2, 0xFF3A62E6.toInt(), 0xFF7A4CDD.toInt(), 26)
        lockCard.background = lockBg.drawable
        val circle = FrameLayout(this).apply { background = roundRect(this@MainActivity, 0x26FFFFFF, 28) }
        lockIcon = iconView(this, R.drawable.ic_lock_open, Ui.TEXT)
        circle.addView(lockIcon, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        lockCard.addView(circle, LinearLayout.LayoutParams(dp(56), dp(56)))
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lockTitle = label(this, "Lock mode is off", 20f, Ui.TEXT, true)
        lockSub = label(this, "", 13f, 0xCCFFFFFF.toInt())
        tx.addView(lockTitle)
        tx.addView(lockSub)
        lockCard.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16); rightMargin = dp(10) })
        lockToggle = ToggleView(this)
        lockToggle.onToggle = { want -> onLockToggle(want) }
        lockCard.addView(lockToggle)
        return lockCard
    }

    private fun setupReady(): Boolean = prefs.hasPassword && Guardian.serviceEnabled(this)

    private fun onLockToggle(want: Boolean) {
        if (want) {
            if (!setupReady()) {
                toast("Finish the setup steps first")
                scroll.smoothScrollTo(0, 0)
                renderSetup()
                return
            }
            prefs.lockOn = true
            Guardian.sync(this)
            renderLock(true)
        } else {
            authSheet("Turn off lock mode") {
                prefs.lockOn = false
                Guardian.sync(this)
                Native.resetSession()
                renderLock(true)
                renderUsage(true)
            }
        }
    }

    private fun renderLock(animate: Boolean) {
        if (!::lockToggle.isInitialized) return
        val on = prefs.lockOn
        lockToggle.set(on, animate)
        lockBg.set(on, animate)
        lockIcon.setImageResource(if (on) R.drawable.ic_lock else R.drawable.ic_lock_open)
        lockTitle.text = if (on) "Lock mode is on" else "Lock mode is off"
        val n = lockedNow()
        lockSub.text = if (on) "$n ${if (n == 1) "app needs" else "apps need"} your password" else "Switch on to lock your apps"
    }

    private fun lockedNow(): Int = Native.lockedCount(apps.joinToString("\n") { it.pkg })

    // ---------- usage card ----------

    private fun buildUsageCard(): View {
        val c = card()
        c.addView(titleRow(R.drawable.ic_clock, "Daily usage"))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        ring = RingView(this)
        row.addView(ring, LinearLayout.LayoutParams(dp(150), dp(150)))
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        usageTitle = label(this, "Screen time today", 15f, Ui.TEXT, true)
        usageSub = label(this, "", 13f, Ui.SUB)
        usageBtn = pill(this, "Allow usage access", false) { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        tx.addView(usageTitle)
        tx.addView(usageSub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        tx.addView(usageBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        row.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) })
        c.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        return c
    }

    private fun refreshUsage() {
        if (!Guardian.usageAccess(this)) {
            renderUsage(true)
            return
        }
        io.execute {
            val used = Guardian.todayMs(this)
            val fired = Guardian.checkAutoLock(this)
            main.post {
                usedMs = used
                renderUsage(true)
                if (fired) {
                    renderAll(true)
                    startActivity(Intent(this, LockActivity::class.java).putExtra("pkg", packageName))
                }
            }
        }
    }

    private fun renderUsage(animate: Boolean) {
        if (!::ring.isInitialized) return
        val access = Guardian.usageAccess(this)
        usageBtn.visibility = if (access) View.GONE else View.VISIBLE
        if (!access) {
            ring.big = "--"
            ring.small = "no access"
            ring.setProgress(0f, Ui.ACCENT, Ui.ACCENT2, animate)
            ring.invalidate()
            usageSub.text = "Allow usage access to see how long you use your phone."
            return
        }
        val limitMs = prefs.limitMin * 60_000L
        ring.big = Native.formatDuration(usedMs)
        val p: Float
        if (prefs.autoOn) {
            p = usedMs.toFloat() / limitMs
            ring.small = "of ${Native.formatDuration(limitMs)}"
            usageSub.text = if (usedMs >= limitMs) "Limit reached. Lock mode switches on." else "${Native.formatDuration(limitMs - usedMs)} left before auto-lock"
        } else {
            p = usedMs.toFloat() / (8 * 3_600_000L)
            ring.small = "today"
            usageSub.text = "Resets at midnight. Set an auto-lock below to cap it."
        }
        when {
            prefs.autoOn && p >= 1f -> ring.setProgress(p, Ui.BAD, 0xFFFF8FA3.toInt(), animate)
            prefs.autoOn && p >= 0.8f -> ring.setProgress(p, Ui.WARN, 0xFFFFD08A.toInt(), animate)
            else -> ring.setProgress(p, Ui.ACCENT, Ui.ACCENT2, animate)
        }
        ring.invalidate()
    }

    // ---------- auto-lock card ----------

    private fun buildAutoCard(): View {
        val c = card()
        autoToggle = ToggleView(this)
        autoToggle.onToggle = { want ->
            if (want && !Guardian.usageAccess(this)) {
                toast("Allow usage access first")
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } else {
                prefs.autoOn = want
                if (want) prefs.lastAutoDay = 0L
                renderAuto(true)
                renderUsage(true)
                refreshUsage()
            }
        }
        c.addView(titleRow(R.drawable.ic_shield, "Auto-lock", autoToggle))
        c.addView(
            label(this, "Optional. Turn lock mode on by itself once you pass a daily screen-time limit.", 13f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        )
        autoBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundRect(this@MainActivity, 0x14FFFFFF, 18)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val minus = stepBtn("-") { stepLimit(-15) }
        val plus = stepBtn("+") { stepLimit(15) }
        limitText = label(this, "", 24f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }
        autoBox.addView(minus, LinearLayout.LayoutParams(dp(48), dp(48)))
        autoBox.addView(limitText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        autoBox.addView(plus, LinearLayout.LayoutParams(dp(48), dp(48)))
        c.addView(autoBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        return c
    }

    private fun stepBtn(t: String, onClick: () -> Unit): TextView = label(this, t, 26f, Ui.TEXT, true).apply {
        gravity = Gravity.CENTER
        background = roundRect(this@MainActivity, Ui.CARD2, 14, Ui.HAIR)
        isClickable = true
        setOnClickListener { onClick() }
        pressFx()
    }

    private fun stepLimit(delta: Int) {
        prefs.limitMin = (prefs.limitMin + delta).coerceIn(15, 720)
        renderAuto(true)
        renderUsage(true)
        refreshUsage()
    }

    private fun renderAuto(animate: Boolean) {
        if (!::autoToggle.isInitialized) return
        autoToggle.set(prefs.autoOn, animate)
        limitText.text = Native.formatDuration(prefs.limitMin * 60_000L)
        autoBox.animate().alpha(if (prefs.autoOn) 1f else 0.45f).setDuration(if (animate) 220 else 0).start()
    }

    // ---------- security card ----------

    private fun buildSecurityCard(): View {
        val c = card()
        c.addView(titleRow(R.drawable.ic_lock, "Security"))
        secBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(secBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return c
    }

    private fun renderSecurity() {
        if (!::secBox.isInitialized) return
        secBox.removeAllViews()
        // password row
        val r1 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        val t1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t1.addView(label(this, "Password", 15f, Ui.TEXT, true))
        t1.addView(label(this, if (prefs.hasPassword) "Required to unlock apps" else "Not set yet", 12f, Ui.SUB))
        r1.addView(t1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r1.addView(pill(this, if (prefs.hasPassword) "Change" else "Set", false) { passwordSheet() })
        secBox.addView(r1)
        // fingerprint row
        val bio = Bio.available(this)
        val r2 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
        val t2 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t2.addView(label(this, "Fingerprint", 15f, Ui.TEXT, true))
        t2.addView(label(this, if (bio) "Unlock with your thumbprint too" else "Add a fingerprint in system settings first", 12f, Ui.SUB))
        r2.addView(t2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val tg = ToggleView(this)
        tg.set(prefs.biometric && bio, false)
        tg.alpha = if (bio) 1f else 0.4f
        tg.onToggle = { want ->
            if (!bio) toast("No fingerprint enrolled on this phone")
            else {
                prefs.biometric = want
                tg.set(want, true)
            }
        }
        r2.addView(tg)
        secBox.addView(r2)
    }

    // ---------- apps card ----------

    private fun buildAppsCard(): View {
        val c = card()
        countText = label(this, "", 12f, Ui.SUB)
        c.addView(titleRow(R.drawable.ic_apps, "Apps", countText))

        val seg = LinearLayout(this).apply {
            background = roundRect(this@MainActivity, 0x14FFFFFF, 16)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        segOpen = segment("Keep open") { setTab(false) }
        segLock = segment("Lock these") { setTab(true) }
        seg.addView(segOpen, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        seg.addView(segLock, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(seg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })

        modeHint = label(this, "", 13f, Ui.SUB)
        c.addView(modeHint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        val search = field(this, "Search apps", false).apply { textSize = 15f }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString() ?: ""
                applyFilter()
            }
        })
        c.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        appsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(appsBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        renderMode()
        return c
    }

    private fun segment(t: String, onClick: () -> Unit): TextView = label(this, t, 14f, Ui.SUB, true).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(11), 0, dp(11))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun setTab(locked: Boolean) {
        if (showLocked == locked) return
        showLocked = locked
        renderMode()
        applyFilter()
    }

    private fun renderMode() {
        val lock = showLocked
        segOpen.background = if (!lock) gradientRect(this, Ui.ACCENT, Ui.ACCENT2, 12) else null
        segLock.background = if (lock) gradientRect(this, Ui.ACCENT, Ui.ACCENT2, 12) else null
        segOpen.setTextColor(if (!lock) 0xFFFFFFFF.toInt() else Ui.SUB)
        segLock.setTextColor(if (lock) 0xFFFFFFFF.toInt() else Ui.SUB)
        modeHint.text = if (lock) "Switch on the apps to lock. Every other app stays open."
        else "Apps that are not locked. To lock one, switch it on under Lock these."
    }

    private fun subFor(selected: Boolean): String = if (selected) "Locked" else "Open"

    private fun buildRows() {
        appsBox.removeAllViews()
        rows.clear()
        val sel = prefs.list()
        val pm = packageManager
        for (a in apps) {
            val view = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9), 0, dp(9))
                isClickable = true
            }
            val icon = ImageView(this).apply { background = roundRect(this@MainActivity, Ui.CARD2, 10) }
            view.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(label(this, a.label, 15f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            val sub = label(this, subFor(a.pkg in sel), 12f, Ui.SUB)
            tx.addView(sub)
            view.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12); rightMargin = dp(8) })
            val tg = ToggleView(this)
            tg.set(a.pkg in sel, false)
            view.addView(tg)
            val row = AppRow(a, view, tg, sub)
            val flip = { if (showLocked) toggleApp(row, !tg.checked) }
            tg.onToggle = { flip() }
            view.setOnClickListener { flip() }
            appsBox.addView(view)
            rows.add(row)
            iconIo.execute {
                val d: Drawable? = try { pm.getApplicationIcon(a.pkg) } catch (e: Exception) { null }
                if (d != null) main.post { icon.setImageDrawable(d) }
            }
        }
        if (apps.isEmpty()) appsBox.addView(label(this, "No apps found", 14f, Ui.SUB))
        applyFilter()
    }

    private fun toggleApp(row: AppRow, want: Boolean) {
        val s = prefs.list().toMutableSet()
        if (want) s.add(row.app.pkg) else s.remove(row.app.pkg)
        prefs.setList(s)
        row.toggle.set(want, true)
        row.sub.text = subFor(want)
        Guardian.sync(this)
        renderCount()
        renderLock(false)
    }

    /** Lock these: every app with a switch. Keep open: only unlocked apps, read-only (no switch). */
    private fun applyFilter() {
        val needle = query.trim().lowercase()
        val sel = prefs.list()
        for (r in rows) {
            val locked = r.app.pkg in sel
            val match = needle.isEmpty() || r.app.label.lowercase().contains(needle)
            r.view.visibility = if (match && (showLocked || !locked)) View.VISIBLE else View.GONE
            r.toggle.visibility = if (showLocked) View.VISIBLE else View.GONE
            r.view.isClickable = showLocked
        }
    }

    private fun renderCount() {
        if (!::countText.isInitialized) return
        val locked = lockedNow()
        countText.text = "$locked locked, ${apps.size - locked} open"
    }

    // ---------- bottom sheet ----------

    private fun showSheet(content: View) {
        hideSheet(false)
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(0xB0000000.toInt())
            alpha = 0f
            isClickable = true
            setOnClickListener { hideSheet() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawableTop.make(this@MainActivity)
            setPadding(dp(22) + insetL, dp(14), dp(22) + insetR, dp(26) + insetB)
            isClickable = true
        }
        val handle = View(this).apply { background = roundRect(this@MainActivity, 0x33FFFFFF, 3) }
        panel.addView(handle, LinearLayout.LayoutParams(dp(40), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(18) })
        panel.addView(content)
        scrim.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scrim.animate().alpha(1f).setDuration(200).start()
        panel.translationY = dpf(520f)
        panel.animate().translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator(1.6f)).start()
        sheet = scrim
        sheetPanel = panel
    }

    private fun hideSheet(animate: Boolean = true) {
        val s = sheet ?: return
        sheet = null
        sheetPanel = null
        s.hideKeyboard()
        pad?.release()
        pad = null
        if (animate) s.animate().alpha(0f).setDuration(180).withEndAction { root.removeView(s) }.start()
        else root.removeView(s)
    }

    private fun authSheet(title: String, onOk: () -> Unit) {
        if (!prefs.hasPassword) {
            onOk()
            return
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(this, title, 22f, Ui.TEXT, true))
        box.addView(
            label(this, "Enter your password to continue.", 14f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(18) }
        )
        val p = LockPad(this, prefs) {
            hideSheet()
            onOk()
        }
        pad = p
        box.addView(p)
        showSheet(box)
        if (prefs.biometric) p.startBio(title, "Touch the fingerprint sensor") else p.focusInput()
    }

    private fun passwordSheet() {
        val has = prefs.hasPassword
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(this, if (has) "Change password" else "Create a password", 22f, Ui.TEXT, true))
        box.addView(
            label(this, "At least 4 characters. Letters and numbers both work.", 14f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(16) }
        )
        val cur = field(this, "Current password", true)
        val n1 = field(this, "New password", true)
        val n2 = field(this, "Repeat new password", true)
        val err = label(this, "", 13f, Ui.BAD)
        val gap = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) } }
        if (has) box.addView(cur, gap())
        box.addView(n1, gap())
        box.addView(n2, gap())
        box.addView(err)
        val save = pill(this, "Save password", true) {
            val a = n1.text.toString()
            val b2 = n2.text.toString()
            val old = cur.text.toString()
            when {
                has && !Native.verifyPassword(old, prefs.record) -> { err.text = "Current password is wrong."; box.shake() }
                a.length < 4 -> err.text = "Use at least 4 characters."
                a != b2 -> { err.text = "The two passwords do not match."; box.shake() }
                else -> {
                    prefs.record = Native.hashPassword(a)
                    prefs.failures = 0
                    prefs.lockedUntil = 0L
                    hideSheet()
                    toast("Password saved")
                    renderAll(true)
                }
            }
        }
        box.addView(save, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        showSheet(box)
        (if (has) cur else n1).requestFocus()
    }

    // ---------- refresh ----------

    private fun renderAll(animate: Boolean) {
        renderSetup()
        renderLock(animate)
        renderUsage(animate)
        renderAuto(animate)
        renderSecurity()
        renderCount()
    }
}

private object GradientDrawableTop {
    fun make(ctx: android.content.Context): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(Ui.CARD)
            val r = ctx.dpf(28f)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
}
