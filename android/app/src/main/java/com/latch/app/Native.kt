package com.latch.app

/** JNI bridge to the Rust core (liblatch.so). */
object Native {
    init { System.loadLibrary("latch") }

    /** Returns a salted PBKDF2 record to store; the password itself is never stored. */
    @JvmStatic external fun hashPassword(pw: String): String
    @JvmStatic external fun verifyPassword(pw: String, record: String): Boolean
    /** New random recovery code, shown to the person once (XXXXX-XXXXX-XXXXX-XXXXX). */
    @JvmStatic external fun newRecoveryCode(): String
    @JvmStatic external fun hashRecovery(code: String): String
    @JvmStatic external fun verifyRecovery(code: String, record: String): Boolean
    /** Milliseconds to refuse attempts after this many wrong tries in a row. */
    @JvmStatic external fun lockoutMs(failures: Int): Long

    /** Lists are newline separated package names. */
    @JvmStatic external fun configure(on: Boolean, onlyListed: Boolean, list: String, exempt: String, home: String, always: String)
    /** 0 = allow, 1 = show the lock screen. */
    @JvmStatic external fun onForeground(pkg: String): Int
    @JvmStatic external fun markUnlocked(pkg: String)
    @JvmStatic external fun resetSession()
    @JvmStatic external fun lockedCount(installed: String): Int

    // LAN remote control (request in, response out; sockets live in Kotlin)
    @JvmStatic external fun remoteConfigure(enabled: Boolean, lockOn: Boolean, record: String)
    @JvmStatic external fun remoteLoad(data: String)
    @JvmStatic external fun remoteDump(): String
    @JvmStatic external fun remoteHandle(raw: String, ip: String, now: Long): String
    /** -1 nothing, 0 turn lock mode off, 1 turn it on. */
    @JvmStatic external fun remoteTakeAction(): Int
    /** "P<TAB>id<TAB>name<TAB>ip" waiting requests, "D<TAB>id<TAB>name<TAB>lastSeenMs" allowed devices. */
    @JvmStatic external fun remoteList(now: Long): String
    @JvmStatic external fun remoteApprove(id: String, now: Long): Boolean
    @JvmStatic external fun remoteDeny(id: String)
    @JvmStatic external fun remoteRevoke(id: String)

    /** events: lines of "pkg<TAB>R|P|S<TAB>millis". */
    @JvmStatic external fun usageTotal(events: String, dayStart: Long, now: Long, exclude: String): Long
    @JvmStatic external fun formatDuration(ms: Long): String
    @JvmStatic external fun autoLockDue(used: Long, limitMin: Int, today: Long, lastDay: Long): Boolean
}
