package com.latch.app

/** JNI bridge to the Rust core (liblatch.so). */
object Native {
    init { System.loadLibrary("latch") }

    /** Returns a salted PBKDF2 record to store; the password itself is never stored. */
    @JvmStatic external fun hashPassword(pw: String): String
    @JvmStatic external fun verifyPassword(pw: String, record: String): Boolean
    /** Milliseconds to refuse attempts after this many wrong tries in a row. */
    @JvmStatic external fun lockoutMs(failures: Int): Long

    /** Lists are newline separated package names. */
    @JvmStatic external fun configure(on: Boolean, onlyListed: Boolean, list: String, exempt: String, home: String, always: String)
    /** 0 = allow, 1 = show the lock screen. */
    @JvmStatic external fun onForeground(pkg: String): Int
    @JvmStatic external fun markUnlocked(pkg: String)
    @JvmStatic external fun resetSession()
    @JvmStatic external fun lockedCount(installed: String): Int

    /** events: lines of "pkg<TAB>R|P|S<TAB>millis". */
    @JvmStatic external fun usageTotal(events: String, dayStart: Long, now: Long, exclude: String): Long
    @JvmStatic external fun formatDuration(ms: Long): String
    @JvmStatic external fun autoLockDue(used: Long, limitMin: Int, today: Long, lastDay: Long): Boolean
}
