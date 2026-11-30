//! LAN remote control. Another phone running Latch asks for access, the owner approves it in the app,
//! and approved phones can switch lock mode on (token) or off (token + password).
//! Pure request-in / response-out logic, so it is testable without any sockets.

use crate::{auth, sha256};
use std::collections::HashMap;

const MAX_WAITING: usize = 5;
const PENDING_TTL_MS: i64 = 5 * 60_000;

struct Device {
    id: String,
    name: String,
    token_hash: String,
    added: i64,
    last_seen: i64,
}

enum PState {
    Waiting,
    Allowed(String),
    Denied,
}

struct Pending {
    id: String,
    name: String,
    ip: String,
    created: i64,
    state: PState,
}

#[derive(Default)]
pub struct Remote {
    enabled: bool,
    lock_on: bool,
    record: String,
    devices: Vec<Device>,
    pending: Vec<Pending>,
    action: Option<bool>,
    fails: u32,
    locked_until: i64,
}

fn hex_id(bytes: usize) -> String {
    let s = auth::random_salt();
    sha256::to_hex(&s[..bytes.min(16)])
}

fn new_token() -> String {
    format!("{}{}", sha256::to_hex(&auth::random_salt()), sha256::to_hex(&auth::random_salt()))
}

fn token_hash(t: &str) -> String {
    sha256::to_hex(&sha256::sha256(t.as_bytes()))
}

fn clean_name(s: &str) -> String {
    let n: String = s
        .chars()
        .filter(|c| c.is_alphanumeric() || matches!(c, ' ' | '-' | '_' | '.'))
        .take(32)
        .collect();
    let n = n.trim().to_string();
    if n.is_empty() { "Unknown device".into() } else { n }
}

fn url_decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        match b[i] {
            b'+' => out.push(b' '),
            b'%' if i + 2 < b.len() => {
                match std::str::from_utf8(&b[i + 1..i + 3]).ok().and_then(|h| u8::from_str_radix(h, 16).ok()) {
                    Some(v) => {
                        out.push(v);
                        i += 2;
                    }
                    None => out.push(b'%'),
                }
            }
            c => out.push(c),
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn form(body: &str) -> HashMap<String, String> {
    body.split('&')
        .filter_map(|kv| kv.split_once('='))
        .map(|(k, v)| (url_decode(k), url_decode(v)))
        .collect()
}

fn json_str(s: &str) -> String {
    s.replace('\\', "\\\\").replace('"', "\\\"")
}

fn resp(code: u16, ctype: &str, body: &str) -> String {
    let status = match code {
        200 => "OK",
        400 => "Bad Request",
        401 => "Unauthorized",
        403 => "Forbidden",
        404 => "Not Found",
        429 => "Too Many Requests",
        503 => "Service Unavailable",
        _ => "OK",
    };
    format!(
        "HTTP/1.1 {code} {status}\r\nContent-Type: {ctype}\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{body}",
        body.len()
    )
}

fn json(code: u16, body: &str) -> String {
    resp(code, "application/json; charset=utf-8", body)
}

fn err(code: u16, msg: &str) -> String {
    json(code, &format!("{{\"error\":\"{}\"}}", json_str(msg)))
}

struct Req<'a> {
    method: &'a str,
    path: &'a str,
    query: &'a str,
    token: String,
    body: &'a str,
}

fn parse(raw: &str) -> Option<Req<'_>> {
    let (head, body) = raw.split_once("\r\n\r\n").unwrap_or((raw, ""));
    let mut lines = head.split("\r\n");
    let first = lines.next()?;
    let mut p = first.split(' ');
    let method = p.next()?;
    let target = p.next()?;
    let (path, query) = target.split_once('?').unwrap_or((target, ""));
    let mut token = String::new();
    for l in lines {
        if let Some((k, v)) = l.split_once(':') {
            if k.trim().eq_ignore_ascii_case("x-token") {
                token = v.trim().to_string();
            }
        }
    }
    Some(Req { method, path, query, token, body })
}

