package com.latch.app

import android.content.Context

/** Small settings store. Only a salted hash of the password is ever kept. */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("latch", Context.MODE_PRIVATE)

    var record: String
        get() = sp.getString("record", "") ?: ""
        set(v) { sp.edit().putString("record", v).apply() }
    val hasPassword: Boolean get() = record.isNotEmpty()

    var biometric: Boolean
        get() = sp.getBoolean("bio", false)
        set(v) { sp.edit().putBoolean("bio", v).apply() }

    var lockOn: Boolean
        get() = sp.getBoolean("lock_on", false)
        set(v) { sp.edit().putBoolean("lock_on", v).apply() }

    /** false: the list is the apps that stay open (everything else locks). true: the list is the apps to lock. */
    var onlyListed: Boolean
        get() = sp.getBoolean("only_listed", false)
        set(v) { sp.edit().putBoolean("only_listed", v).apply() }

    private fun getSet(key: String): Set<String> =
        (sp.getString(key, "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()

    private fun putSet(key: String, s: Set<String>) {
        sp.edit().putString(key, s.joinToString("\n")).apply()
    }

    /** Each mode keeps its own list so switching modes never silently flips what is locked. */
    fun list(): Set<String> = getSet(if (onlyListed) "list_lock" else "list_open")
    fun setList(s: Set<String>) = putSet(if (onlyListed) "list_lock" else "list_open", s)

    var autoOn: Boolean
        get() = sp.getBoolean("auto_on", false)
        set(v) { sp.edit().putBoolean("auto_on", v).apply() }

    var limitMin: Int
        get() = sp.getInt("limit_min", 120)
        set(v) { sp.edit().putInt("limit_min", v).apply() }

    var lastAutoDay: Long
        get() = sp.getLong("last_auto_day", 0L)
        set(v) { sp.edit().putLong("last_auto_day", v).apply() }

    var failures: Int
        get() = sp.getInt("failures", 0)
        set(v) { sp.edit().putInt("failures", v).apply() }

    var lockedUntil: Long
        get() = sp.getLong("locked_until", 0L)
        set(v) { sp.edit().putLong("locked_until", v).apply() }
}
