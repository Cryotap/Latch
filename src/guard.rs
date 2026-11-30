//! Decides whether the app that just came to the foreground must be locked.

use std::collections::HashSet;

#[derive(Debug, PartialEq, Eq, Clone, Copy)]
pub enum Verdict {
    Allow,
    Lock,
}

#[derive(Default)]
pub struct Guard {
    on: bool,
    /// true: `list` holds the apps to lock. false: `list` holds the apps left open, everything else is locked.
    only_listed: bool,
    list: HashSet<String>,
    /// Never locked (system UI, keyboard, dialer / emergency).
    exempt: HashSet<String>,
    /// Launchers: seeing one means the person left the app, so the unlocked session ends.
    home: HashSet<String>,
    /// Locked whenever lock mode is on, whatever the list says (this app, Settings, installer).
    always: HashSet<String>,
    /// The one app unlocked right now.
    unlocked: Option<String>,
}

fn set_of(s: &str) -> HashSet<String> {
    s.split('\n').map(str::trim).filter(|p| !p.is_empty()).map(String::from).collect()
}

impl Guard {
    pub fn configure(&mut self, on: bool, only_listed: bool, list: &str, exempt: &str, home: &str, always: &str) {
        self.on = on;
        self.only_listed = only_listed;
        self.list = set_of(list);
        self.exempt = set_of(exempt);
        self.home = set_of(home);
        self.always = set_of(always);
        if !on {
            self.unlocked = None;
        }
    }

    pub fn on_foreground(&mut self, pkg: &str) -> Verdict {
        if !self.on {
            return Verdict::Allow;
        }
        if self.home.contains(pkg) {
            self.unlocked = None;
            return Verdict::Allow;
        }
        let must_lock = if self.always.contains(pkg) {
            true
        } else if self.exempt.contains(pkg) {
            return Verdict::Allow;
        } else if self.only_listed {
            self.list.contains(pkg)
        } else {
            !self.list.contains(pkg)
        };
        if !must_lock {
            // Moving to an open app ends any unlocked session.
            self.unlocked = None;
            return Verdict::Allow;
        }
        if self.unlocked.as_deref() == Some(pkg) {
            Verdict::Allow
        } else {
            Verdict::Lock
        }
    }

    pub fn mark_unlocked(&mut self, pkg: &str) {
        self.unlocked = Some(pkg.to_string());
    }

    pub fn reset_session(&mut self) {
        self.unlocked = None;
    }

    /// How many of `installed` (newline separated) would be locked right now.
    pub fn locked_count(&self, installed: &str) -> usize {
        installed
            .split('\n')
            .map(str::trim)
            .filter(|p| !p.is_empty())
            .filter(|p| {
                if self.always.contains(*p) {
                    true
                } else if self.exempt.contains(*p) || self.home.contains(*p) {
                    false
                } else if self.only_listed {
                    self.list.contains(*p)
                } else {
                    !self.list.contains(*p)
                }
            })
            .count()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn g(on: bool, only: bool) -> Guard {
        let mut g = Guard::default();
        g.configure(on, only, "chat\nmaps", "systemui\ndialer", "launcher", "latch\nsettings");
        g
    }

    #[test]
    fn off_allows_everything() {
        let mut g = g(false, false);
        assert_eq!(g.on_foreground("bank"), Verdict::Allow);
        assert_eq!(g.on_foreground("settings"), Verdict::Allow);
    }

    #[test]
    fn allow_list_mode_locks_the_rest() {
        let mut g = g(true, false);
        assert_eq!(g.on_foreground("chat"), Verdict::Allow);
        assert_eq!(g.on_foreground("bank"), Verdict::Lock);
        assert_eq!(g.on_foreground("dialer"), Verdict::Allow);
        assert_eq!(g.on_foreground("systemui"), Verdict::Allow);
    }

    #[test]
    fn lock_list_mode_locks_only_listed() {
        let mut g = g(true, true);
        assert_eq!(g.on_foreground("chat"), Verdict::Lock);
        assert_eq!(g.on_foreground("bank"), Verdict::Allow);
    }

    #[test]
    fn protected_apps_always_lock() {
        for only in [false, true] {
            let mut g = g(true, only);
            assert_eq!(g.on_foreground("settings"), Verdict::Lock);
            assert_eq!(g.on_foreground("latch"), Verdict::Lock);
        }
    }

    #[test]
    fn unlock_lasts_until_the_person_leaves() {
        let mut g = g(true, false);
        assert_eq!(g.on_foreground("bank"), Verdict::Lock);
        g.mark_unlocked("bank");
        assert_eq!(g.on_foreground("bank"), Verdict::Allow);
        assert_eq!(g.on_foreground("systemui"), Verdict::Allow);
        assert_eq!(g.on_foreground("bank"), Verdict::Allow);
        assert_eq!(g.on_foreground("launcher"), Verdict::Allow);
        assert_eq!(g.on_foreground("bank"), Verdict::Lock);
    }

    #[test]
    fn switching_to_open_app_relocks() {
        let mut g = g(true, false);
        g.mark_unlocked("bank");
        assert_eq!(g.on_foreground("chat"), Verdict::Allow);
        assert_eq!(g.on_foreground("bank"), Verdict::Lock);
    }

    #[test]
    fn screen_off_resets() {
        let mut g = g(true, false);
        g.mark_unlocked("bank");
        g.reset_session();
        assert_eq!(g.on_foreground("bank"), Verdict::Lock);
    }

    #[test]
    fn counts() {
        let g = g(true, false);
        assert_eq!(g.locked_count("chat\nmaps\nbank\nmail\nsystemui\nlatch\nlauncher"), 3);
        let g = self::g(true, true);
        assert_eq!(g.locked_count("chat\nmaps\nbank\nlatch"), 3);
    }
}
