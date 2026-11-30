package com.latch.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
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
    private lateinit var remoteToggle: ToggleView
    private lateinit var remoteAddr: TextView
    private lateinit var remoteNote: TextView
    private lateinit var devBox: LinearLayout
    private lateinit var phonesBox: LinearLayout
    private val phoneState = HashMap<String, String>()
    private var discovery: Discovery? = null
    private lateinit var content: LinearLayout
    private lateinit var titleView: TextView
    private var sections: List<LinearLayout> = emptyList()
    private var section = 0
    private var drawer: FrameLayout? = null
    private var drawerPanel: LinearLayout? = null
    private var tutorialView: View? = null
    private val setupRows = arrayOfNulls<View>(3)
    private val sectionNames = listOf("Home", "Apps", "Remote", "Security")
    private val sectionIcons = listOf(R.drawable.ic_home, R.drawable.ic_apps, R.drawable.ic_wifi, R.drawable.ic_shield)
    @Volatile private var connecting = false
    @Volatile private var cancelConnect = false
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

    private val devTick = object : Runnable {
        override fun run() {
            renderDevices()
            refreshPhones()
            main.postDelayed(this, 3_000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        Guardian.sync(this)

        root = FrameLayout(this)
        root.setBackgroundColor(Ui.BG)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // top bar: burger + section title
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val burger = FrameLayout(this).apply {
            background = roundRect(this@MainActivity, 0x14FFFFFF, 14)
            isClickable = true
            setOnClickListener { openDrawer() }
            pressFx()
        }
        burger.addView(iconView(this, R.drawable.ic_menu, Ui.TEXT), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        bar.addView(burger, LinearLayout.LayoutParams(dp(46), dp(46)))
        titleView = label(this, "Home", 26f, Ui.TEXT, true)
        bar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(14) })
        content.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        root.watchInsets { l, t, r, bt ->
            insetL = l; insetT = t; insetR = r; insetB = bt
            content.setPadding(l, t, r, 0)
            col.setPadding(dp(18), dp(10), dp(18), dp(40) + bt)
            sheetPanel?.setPadding(dp(22) + l, dp(14), dp(22) + r, dp(26) + bt)
            drawerPanel?.setPadding(dp(18) + l, dp(22) + t, dp(18), dp(18) + bt)
        }

        // sections
        fun sec(vararg cards: View): LinearLayout {
            val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            for (c in cards) s.addView(c, lp())
            return s
        }
        sections = listOf(
            sec(buildSetupCard(), buildLockCard(), buildUsageCard(), buildAutoCard()),
            sec(buildAppsCard()),
            sec(buildRemoteCard(), buildDevicesCard(), buildPhonesCard()),
            sec(buildSecurityCard(), buildProtectedCard())
        )
        showSection(0, true)
        if (!prefs.tutorialDone) showTutorial()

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
        main.removeCallbacks(devTick)
        main.post(devTick)
        RemoteServer.onChange = { renderAll(true) }
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        main.removeCallbacks(devTick)
        RemoteServer.onChange = null
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        when {
            tutorialView != null -> closeTutorial()
            drawer != null -> closeDrawer()
            sheet != null -> hideSheet()
            section != 0 -> showSection(0, true)
            else -> super.onBackPressed()
        }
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
        setupCard.translationY = 0f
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
            setupRows[i] = row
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
        return collapsible(c, "usage")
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
        return collapsible(c, "auto")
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
        return collapsible(c, "security")
    }

    private fun renderSecurity() {
        if (!::secBox.isInitialized) return
        secBox.removeAllViews()
        val r1 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
        val t1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t1.addView(label(this, "Password", 15f, Ui.TEXT, true))
        t1.addView(label(this, if (prefs.hasPassword) "Required to open locked apps and turn Lock mode off" else "Not set yet", 12f, Ui.SUB))
        r1.addView(t1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        r1.addView(pill(this, if (prefs.hasPassword) "Change" else "Set", false) { passwordSheet() })
        secBox.addView(r1)
        if (prefs.hasPassword) {
            val r2 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
            val t2 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t2.addView(label(this, "Recovery code", 15f, Ui.TEXT, true))
            t2.addView(label(this, if (prefs.hasRecovery) "Lets you reset a forgotten password" else "Not set. Create one so you can never be locked out", 12f, if (prefs.hasRecovery) Ui.SUB else Ui.WARN))
            r2.addView(t2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
            r2.addView(pill(this, if (prefs.hasRecovery) "New code" else "Create", false) {
                authSheet("Create a recovery code") { showRecoverySheet() }
            })
            secBox.addView(r2)
        }
    }

    private fun buildProtectedCard(): View {
        val c = card()
        c.addView(titleRow(R.drawable.ic_shield, "What is protected"))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun line(head: String, text: String) {
            box.addView(label(this, head, 14f, Ui.TEXT, true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            box.addView(label(this, text, 13f, Ui.SUB))
        }
        line("Always locked in Lock mode", "Latch and Settings, so nobody can just switch the lock off.")
        line("Locked when you choose", "Every app you switch on under Apps > Lock these.")
        line("Never locked", "System UI, the keyboard, your launcher and the phone / emergency dialer.")
        line("Wrong passwords", "Each wrong try adds a delay, up to 5 minutes.")
        line("Forgot your password?", "Tap Forgot password on the lock screen and enter your recovery code. Without the code it can't be reset, so keep it safe.")
        c.addView(box)
        return collapsible(c, "protected")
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
        return collapsible(c, "apps")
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

    // ---------- collapsible cards ----------

    /** Moves everything under the title row into a body that the title row can fold away. */
    private fun collapsible(c: LinearLayout, key: String): LinearLayout {
        val header = c.getChildAt(0) as LinearLayout
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        while (c.childCount > 1) {
            val v = c.getChildAt(1)
            c.removeViewAt(1)
            body.addView(v)
        }
        c.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val chev = iconView(this, R.drawable.ic_chevron, Ui.SUB)
        header.addView(chev, LinearLayout.LayoutParams(dp(22), dp(22)).apply { leftMargin = dp(8) })
        applyCollapse(body, chev, prefs.collapsed(key), false)
        header.isClickable = true
        header.setOnClickListener {
            val now = !prefs.collapsed(key)
            prefs.setCollapsed(key, now)
            applyCollapse(body, chev, now, true)
        }
        return c
    }

    private fun applyCollapse(body: View, chev: View, collapsed: Boolean, animate: Boolean) {
        chev.animate().cancel()
        chev.animate().rotation(if (collapsed) 0f else 90f).setDuration(if (animate) 240L else 0L).start()
        body.animate().cancel()
        if (!animate) {
            body.alpha = 1f
            body.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
            body.visibility = if (collapsed) View.GONE else View.VISIBLE
            return
        }
        if (collapsed) {
            val from = body.height
            ValueAnimator.ofInt(from, 0).apply {
                duration = 260
                addUpdateListener {
                    body.layoutParams.height = it.animatedValue as Int
                    body.requestLayout()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) {
                        body.visibility = View.GONE
                        body.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    }
                })
                start()
            }
            body.animate().alpha(0f).setDuration(180).start()
        } else {
            val parent = body.parent as View
            val w = parent.width - parent.paddingLeft - parent.paddingRight
            body.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val to = body.measuredHeight
            body.alpha = 0f
            body.layoutParams.height = 0
            body.visibility = View.VISIBLE
            ValueAnimator.ofInt(0, to).apply {
                duration = 280
                addUpdateListener {
                    body.layoutParams.height = it.animatedValue as Int
                    body.requestLayout()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) {
                        body.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                        body.requestLayout()
                    }
                })
                start()
            }
            body.animate().alpha(1f).setDuration(260).start()
        }
    }

    // ---------- remote control card ----------

    private fun buildRemoteCard(): View {
        val c = card()
        remoteToggle = ToggleView(this)
        remoteToggle.onToggle = { want ->
            if (want && !prefs.hasPassword) {
                toast("Create a password first")
            } else {
                prefs.remoteOn = want
                Guardian.sync(this)
                renderRemote(true)
            }
        }
        c.addView(titleRow(R.drawable.ic_wifi, "Remote control", remoteToggle))
        c.addView(
            label(this, "Let another phone running Latch switch lock mode on or off over the same Wi-Fi. Turning it off also needs your password.", 13f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        )
        remoteAddr = label(this, "", 16f, Ui.ACCENT, true).apply {
            gravity = Gravity.CENTER
            background = roundRect(this@MainActivity, 0x14FFFFFF, 16)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
            setOnClickListener {
                val a = RemoteServer.address()
                if (prefs.remoteOn && a != null) {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Latch address", a))
                    toast("Address copied")
                }
            }
            pressFx()
        }
        c.addView(remoteAddr, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        remoteNote = label(this, "", 12f, Ui.SUB)
        c.addView(remoteNote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        return collapsible(c, "remote")
    }

    private fun renderRemote(animate: Boolean) {
        if (!::remoteToggle.isInitialized) return
        val on = prefs.remoteOn
        remoteToggle.set(on, animate)
        val addr = RemoteServer.address()
        remoteAddr.text = when {
            !on -> "Off"
            addr == null -> "Connect to Wi-Fi to get an address"
            else -> addr
        }
        remoteAddr.alpha = if (on) 1f else 0.5f
        remoteNote.text = if (on) "Tap the address to copy it. Works on the same Wi-Fi only, and only for phones you allow below."
        else "Off: nothing is listening on the network."
    }

    // ---------- devices card ----------

    private fun buildDevicesCard(): View {
        val c = card()
        c.addView(titleRow(R.drawable.ic_devices, "Devices"))
        devBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(devBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return collapsible(c, "devices")
    }

    private fun ago(ms: Long): String {
        if (ms <= 0L) return "Not used yet"
        val s = (System.currentTimeMillis() - ms) / 1000
        return when {
            s < 60 -> "Active just now"
            s < 3600 -> "Last seen ${s / 60} min ago"
            s < 86400 -> "Last seen ${s / 3600} h ago"
            else -> "Last seen ${s / 86400} d ago"
        }
    }

    private fun saveDevices() {
        prefs.remoteData = Native.remoteDump()
        renderDevices()
    }

    private fun renderDevices() {
        if (!::devBox.isInitialized) return
        val lines = Native.remoteList(System.currentTimeMillis()).lines().filter { it.isNotBlank() }
        devBox.removeAllViews()
        if (lines.isEmpty()) {
            devBox.addView(
                label(
                    this,
                    if (prefs.remoteOn) "No phones yet. On the other phone open Latch, go to Control another phone and tap Add a phone."
                    else "Turn on Remote control, then tap Add a phone in Latch on the other phone.",
                    13f, Ui.SUB
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            )
            return
        }
        for (l in lines) {
            val p = l.split('\t')
            if (p.size < 4) continue
            val waiting = p[0] == "P"
            val id = p[1]
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(label(this, p[2], 15f, Ui.TEXT, true))
            tx.addView(label(this, if (waiting) "Wants access  ${p[3]}" else ago(p[3].toLongOrNull() ?: 0L), 12f, if (waiting) Ui.WARN else Ui.SUB))
            row.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (waiting) {
                row.addView(pill(this, "Deny", false) {
                    Native.remoteDeny(id)
                    saveDevices()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
                row.addView(pill(this, "Allow", true) {
                    Native.remoteApprove(id, System.currentTimeMillis())
                    saveDevices()
                })
            } else {
                row.addView(pill(this, "Revoke", false) {
                    Native.remoteRevoke(id)
                    saveDevices()
                })
            }
            devBox.addView(row)
        }
    }

    // ---------- control another phone ----------

    private fun buildPhonesCard(): View {
        val c = card()
        c.addView(titleRow(R.drawable.ic_wifi, "Control another phone"))
        phonesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(phonesBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        c.addView(
            pill(this, "Add a phone", true) { addPhoneSheet() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        )
        return collapsible(c, "phones")
    }

    private fun refreshPhones() {
        val list = prefs.phones()
        if (list.isEmpty()) return
        Thread {
            val res = HashMap<String, String>()
            for (p in list) res[p.addr] = RemoteClient.status(p.addr, p.token)
            main.post {
                phoneState.clear()
                phoneState.putAll(res)
                renderPhones()
            }
        }.start()
    }

    private fun renderPhones() {
        if (!::phonesBox.isInitialized) return
        phonesBox.removeAllViews()
        val list = prefs.phones()
        if (list.isEmpty()) {
            phonesBox.addView(label(this, "No phones added. On the other phone turn on Remote control, then tap Add a phone.", 13f, Ui.SUB))
            return
        }
        for (p in list) {
            val st = phoneState[p.addr] ?: "..."
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundRect(this@MainActivity, 0x14FFFFFF, 18)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val dot = View(this).apply {
                background = roundRect(this@MainActivity, when (st) { "on" -> Ui.GOOD; "off" -> Ui.SUB; else -> Ui.BAD }, 6)
            }
            top.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(10) })
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(label(this, p.name, 15f, Ui.TEXT, true))
            val line = when (st) {
                "on" -> "Lock mode is on"
                "off" -> "Lock mode is off"
                "revoked" -> "Access was removed on that phone"
                "offline" -> "Can't reach it right now"
                else -> "Checking..."
            }
            tx.addView(label(this, "$line  ${p.addr}", 12f, Ui.SUB))
            top.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(top)
            val btns = LinearLayout(this)
            val w = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) } }
            btns.addView(pill(this, "Lock", true) { sendLock(p, true, "") }, w())
            btns.addView(pill(this, "Unlock", false) { unlockSheet(p) }, w())
            btns.addView(pill(this, "Remove", false) {
                prefs.setPhones(prefs.phones().filter { it.addr != p.addr })
                renderPhones()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(btns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            phonesBox.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }

    private fun sendLock(p: Phone, on: Boolean, password: String, onDone: ((String?) -> Unit)? = null) {
        Thread {
            val err = RemoteClient.setLock(p.addr, p.token, on, password)
            main.post {
                if (onDone != null) onDone(err)
                else if (err != null) toast(err)
                refreshPhones()
            }
        }.start()
    }

    private fun unlockSheet(p: Phone) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(this, "Unlock ${p.name}", 22f, Ui.TEXT, true))
        box.addView(
            label(this, "Enter the Latch password of that phone.", 14f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(16) }
        )
        val pw = field(this, "Password", true)
        val err = label(this, "", 13f, Ui.BAD)
        box.addView(pw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(err, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        box.addView(pill(this, "Turn lock mode off", true) {
            val text = pw.text.toString()
            if (text.isEmpty()) return@pill
            sendLock(p, false, text) { e ->
                if (e == null) hideSheet() else {
                    err.text = e
                    box.shake()
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        showSheet(box)
        pw.requestFocus()
    }

    private fun addPhoneSheet() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(this, "Add a phone", 22f, Ui.TEXT, true))
        box.addView(
            label(this, "Phones on your Wi-Fi with Remote control switched on show up below. Tap one to ask for access.", 14f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(14) }
        )
        val nearBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = label(this, "", 13f, Ui.SUB)

        fun ask(a: String, nm: String) {
            if (connecting) return
            connecting = true
            cancelConnect = false
            status.setTextColor(Ui.SUB)
            status.text = "Asking for access. Approve it in Latch on that phone."
            Thread {
                val (id, e) = RemoteClient.requestAccess(a, Build.MODEL ?: "Phone")
                var token: String? = null
                var msg = e ?: "The request timed out."
                if (id != null) {
                    val end = System.currentTimeMillis() + 120_000
                    while (System.currentTimeMillis() < end && !cancelConnect) {
                        Thread.sleep(1500)
                        val (st, tk, pe) = RemoteClient.poll(a, id)
                        if (st == "allowed" && tk != null) { token = tk; break }
                        if (pe != null) { msg = pe; break }
                        if (st == "denied" || st == "unknown") { msg = "That phone did not approve the request."; break }
                    }
                }
                val got = token
                main.post {
                    connecting = false
                    if (got != null) {
                        prefs.setPhones(prefs.phones().filter { it.addr != a } + Phone(nm, a, got))
                        hideSheet()
                        toast("Phone added")
                        renderPhones()
                        refreshPhones()
                    } else if (!cancelConnect) {
                        status.setTextColor(Ui.BAD)
                        status.text = msg
                    }
                }
            }.start()
        }

        fun renderNear(list: List<Found>) {
            nearBox.removeAllViews()
            if (list.isEmpty()) {
                nearBox.addView(label(this, "Looking for phones...", 13f, Ui.SUB))
                return
            }
            for (f in list) {
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundRect(this@MainActivity, 0x14FFFFFF, 16)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    isClickable = true
                    pressFx()
                    setOnClickListener { ask(f.addr, f.name.removePrefix("Latch ").ifEmpty { f.name }) }
                }
                val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                tx.addView(label(this, f.name, 15f, Ui.TEXT, true))
                tx.addView(label(this, f.addr, 12f, Ui.SUB))
                row.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(iconView(this, R.drawable.ic_chevron, Ui.SUB), LinearLayout.LayoutParams(dp(22), dp(22)))
                nearBox.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
            }
        }
        renderNear(emptyList())
        box.addView(nearBox)

        box.addView(
            label(this, "Not showing up? Type its address instead.", 13f, Ui.SUB),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10); bottomMargin = dp(8) }
        )
        val addr = field(this, "Address, e.g. 192.168.1.20", false).apply { textSize = 15f }
        box.addView(addr, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        box.addView(status)
        box.addView(pill(this, "Ask for access", false) {
            val a = addr.text.toString().trim()
            if (a.isEmpty()) {
                status.setTextColor(Ui.BAD)
                status.text = "Tap a phone above or enter an address."
            } else {
                ask(a, a)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        showSheet(box)
        discovery = Discovery(this) { list -> renderNear(list) }.also { it.start() }
    }

    // ---------- sections + menu ----------

    private fun showSection(i: Int, animate: Boolean) {
        section = i
        titleView.text = sectionNames[i]
        col.removeAllViews()
        val s = sections[i]
        col.addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll.scrollTo(0, 0)
        for (k in 0 until s.childCount) {
            val v = s.getChildAt(k)
            if (animate) v.enter(k) else {
                v.alpha = 1f
                v.translationY = 0f
            }
        }
    }

    private fun openDrawer() {
        if (drawer != null) return
        val w = dp(290)
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(0xB0000000.toInt())
            alpha = 0f
            isClickable = true
            setOnClickListener { closeDrawer() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SideDrawable.make(this@MainActivity)
            setPadding(dp(18) + insetL, dp(22) + insetT, dp(18), dp(18) + insetB)
            isClickable = true
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val logo = FrameLayout(this).apply { background = gradientRect(this@MainActivity, Ui.ACCENT, Ui.ACCENT2, 14) }
        logo.addView(iconView(this, R.drawable.ic_lock, 0xFFFFFFFF.toInt()), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        head.addView(logo, LinearLayout.LayoutParams(dp(42), dp(42)))
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ht.addView(label(this, "Latch", 22f, Ui.TEXT, true))
        ht.addView(label(this, "Your apps, behind a lock", 12f, Ui.SUB))
        head.addView(ht, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) })
        panel.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(22) })

        fun item(icon: Int, text: String, selected: Boolean, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                if (selected) background = gradientRect(this@MainActivity, Ui.ACCENT, Ui.ACCENT2, 16)
                isClickable = true
                setOnClickListener { onClick() }
                pressFx()
            }
            row.addView(iconView(this, icon, if (selected) 0xFFFFFFFF.toInt() else Ui.SUB), LinearLayout.LayoutParams(dp(22), dp(22)))
            row.addView(
                label(this, text, 16f, if (selected) 0xFFFFFFFF.toInt() else Ui.TEXT, true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) }
            )
            panel.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
        for (i in sectionNames.indices) {
            item(sectionIcons[i], sectionNames[i], i == section) {
                closeDrawer()
                if (i != section) showSection(i, true)
            }
        }
        panel.addView(View(this).apply { setBackgroundColor(Ui.HAIR) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(10); bottomMargin = dp(16) })
        item(R.drawable.ic_help, "How to use", false) {
            closeDrawer()
            showTutorial()
        }
        panel.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        panel.addView(label(this, "Latch v$ver", 12f, Ui.SUB))

        scrim.addView(panel, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scrim.animate().alpha(1f).setDuration(200).start()
        panel.translationX = -w.toFloat()
        panel.animate().translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.6f)).start()
        drawer = scrim
        drawerPanel = panel
    }

    private fun closeDrawer() {
        val s = drawer ?: return
        val p = drawerPanel
        drawer = null
        drawerPanel = null
        p?.animate()?.translationX(-dp(290).toFloat())?.setDuration(200)?.start()
        s.animate().alpha(0f).setDuration(200).withEndAction { root.removeView(s) }.start()
    }

    // ---------- guided walkthrough ----------

    private fun guideSteps(): List<GuideStep> = listOf(
        GuideStep(
            "Let's get Latch working", "This guide walks you through it for real. Each step highlights the control to use and moves on by itself when you've done it. You can close it any time and replay it from the menu under How to use.",
            0, primary = "Start"
        ),
        GuideStep(
            "Create your password", "Tap the glowing row, type a password twice and tap Save. You'll need it to open locked apps and to turn Lock mode off.\n\nLatch then shows a recovery code. Write it down: it is the only way to reset a forgotten password.",
            0, { setupRows[0] }, { prefs.hasPassword }
        ),
        GuideStep(
            "Turn on the Latch service", "Tap the glowing row. In Accessibility, open Latch and switch it on. Latch only sees which app opens, never what's on screen.\n\nIf the switch is greyed out: phone Settings > Apps > Latch > menu (three dots) > Allow restricted settings, then try again. Come back here afterwards.",
            0, { setupRows[1] }, { Guardian.serviceEnabled(this) }
        ),
        GuideStep(
            "Allow usage access (optional)", "Tap the glowing row, pick Latch and switch on Permit usage access. This shows your daily screen time and powers Auto-lock. Skip it if you don't need those.",
            0, { setupRows[2] }, { Guardian.usageAccess(this) }
        ),
        GuideStep(
            "Choose the apps to lock", "Switch on each app you want protected, for example your browser or messages. Apps left off stay open. The Keep open tab shows the ones that aren't locked.",
            1, { appsBox }, { prefs.list().isNotEmpty() }, { setTab(true) }
        ),
        GuideStep(
            "Turn on Lock mode", "Tap the glowing switch. Your chosen apps now ask for your password.",
            0, { lockToggle }, { prefs.lockOn }
        ),
        GuideStep(
            "You're protected", "Open one of your locked apps to see the lock screen. To turn Lock mode off, open Latch, enter your password and flip the switch.\n\nExtras: Auto-lock on Home turns Lock mode on after a daily screen-time limit. Remote in the menu lets another phone with Latch lock or unlock this one.",
            0, primary = "Finish"
        )
    )

    private fun showTutorial() {
        if (tutorialView != null) return
        val g = Guide(this, guideSteps(), { s -> if (s != section) showSection(s, true) }, { intArrayOf(insetL, insetT, insetR, insetB) }) { closeTutorial() }
        g.alpha = 0f
        root.addView(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        g.animate().alpha(1f).setDuration(250).start()
        tutorialView = g
        g.start()
    }

    private fun closeTutorial() {
        val v = tutorialView ?: return
        tutorialView = null
        prefs.tutorialDone = true
        v.animate().alpha(0f).setDuration(220).withEndAction { root.removeView(v) }.start()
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
        val sv = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        sv.addView(content)
        panel.addView(sv)
        scrim.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scrim.animate().alpha(1f).setDuration(200).start()
        panel.translationY = dpf(520f)
        panel.animate().translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator(1.6f)).start()
        sheet = scrim
        sheetPanel = panel
    }

    private fun hideSheet(animate: Boolean = true) {
        cancelConnect = true
        discovery?.stop()
        discovery = null
        val s = sheet ?: return
        sheet = null
        sheetPanel = null
        s.hideKeyboard()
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
        p.enableForgot { forgotSheet(onOk) }
        pad = p
        box.addView(p)
        showSheet(box)
        p.focusInput()
    }

    /** Forgot password: reset with the recovery code. Having the code counts as proof, so [onOk] runs afterwards. */
    private fun forgotSheet(onOk: () -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val reset = ResetPad(this, prefs, {
            hideSheet()
            renderAll(true)
            onOk()
        }, { hideSheet() })
        box.addView(reset)
        showSheet(box)
        reset.focusInput()
    }

    /** Makes a new recovery code (replacing any old one) and shows it once. */
    private fun showRecoverySheet() {
        val code = Native.newRecoveryCode()
        prefs.recovery = Native.hashRecovery(code)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(RecoveryView(this, code, "Save your recovery code") {
            hideSheet()
            renderAll(false)
        })
        showSheet(box)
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
                    if (!prefs.hasRecovery) showRecoverySheet()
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
        renderRemote(animate)
        renderDevices()
        renderPhones()
        renderCount()
    }
}

private object SideDrawable {
    fun make(ctx: android.content.Context): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(Ui.CARD)
            val r = ctx.dpf(28f)
            cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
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
