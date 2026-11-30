//! Latch core. Password hashing, lock decisions and screen-time maths live here;
//! the Kotlin shell only hosts Android's accessibility service and UI and calls in through JNI.

pub mod auth;
pub mod guard;
pub mod remote;
pub mod sha256;
pub mod usage;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::sync::Mutex;

static GUARD: Mutex<Option<guard::Guard>> = Mutex::new(None);
static REMOTE: Mutex<Option<remote::Remote>> = Mutex::new(None);

fn with_remote<T>(f: impl FnOnce(&mut remote::Remote) -> T) -> T {
    let mut g = REMOTE.lock().unwrap_or_else(|e| e.into_inner());
    f(g.get_or_insert_with(remote::Remote::default))
}

fn with_guard<T>(f: impl FnOnce(&mut guard::Guard) -> T) -> T {
    let mut g = GUARD.lock().unwrap_or_else(|e| e.into_inner());
    f(g.get_or_insert_with(guard::Guard::default))
}

fn get(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|s| s.into()).unwrap_or_default()
}

fn ret(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

fn jb(b: bool) -> jboolean {
    if b { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_hashPassword(mut env: JNIEnv, _c: JClass, pw: JString) -> jstring {
    let pw = get(&mut env, &pw);
    ret(&mut env, &auth::new_record(&pw))
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_verifyPassword(mut env: JNIEnv, _c: JClass, pw: JString, record: JString) -> jboolean {
    let pw = get(&mut env, &pw);
    let record = get(&mut env, &record);
    jb(auth::verify(&pw, &record))
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_lockoutMs(_env: JNIEnv, _c: JClass, failures: jint) -> jlong {
    auth::lockout_ms(failures.max(0) as u32) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_configure(
    mut env: JNIEnv,
    _c: JClass,
    on: jboolean,
    only_listed: jboolean,
    list: JString,
    exempt: JString,
    home: JString,
    always: JString,
) {
    let list = get(&mut env, &list);
    let exempt = get(&mut env, &exempt);
    let home = get(&mut env, &home);
    let always = get(&mut env, &always);
    with_guard(|g| g.configure(on != JNI_FALSE, only_listed != JNI_FALSE, &list, &exempt, &home, &always));
}

/// 0 = allow, 1 = show the lock screen.
#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_onForeground(mut env: JNIEnv, _c: JClass, pkg: JString) -> jint {
    let pkg = get(&mut env, &pkg);
    match with_guard(|g| g.on_foreground(&pkg)) {
        guard::Verdict::Allow => 0,
        guard::Verdict::Lock => 1,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_markUnlocked(mut env: JNIEnv, _c: JClass, pkg: JString) {
    let pkg = get(&mut env, &pkg);
    with_guard(|g| g.mark_unlocked(&pkg));
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_resetSession(_env: JNIEnv, _c: JClass) {
    with_guard(|g| g.reset_session());
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_lockedCount(mut env: JNIEnv, _c: JClass, installed: JString) -> jint {
    let installed = get(&mut env, &installed);
    with_guard(|g| g.locked_count(&installed)) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_usageTotal(
    mut env: JNIEnv,
    _c: JClass,
    events: JString,
    day_start: jlong,
    now: jlong,
    exclude: JString,
) -> jlong {
    let events = get(&mut env, &events);
    let exclude = get(&mut env, &exclude);
    usage::total_ms(&events, day_start, now, &exclude)
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_formatDuration(mut env: JNIEnv, _c: JClass, ms: jlong) -> jstring {
    ret(&mut env, &usage::format_duration(ms))
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_autoLockDue(_env: JNIEnv, _c: JClass, used: jlong, limit_min: jint, today: jlong, last_day: jlong) -> jboolean {
    jb(usage::autolock_due(used, limit_min, today, last_day))
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteConfigure(mut env: JNIEnv, _c: JClass, enabled: jboolean, lock_on: jboolean, record: JString) {
    let record = get(&mut env, &record);
    with_remote(|r| r.set_state(enabled != JNI_FALSE, lock_on != JNI_FALSE, &record));
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteLoad(mut env: JNIEnv, _c: JClass, data: JString) {
    let data = get(&mut env, &data);
    with_remote(|r| r.load(&data));
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteDump(mut env: JNIEnv, _c: JClass) -> jstring {
    let s = with_remote(|r| r.dump());
    ret(&mut env, &s)
}

/// Takes a raw HTTP request, returns the complete HTTP response.
#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteHandle(mut env: JNIEnv, _c: JClass, raw: JString, ip: JString, now: jlong) -> jstring {
    let raw = get(&mut env, &raw);
    let ip = get(&mut env, &ip);
    let out = with_remote(|r| r.handle(&raw, &ip, now));
    ret(&mut env, &out)
}

/// -1 nothing, 0 turn lock mode off, 1 turn it on.
#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteTakeAction(_env: JNIEnv, _c: JClass) -> jint {
    with_remote(|r| r.take_action())
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteList(mut env: JNIEnv, _c: JClass, now: jlong) -> jstring {
    let s = with_remote(|r| r.list(now));
    ret(&mut env, &s)
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteApprove(mut env: JNIEnv, _c: JClass, id: JString, now: jlong) -> jboolean {
    let id = get(&mut env, &id);
    jb(with_remote(|r| r.approve(&id, now)))
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteDeny(mut env: JNIEnv, _c: JClass, id: JString) {
    let id = get(&mut env, &id);
    with_remote(|r| r.deny(&id));
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_remoteRevoke(mut env: JNIEnv, _c: JClass, id: JString) {
    let id = get(&mut env, &id);
    with_remote(|r| r.revoke(&id));
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_newRecoveryCode(mut env: JNIEnv, _c: JClass) -> jstring {
    ret(&mut env, &auth::new_recovery_code())
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_hashRecovery(mut env: JNIEnv, _c: JClass, code: JString) -> jstring {
    let code = get(&mut env, &code);
    ret(&mut env, &auth::hash_recovery(&code))
}

#[no_mangle]
pub extern "system" fn Java_com_latch_app_Native_verifyRecovery(mut env: JNIEnv, _c: JClass, code: JString, record: JString) -> jboolean {
    let code = get(&mut env, &code);
    let record = get(&mut env, &record);
    jb(auth::verify_recovery(&code, &record))
}
