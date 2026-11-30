# Latch

Lock your apps behind a password, only while **Lock mode** is on.
Rust core + a thin Kotlin shell. No Android Studio, not a PWA, no third-party libraries in the APK.

## What it does
The burger menu switches between **Home** (lock mode, usage, auto-lock), **Apps**, **Remote** (remote control, devices, control another phone) and **Security**. A hands-on guide runs on first open (and under *How to use*): it highlights the real control for each step — create password, turn on the service, allow usage access, pick apps, turn on Lock mode — and moves on when you have done it.

- **Lock mode card** – one switch. Off: nothing is touched. On: protected apps need your password.
- **Daily usage card** – screen time today (ring), from Android usage access.
- **Auto-lock card** – optional daily limit (15 min to 12 h). When you pass it, lock mode switches on by itself (once per day).
- **Security** – change your password, create a recovery code, and see what is protected.
  - When you first set a password Latch shows a one-time **recovery code** (20 characters). On the lock screen, **Forgot password?** takes that code and lets you pick a new password (and gives you a fresh code). Only a salted hash of the code is stored, and wrong tries back off like passwords. If the code is lost the password can't be reset: Settings is locked too, so you would have to uninstall Latch from the launcher or Play Store.
- **Remote control card** – optional. Lets another phone running Latch switch this phone's lock mode on, or off with your password. Shows the address to type on the other phone.
- **Devices card** – phones asking for access appear with Allow / Deny; allowed phones can be revoked any time.
- **Control another phone card** – add a phone (it is found automatically on the Wi-Fi, or type its address), wait for it to approve you, then Lock / Unlock it from inside the app. No browser or website involved.
- Every card except the lock switch folds away from its title row (remembered between launches).
- **Apps card (bottom)** – *Lock these* lists every app with a switch; *Keep open* lists only the unlocked apps, read-only.

Only apps switched on under *Lock these* are locked; every other app stays open.
Always protected while lock mode is on: Latch itself and Settings (so it can't just be switched off).
Never locked: system UI, keyboard, launchers, phone/emergency dialer.
Turning lock mode off asks for your password.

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

## Remote control notes
- Phones with Remote control on announce themselves over mDNS (`_latch._tcp`), so the other phone can list them. Some routers block device-to-device traffic ("AP / client isolation", often on guest Wi-Fi), which stops discovery; typing the address has the same limit.
- Same network only. A phone can't be reached from the internet without a server in between; to use it away from home, put both devices on a VPN such as Tailscale and use the phone's VPN address.
- Plain HTTP on your LAN (the app allows cleartext for this): use a network you trust. Tokens are random 256-bit values; only their hashes are stored.
- Turning lock mode off remotely needs token + your password, with the same back-off as the lock screen.
- Needs the Latch accessibility service running (it keeps the server alive). `cargo test --lib` now runs 32 tests.

## Limits
- The lock screen appears just after the app opens (a brief flash is possible); Android has no earlier hook.
- Someone who can uninstall Latch or boot to safe mode can remove it; there is no device-admin uninstall block in v0.1.
- Failed attempts back off: 5 s after 3 wrong tries, up to 5 minutes.
