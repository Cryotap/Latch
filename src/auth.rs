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

const CODE_ALPHABET: &[u8; 32] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

/// 20 random characters (100 bits) from an alphabet without look-alikes, shown as XXXXX-XXXXX-XXXXX-XXXXX.
pub fn new_recovery_code() -> String {
    let mut bytes = [0u8; 32];
    bytes[..16].copy_from_slice(&random_salt());
    bytes[16..].copy_from_slice(&random_salt());
    let chars: Vec<char> = bytes[..20].iter().map(|b| CODE_ALPHABET[(*b & 31) as usize] as char).collect();
    chars.chunks(5).map(|c| c.iter().collect::<String>()).collect::<Vec<_>>().join("-")
}

/// Upper-cases and drops spaces, dashes and anything not in the code alphabet.
pub fn normalize_code(s: &str) -> String {
    s.chars()
        .map(|c| c.to_ascii_uppercase())
        .filter(|c| c.is_ascii() && CODE_ALPHABET.contains(&(*c as u8)))
        .collect()
}

pub fn hash_recovery(code: &str) -> String {
    new_record(&normalize_code(code))
}

pub fn verify_recovery(code: &str, record: &str) -> bool {
    let n = normalize_code(code);
    n.len() == 20 && verify(&n, record)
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
    fn recovery_code_format() {
        let c = new_recovery_code();
        assert_eq!(c.len(), 23);
        assert_eq!(c.matches('-').count(), 3);
        assert_eq!(normalize_code(&c).len(), 20);
        assert_ne!(c, new_recovery_code());
    }

    #[test]
    fn recovery_verifies_loosely_typed_codes() {
        let c = new_recovery_code();
        let rec = hash_recovery(&c);
        assert!(verify_recovery(&c, &rec));
        assert!(verify_recovery(&c.to_lowercase().replace('-', " "), &rec));
        assert!(!verify_recovery("AAAAA-AAAAA-AAAAA-AAAAA", &rec));
        assert!(!verify_recovery("", &rec));
        assert!(!verify_recovery(&c[..10], &rec));
    }

    #[test]
    fn backoff_grows() {
        assert_eq!(lockout_ms(2), 0);
        assert!(lockout_ms(3) < lockout_ms(5));
        assert_eq!(lockout_ms(50), 300_000);
    }
}
