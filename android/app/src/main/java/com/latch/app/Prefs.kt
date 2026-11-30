package com.latch.app

import android.content.Context

/** A phone this one can control. */
data class Phone(val name: String, val addr: String, val token: String)

/** Small settings store. Only a salted hash of the password is ever kept. */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("latch", Context.MODE_PRIVATE)

    var record: String
        get() = sp.getString("record", "") ?: ""
        set(v) { sp.edit().putString("record", v).apply() }
    val hasPassword: Boolean get() = record.isNotEmpty()

    /** Salted hash of the recovery code (the code itself is shown once and never stored). */
    var recovery: String
        get() = sp.getString("recovery", "") ?: ""
        set(v) { sp.edit().putString("recovery", v).apply() }
    val hasRecovery: Boolean get() = recovery.isNotEmpty()

    var recFailures: Int
        get() = sp.getInt("rec_failures", 0)
        set(v) { sp.edit().putInt("rec_failures", v).apply() }

    var recLockedUntil: Long
        get() = sp.getLong("rec_locked_until", 0L)
        set(v) { sp.edit().putLong("rec_locked_until", v).apply() }

    var lockOn: Boolean
        get() = sp.getBoolean("lock_on", false)
        set(v) { sp.edit().putBoolean("lock_on", v).apply() }

    private fun getSet(key: String): Set<String> =
        (sp.getString(key, "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()

    private fun putSet(key: String, s: Set<String>) {
        sp.edit().putString(key, s.joinToString("\n")).apply()
    }

    /** The apps that are locked while lock mode is on. Every other app stays open. */
    fun list(): Set<String> = getSet("list_lock")
    fun setList(s: Set<String>) = putSet("list_lock", s)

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

    var remoteOn: Boolean
        get() = sp.getBoolean("remote_on", false)
        set(v) { sp.edit().putBoolean("remote_on", v).apply() }

    /** Allowed devices (token hashes only), saved from the Rust core. */
    var remoteData: String
        get() = sp.getString("remote_data", "") ?: ""
        set(v) { sp.edit().putString("remote_data", v).apply() }

    fun collapsed(key: String): Boolean = sp.getBoolean("collapsed_$key", false)
    fun setCollapsed(key: String, v: Boolean) { sp.edit().putBoolean("collapsed_$key", v).apply() }

    /** Other phones this one controls (address + access token). */
    fun phones(): List<Phone> =
        (sp.getString("phones", "") ?: "").lines().mapNotNull {
            val f = it.split('\t')
            if (f.size >= 3) Phone(f[0], f[1], f[2]) else null
        }

    fun setPhones(l: List<Phone>) {
        sp.edit().putString("phones", l.joinToString("\n") { "${it.name}\t${it.addr}\t${it.token}" }).apply()
    }

    var tutorialDone: Boolean
        get() = sp.getBoolean("tutorial_done", false)
        set(v) { sp.edit().putBoolean("tutorial_done", v).apply() }
}
