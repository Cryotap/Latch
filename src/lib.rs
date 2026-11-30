//! Latch core. Password hashing, lock decisions and screen-time maths live here;
//! the Kotlin shell only hosts Android's accessibility service and UI and calls in through JNI.

pub mod auth;
pub mod guard;
pub mod sha256;
pub mod usage;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::sync::Mutex;

static GUARD: Mutex<Option<guard::Guard>> = Mutex::new(None);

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