impl Remote {
    pub fn set_state(&mut self, enabled: bool, lock_on: bool, record: &str) {
        self.enabled = enabled;
        self.lock_on = lock_on;
        self.record = record.to_string();
    }

    fn sweep(&mut self, now: i64) {
        self.pending.retain(|p| now - p.created < PENDING_TTL_MS);
    }

    fn auth_token(&mut self, token: &str, now: i64) -> bool {
        if token.is_empty() {
            return false;
        }
        let h = token_hash(token);
        for d in self.devices.iter_mut() {
            if auth::ct_eq(d.token_hash.as_bytes(), h.as_bytes()) {
                d.last_seen = now;
                return true;
            }
        }
        false
    }

    pub fn handle(&mut self, raw: &str, ip: &str, now: i64) -> String {
        self.sweep(now);
        let req = match parse(raw) {
            Some(r) => r,
            None => return err(400, "Bad request"),
        };
        if !self.enabled {
            return resp(503, "text/plain; charset=utf-8", "Remote control is off on this phone.");
        }
        match (req.method, req.path) {
            ("GET", "/") => resp(200, "text/plain; charset=utf-8", "Latch. Open the Latch app on your other phone to control this one."),
            ("POST", "/api/request") => {
                let waiting = self.pending.iter().filter(|p| matches!(p.state, PState::Waiting)).count();
                if waiting >= MAX_WAITING {
                    return err(429, "Too many pending requests. Try again later.");
                }
                let name = clean_name(form(req.body).get("name").map(String::as_str).unwrap_or(""));
                let id = hex_id(8);
                self.pending.push(Pending { id: id.clone(), name, ip: ip.to_string(), created: now, state: PState::Waiting });
                json(200, &format!("{{\"id\":\"{id}\"}}"))
            }
            ("GET", "/api/poll") => {
                let id = form(req.query).get("id").cloned().unwrap_or_default();
                let idx = match self.pending.iter().position(|p| p.id == id) {
                    Some(i) => i,
                    None => return json(200, "{\"status\":\"unknown\"}"),
                };
                match &self.pending[idx].state {
                    PState::Waiting => json(200, "{\"status\":\"pending\"}"),
                    PState::Denied => {
                        self.pending.remove(idx);
                        json(200, "{\"status\":\"denied\"}")
                    }
                    PState::Allowed(t) => {
                        let body = format!("{{\"status\":\"allowed\",\"token\":\"{t}\"}}");
                        self.pending.remove(idx);
                        json(200, &body)
                    }
                }
            }
            ("GET", "/api/status") => {
                if !self.auth_token(&req.token, now) {
                    return err(401, "Not allowed");
                }
                json(200, &format!("{{\"lock\":{}}}", self.lock_on))
            }
            ("POST", "/api/lock") => {
                if !self.auth_token(&req.token, now) {
                    return err(401, "Not allowed");
                }
                let f = form(req.body);
                if f.get("on").map(String::as_str) == Some("1") {
                    self.lock_on = true;
                    self.action = Some(true);
                    return json(200, "{\"lock\":true}");
                }
                if now < self.locked_until {
                    return err(429, "Too many wrong passwords. Wait a moment.");
                }
                let pw = f.get("password").map(String::as_str).unwrap_or("");
                if self.record.is_empty() || !auth::verify(pw, &self.record) {
                    self.fails += 1;
                    self.locked_until = now + auth::lockout_ms(self.fails) as i64;
                    return err(403, "Wrong password");
                }
                self.fails = 0;
                self.lock_on = false;
                self.action = Some(false);
                json(200, "{\"lock\":false}")
            }
            _ => err(404, "Not found"),
        }
    }

