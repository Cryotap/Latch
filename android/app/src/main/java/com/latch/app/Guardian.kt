package com.latch.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import android.telecom.TelecomManager
import java.util.Calendar

data class AppEntry(val pkg: String, val label: String)

/** Glue between Android state (installed apps, settings, usage stats) and the Rust core. */
object Guardian {
    /** Apps that are never locked (system UI, keyboard, dialer, emergency). */
    @Volatile var exempt: Set<String> = emptySet()
    /** Launchers: leaving to one ends an unlocked session. */
    @Volatile var home: Set<String> = emptySet()
    /** Locked whenever lock mode is on: this app and the places you could switch the lock off. */
    @Volatile var always: Set<String> = emptySet()

    private fun compute(ctx: Context) {
        val pm = ctx.packageManager
        val homeSet = HashSet<String>()
        try {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            for (r in pm.queryIntentActivities(i, 0)) homeSet.add(r.activityInfo.packageName)
        } catch (e: Exception) { }

        val ex = HashSet<String>(
            listOf(
                "android", "com.android.systemui", "com.android.permissioncontroller",
                "com.google.android.permissioncontroller", "com.android.dialer", "com.google.android.dialer",
                "com.android.server.telecom", "com.android.phone", "com.android.emergency",
                "com.samsung.android.dialer", "com.samsung.android.incallui"
            )
        )
        try {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.defaultDialerPackage?.let { ex.add(it) }
        } catch (e: Exception) { }
        try {
            val ime = Settings.Secure.getString(ctx.contentResolver, "default_input_method")
            if (!ime.isNullOrEmpty()) ex.add(ime.substringBefore('/'))
        } catch (e: Exception) { }

        home = homeSet
        exempt = ex
        always = setOf(
            ctx.packageName, "com.android.settings",
            "com.google.android.packageinstaller", "com.android.packageinstaller"
        )
    }

    /** Pushes the saved settings into the Rust core. Safe to call any time, from any thread. */
    @Volatile private var remoteLoaded = false

    @Synchronized
    fun sync(ctx: Context) {
        val p = Prefs(ctx)
        compute(ctx)
        if (!remoteLoaded) {
            Native.remoteLoad(p.remoteData)
            remoteLoaded = true
        }
        Native.remoteConfigure(p.remoteOn, p.lockOn, p.record)
        if (p.remoteOn) RemoteServer.start(ctx) else RemoteServer.stop()
        Native.configure(
            p.lockOn, true, p.list().joinToString("\n"),
            exempt.joinToString("\n"), home.joinToString("\n"), always.joinToString("\n")
        )
    }

    /** Apps the person can choose from (launchable, minus this app, system essentials and launchers). */
    fun launchableApps(ctx: Context): List<AppEntry> {
        compute(ctx)
        val pm = ctx.packageManager
        val skip = exempt + home + always
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        val out = ArrayList<AppEntry>()
        for (r in pm.queryIntentActivities(i, 0)) {
            val pkg = r.activityInfo.packageName
            if (pkg in skip || !seen.add(pkg)) continue
            out.add(AppEntry(pkg, r.loadLabel(pm).toString()))
        }
        out.sortBy { it.label.lowercase() }
        return out
    }

    fun serviceEnabled(ctx: Context): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, GuardService::class.java)
        val full = me.flattenToString()
        val short = me.flattenToShortString()
        return s.split(':').any { it.equals(full, true) || it.equals(short, true) }
    }

    fun usageAccess(ctx: Context): Boolean {
        return try {
            val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) ==
                AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            false
        }
    }

    fun dayStart(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun dayNumber(): Long {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR)
    }

    /** Foreground screen time since midnight, in milliseconds. Call off the main thread. */
    fun todayMs(ctx: Context): Long {
        if (!usageAccess(ctx)) return 0L
        if (home.isEmpty()) compute(ctx)
        return try {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val start = dayStart()
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(start, now)
            val e = UsageEvents.Event()
            val sb = StringBuilder()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val kind = when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> "R"
                    UsageEvents.Event.ACTIVITY_PAUSED -> "P"
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> "S"
                    else -> null
                }
                if (kind != null) {
                    sb.append(e.packageName ?: "").append('\t').append(kind).append('\t').append(e.timeStamp).append('\n')
                }
            }
            val exclude = (home + "com.android.systemui" + ctx.packageName).joinToString("\n")
            Native.usageTotal(sb.toString(), start, now, exclude)
        } catch (e: Exception) {
            0L
        }
    }

    /** Turns lock mode on once the daily limit is reached. Returns true when it just switched on. */
    fun checkAutoLock(ctx: Context): Boolean {
        val p = Prefs(ctx)
        if (!p.autoOn || p.lockOn || !p.hasPassword) return false
        if (!usageAccess(ctx)) return false
        val used = todayMs(ctx)
        val today = dayNumber()
        if (Native.autoLockDue(used, p.limitMin, today, p.lastAutoDay)) {
            p.lastAutoDay = today
            p.lockOn = true
            sync(ctx)
            return true
        }
        return false
    }
}
