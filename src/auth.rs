//! Password records and failed-attempt back-off.

use crate::sha256::{from_hex, pbkdf2_32, to_hex};

pub const ITERATIONS: u32 = 120_000;

pub fn random_salt() -> [u8; 16] {
    let mut s = [0u8; 16];
    let ok = std::fs::File::open("/dev/urandom")
        .and_then(|mut f| std::io::Read::read_exact(&mut f, &mut s))
        .is_ok();
    if !ok {
        // Last resort only: mix the clock so two records never share a salt.
        let t = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(1);
        s.copy_from_slice(&t.to_le_bytes());
    }
    s
}

/// "v1$<iterations>$<salt hex>$<hash hex>"
pub fn make_record(password: &str, salt: &[u8; 16]) -> String {
    let h = pbkdf2_32(password.as_bytes(), salt, ITERATIONS);
    format!("v1${}${}${}", ITERATIONS, to_hex(salt), to_hex(&h))
}

pub fn new_record(password: &str) -> String {
    make_record(password, &random_salt())
}

pub(crate) fn ct_eq(a: &[u8], b: &[u8]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    let mut d = 0u8;
    for (x, y) in a.iter().zip(b.iter()) {
        d |= x ^ y;
    }
    d == 0
}

pub fn verify(password: &str, record: &str) -> bool {
    let mut it = record.split('$');
    if it.next() != Some("v1") {
        return false;
    }
    let iters: u32 = match it.next().and_then(|s| s.parse().ok()) {
        Some(n) if (1..=5_000_000).contains(&n) => n,
        _ => return false,
    };
    let salt = match it.next().and_then(from_hex) {
        Some(s) => s,
        None => return false,
    };
    let want = match it.next().and_then(from_hex) {
        Some(h) => h,
        None => return false,
    };
    ct_eq(&pbkdf2_32(password.as_bytes(), &salt, iters), &want)
}

/// How long to refuse attempts after `failures` wrong tries in a row.
pub fn lockout_ms(failures: u32) -> u64 {
    match failures {
        0..=2 => 0,
        3 => 5_000,
        4 => 15_000,
        5 => 30_000,
        6 => 60_000,
        _ => 300_000,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip() {
        let rec = new_record("hunter2");
        assert!(verify("hunter2", &rec));
        assert!(!verify("hunter3", &rec));
        assert!(!verify("", &rec));
    }

    #[test]
    fn salts_differ() {
        assert_ne!(new_record("same"), new_record("same"));
    }

    #[test]
    fn garbage_records_fail() {
        assert!(!verify("x", ""));
        assert!(!verify("x", "v1$0$00$00"));
        assert!(!verify("x", "v2$1$00$00"));
        assert!(!verify("x", "v1$1$zz$00"));
    }

    #[test]
    fn backoff_grows() {
        assert_eq!(lockout_ms(2), 0);
        assert!(lockout_ms(3) < lockout_ms(5));
        assert_eq!(lockout_ms(50), 300_000);
    }
}