    /// Lines: "P<TAB>id<TAB>name<TAB>ip" for requests waiting, "D<TAB>id<TAB>name<TAB>last_seen_ms" for allowed devices.
    pub fn list(&mut self, now: i64) -> String {
        self.sweep(now);
        let mut out = String::new();
        for p in self.pending.iter().filter(|p| matches!(p.state, PState::Waiting)) {
            out.push_str(&format!("P\t{}\t{}\t{}\n", p.id, p.name, p.ip));
        }
        for d in &self.devices {
            out.push_str(&format!("D\t{}\t{}\t{}\n", d.id, d.name, d.last_seen));
        }
        out
    }

    pub fn approve(&mut self, id: &str, now: i64) -> bool {
        if let Some(p) = self.pending.iter_mut().find(|p| p.id == id && matches!(p.state, PState::Waiting)) {
            let token = new_token();
            self.devices.push(Device { id: p.id.clone(), name: p.name.clone(), token_hash: token_hash(&token), added: now, last_seen: 0 });
            p.state = PState::Allowed(token);
            return true;
        }
        false
    }

    pub fn deny(&mut self, id: &str) {
        if let Some(p) = self.pending.iter_mut().find(|p| p.id == id) {
            p.state = PState::Denied;
        }
    }

    pub fn revoke(&mut self, id: &str) {
        self.devices.retain(|d| d.id != id);
    }

    /// -1 nothing, 0 turn lock mode off, 1 turn it on.
    pub fn take_action(&mut self) -> i32 {
        match self.action.take() {
            None => -1,
            Some(false) => 0,
            Some(true) => 1,
        }
    }

    pub fn dump(&self) -> String {
        self.devices
            .iter()
            .map(|d| format!("{}\t{}\t{}\t{}\t{}\n", d.id, d.name, d.token_hash, d.added, d.last_seen))
            .collect()
    }

