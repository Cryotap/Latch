//! Screen-time maths: folds raw foreground events into one number and formats it.

use std::collections::{HashMap, HashSet};

/// `events`: lines of "<package>\t<R|P|S>\t<millis>" in time order.
/// R = app resumed, P = app paused, S = screen went off (closes every open session).
/// Returns milliseconds of foreground time between `day_start` and `now`, overlaps counted once.
pub fn total_ms(events: &str, day_start: i64, now: i64, exclude: &str) -> i64 {
    let excluded: HashSet<&str> = exclude.split('\n').map(str::trim).filter(|s| !s.is_empty()).collect();
    let mut open: HashMap<&str, i64> = HashMap::new();
    let mut seen: HashSet<&str> = HashSet::new();
    let mut spans: Vec<(i64, i64)> = Vec::new();

    for line in events.lines() {
        let mut p = line.split('\t');
        let (pkg, kind, ts) = match (p.next(), p.next(), p.next().and_then(|t| t.parse::<i64>().ok())) {
            (Some(a), Some(b), Some(c)) => (a, b, c),
            _ => continue,
        };
        match kind {
            "R" if !excluded.contains(pkg) => {
                seen.insert(pkg);
                open.entry(pkg).or_insert(ts);
            }
            "P" if !excluded.contains(pkg) => {
                if let Some(s) = open.remove(pkg) {
                    spans.push((s, ts));
                } else if seen.insert(pkg) {
                    // Already open when the window started.
                    spans.push((day_start, ts));
                }
            }
            "S" => {
                for (_, s) in open.drain() {
                    spans.push((s, ts));
                }
            }
            _ => {}
        }
    }
    for (_, s) in open.drain() {
        spans.push((s, now));
    }

    let mut spans: Vec<(i64, i64)> = spans
        .into_iter()
        .map(|(a, b)| (a.max(day_start), b.min(now)))
        .filter(|(a, b)| b > a)
        .collect();
    spans.sort_unstable();
    let mut total = 0;
    let mut cur: Option<(i64, i64)> = None;
    for (a, b) in spans {
        cur = match cur {
            None => Some((a, b)),
            Some((s, e)) if a <= e => Some((s, e.max(b))),
            Some((s, e)) => {
                total += e - s;
                Some((a, b))
            }
        };
    }
    if let Some((s, e)) = cur {
        total += e - s;
    }
    total
}

pub fn format_duration(ms: i64) -> String {
    let mins = (ms.max(0) / 60_000) as i64;
    let (h, m) = (mins / 60, mins % 60);
    if h > 0 {
        format!("{}h {:02}m", h, m)
    } else {
        format!("{}m", m)
    }
}

/// Auto-lock fires once per day when usage reaches the limit.
pub fn autolock_due(used_ms: i64, limit_min: i32, today: i64, last_trigger_day: i64) -> bool {
    limit_min > 0 && today != last_trigger_day && used_ms >= limit_min as i64 * 60_000
}

#[cfg(test)]
mod tests {
    use super::*;

    const MIN: i64 = 60_000;

    #[test]
    fn simple_session() {
        let ev = format!("a\tR\t{}\na\tP\t{}\n", 10 * MIN, 25 * MIN);
        assert_eq!(total_ms(&ev, 0, 100 * MIN, ""), 15 * MIN);
    }

    #[test]
    fn overlap_counts_once() {
        let ev = format!("a\tR\t{}\nb\tR\t{}\na\tP\t{}\nb\tP\t{}\n", 0, 10 * MIN, 20 * MIN, 30 * MIN);
        assert_eq!(total_ms(&ev, 0, 100 * MIN, ""), 30 * MIN);
    }

    #[test]
    fn open_at_midnight_and_open_now() {
        let ev = format!("a\tP\t{}\nb\tR\t{}\n", 5 * MIN, 90 * MIN);
        assert_eq!(total_ms(&ev, 0, 100 * MIN, ""), 15 * MIN);
    }

    #[test]
    fn screen_off_closes_sessions() {
        let ev = format!("a\tR\t{}\nx\tS\t{}\n", 10 * MIN, 20 * MIN);
        assert_eq!(total_ms(&ev, 0, 500 * MIN, ""), 10 * MIN);
    }

    #[test]
    fn excluded_apps_ignored() {
        let ev = format!("home\tR\t0\nhome\tP\t{}\na\tR\t{}\na\tP\t{}\n", 50 * MIN, 60 * MIN, 70 * MIN);
        assert_eq!(total_ms(&ev, 0, 100 * MIN, "home"), 10 * MIN);
    }

    #[test]
    fn bad_lines_skipped() {
        assert_eq!(total_ms("junk\na\tR\tx\n", 0, 10, ""), 0);
    }

    #[test]
    fn formatting() {
        assert_eq!(format_duration(0), "0m");
        assert_eq!(format_duration(45 * MIN), "45m");
        assert_eq!(format_duration(125 * MIN), "2h 05m");
    }

    #[test]
    fn autolock_rules() {
        assert!(autolock_due(120 * MIN, 120, 5, 4));
        assert!(!autolock_due(119 * MIN, 120, 5, 4));
        assert!(!autolock_due(500 * MIN, 120, 5, 5));
        assert!(!autolock_due(500 * MIN, 0, 5, 4));
    }
}
