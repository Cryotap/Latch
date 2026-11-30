# Latch

Lock your apps behind a password or fingerprint, only while **Lock mode** is on.
Rust core + a thin Kotlin shell. No Android Studio, not a PWA, no third-party libraries in the APK.

## What it does
- **Lock mode card** – one switch. Off: nothing is touched. On: protected apps need your password or fingerprint.
- **Daily usage card** – screen time today (ring), from Android usage access.
- **Auto-lock card** – optional daily limit (15 min to 12 h). When you pass it, lock mode switches on by itself (once per day).
- **Security card** – change password, fingerprint on/off.
- **Apps card (bottom)** – choose the list. Two modes:
  - *Keep open*: everything is locked except the apps you switch on.
  - *Lock these*: only the apps you switch on are locked.
  Each mode remembers its own list.

Always protected while lock mode is on: Latch itself and Settings (so it can't just be switched off).
Never locked: system UI, keyboard, launchers, phone/emergency dialer.
Turning lock mode off asks for your password or fingerprint.

## Build without Android Studio
1. Push this folder to a GitHub repo.
2. The **Build APK** workflow runs on every push and uploads `Latch-apk` and `Latch-aab`.
3. Install the APK. For your own signing key add secrets KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
   (Without them the committed `android/latch-release.jks` is used, so builds install over each other.)

## First run
1. Create a password.
2. Settings > Accessibility > Latch > on. If greyed out (Android 13+ sideloaded apps): App info > ⋮ > *Allow restricted settings*, then try again.
3. Allow usage access (for the usage ring and auto-lock).

## Layout
- `src/` Rust core: `auth` (PBKDF2-HMAC-SHA256, back-off), `guard` (what to lock), `usage` (screen-time maths), `sha256`, `lib.rs` (JNI). `cargo test --lib` runs 23 tests.
- `android/` Kotlin shell: `MainActivity` (cards), `LockActivity` (lock screen), `GuardService` (accessibility service watching which app opens), `Guardian`, `Prefs`, `Ui`, `Auth`, `Native`.

## Limits
- The lock screen appears just after the app opens (a brief flash is possible); Android has no earlier hook.
- Someone who can uninstall Latch or boot to safe mode can remove it; there is no device-admin uninstall block in v0.1.
- Failed attempts back off: 5 s after 3 wrong tries, up to 5 min.