    pub fn load(&mut self, s: &str) {
        self.devices = s
            .lines()
            .filter_map(|l| {
                let p: Vec<&str> = l.split('\t').collect();
                if p.len() < 5 {
                    return None;
                }
                Some(Device { id: p[0].into(), name: p[1].into(), token_hash: p[2].into(), added: p[3].parse().ok()?, last_seen: p[4].parse().ok()? })
            })
            .collect();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn get(path: &str, tok: &str) -> String {
        format!("GET {path} HTTP/1.1\r\nHost: x\r\nX-Token: {tok}\r\n\r\n")
    }
    fn post(path: &str, tok: &str, body: &str) -> String {
        format!("POST {path} HTTP/1.1\r\nX-Token: {tok}\r\nContent-Length: {}\r\n\r\n{body}", body.len())
    }
    fn body(r: &str) -> &str {
        r.split_once("\r\n\r\n").unwrap().1
    }
    fn field(r: &str, key: &str) -> String {
        let b = body(r);
        let k = format!("\"{key}\":\"");
        let s = b.find(&k).unwrap() + k.len();
        b[s..].split('"').next().unwrap().to_string()
    }

    fn paired() -> (Remote, String, String) {
        let mut r = Remote::default();
        r.set_state(true, false, &auth::new_record("secret"));
        let id = field(&r.handle(&post("/api/request", "", "name=My+Laptop"), "10.0.0.5", 1000), "id");
        assert!(r.list(1000).contains("P\t"));
        assert!(r.approve(&id, 2000));
        let tok = field(&r.handle(&get(&format!("/api/poll?id={id}"), ""), "10.0.0.5", 3000), "token");
        (r, id, tok)
    }

    #[test]
    fn disabled_refuses() {
        let mut r = Remote::default();
        assert!(r.handle(&get("/", ""), "1.1.1.1", 0).starts_with("HTTP/1.1 503"));
    }

    #[test]
    fn root_points_to_the_app() {
        let mut r = Remote::default();
        r.set_state(true, false, "");
        let out = r.handle(&get("/", ""), "1.1.1.1", 0);
        assert!(out.starts_with("HTTP/1.1 200") && out.contains("Latch app"));
    }

    #[test]
    fn pairing_flow() {
        let (mut r, id, tok) = paired();
        assert_eq!(tok.len(), 64);
        assert!(r.list(4000).contains("D\t") && r.list(4000).contains("My Laptop"));
        // token is delivered once
        assert!(r.handle(&get(&format!("/api/poll?id={id}"), ""), "x", 5000).contains("unknown"));
        assert!(r.handle(&get("/api/status", &tok), "x", 6000).contains("\"lock\":false"));
        assert!(r.handle(&get("/api/status", "nope"), "x", 6000).starts_with("HTTP/1.1 401"));
    }

    #[test]
    fn denied_request_gets_no_token() {
        let mut r = Remote::default();
        r.set_state(true, false, "");
        let id = field(&r.handle(&post("/api/request", "", "name=x"), "ip", 0), "id");
        r.deny(&id);
        assert!(r.handle(&get(&format!("/api/poll?id={id}"), ""), "ip", 1).contains("denied"));
        assert!(!r.list(2).contains("D\t"));
    }

    #[test]
    fn enable_needs_token_disable_needs_password() {
        let (mut r, _, tok) = paired();
        assert!(r.handle(&post("/api/lock", "", "on=1"), "x", 7000).starts_with("HTTP/1.1 401"));
        assert!(r.handle(&post("/api/lock", &tok, "on=1"), "x", 7000).contains("true"));
        assert_eq!(r.take_action(), 1);
        assert_eq!(r.take_action(), -1);
        assert!(r.handle(&post("/api/lock", &tok, "on=0&password=wrong"), "x", 8000).starts_with("HTTP/1.1 403"));
        assert_eq!(r.take_action(), -1);
        // back-off after repeated wrong tries
        for _ in 0..3 {
            r.handle(&post("/api/lock", &tok, "on=0&password=wrong"), "x", 8001);
        }
        assert!(r.handle(&post("/api/lock", &tok, "on=0&password=secret"), "x", 8002).starts_with("HTTP/1.1 429"));
        assert!(r.handle(&post("/api/lock", &tok, "on=0&password=secret"), "x", 400_000).contains("false"));
        assert_eq!(r.take_action(), 0);
    }

    #[test]
    fn password_with_symbols_decodes() {
        let mut r = Remote::default();
        r.set_state(true, true, &auth::new_record("p@ss w+rd&1"));
        let id = field(&r.handle(&post("/api/request", "", "name=a"), "ip", 0), "id");
        r.approve(&id, 1);
        let tok = field(&r.handle(&get(&format!("/api/poll?id={id}"), ""), "ip", 2), "token");
        assert!(r.handle(&post("/api/lock", &tok, "on=0&password=p%40ss+w%2Brd%261"), "ip", 3).contains("false"));
    }

    #[test]
    fn revoke_cuts_access_and_persistence_roundtrips() {
        let (mut r, id, tok) = paired();
        let saved = r.dump();
        let mut r2 = Remote::default();
        r2.set_state(true, false, "");
        r2.load(&saved);
        assert!(r2.handle(&get("/api/status", &tok), "x", 9000).contains("lock"));
        r.revoke(&id);
        assert!(r.handle(&get("/api/status", &tok), "x", 9000).starts_with("HTTP/1.1 401"));
    }

    #[test]
    fn waiting_requests_are_capped_and_expire() {
        let mut r = Remote::default();
        r.set_state(true, false, "");
        for _ in 0..5 {
            assert!(r.handle(&post("/api/request", "", "name=a"), "ip", 0).starts_with("HTTP/1.1 200"));
        }
        assert!(r.handle(&post("/api/request", "", "name=a"), "ip", 1).starts_with("HTTP/1.1 429"));
        assert_eq!(r.list(PENDING_TTL_MS + 5), "");
    }

    #[test]
    fn junk_is_rejected() {
        let mut r = Remote::default();
        r.set_state(true, false, "");
        assert!(r.handle("", "ip", 0).starts_with("HTTP/1.1 400"));
        assert!(r.handle("GET", "ip", 0).starts_with("HTTP/1.1 400"));
        assert!(r.handle(&get("/admin", ""), "ip", 0).starts_with("HTTP/1.1 404"));
    }
}
