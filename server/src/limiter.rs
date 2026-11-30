//! Slows down password guessing: after a few failed logins for a username, further
//! attempts are refused for a growing period. Keyed by username, not by IP, because
//! behind a reverse proxy every request comes from the proxy's address.

use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};

/// Failed attempts allowed before the lockout starts.
const FREE_ATTEMPTS: u32 = 5;
/// First lockout; doubles with every further failure.
const BASE_LOCK: Duration = Duration::from_secs(30);
const MAX_LOCK: Duration = Duration::from_secs(3600);
/// Above this many tracked names, stale entries are dropped.
const MAX_ENTRIES: usize = 10_000;

#[derive(Default)]
pub struct LoginLimiter {
    failures: Mutex<HashMap<String, (u32, Instant)>>,
}

fn lock_for(failures: u32) -> Duration {
    if failures < FREE_ATTEMPTS {
        return Duration::ZERO;
    }
    let shift = (failures - FREE_ATTEMPTS).min(16);
    BASE_LOCK.saturating_mul(1 << shift).min(MAX_LOCK)
}

impl LoginLimiter {
    /// Called before checking the password. Returns how long to wait when the name
    /// is locked; otherwise counts the attempt as failed up front, so parallel
    /// requests cannot all slip in before the first result. `success` clears it.
    pub fn begin(&self, username: &str) -> Result<(), Duration> {
        self.begin_at(username, Instant::now())
    }

    fn begin_at(&self, username: &str, now: Instant) -> Result<(), Duration> {
        let mut map = self.failures.lock().unwrap();
        if let Some(&(n, last)) = map.get(username) {
            let wait = lock_for(n);
            let passed = now.saturating_duration_since(last);
            if passed < wait {
                return Err(wait - passed);
            }
        }
        if map.len() >= MAX_ENTRIES {
            map.retain(|_, (n, last)| now.saturating_duration_since(*last) < lock_for(*n).max(MAX_LOCK));
        }
        let entry = map.entry(username.to_string()).or_insert((0, now));
        entry.0 += 1;
        entry.1 = now;
        Ok(())
    }

    pub fn success(&self, username: &str) {
        self.failures.lock().unwrap().remove(username);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn locks_after_free_attempts_and_grows() {
        let l = LoginLimiter::default();
        let t = Instant::now();
        for _ in 0..FREE_ATTEMPTS {
            assert!(l.begin_at("alice", t).is_ok());
        }
        assert_eq!(l.begin_at("alice", t), Err(BASE_LOCK));
        assert!(l.begin_at("alice", t + BASE_LOCK).is_ok());
        // One more failure doubles the wait.
        assert_eq!(l.begin_at("alice", t + BASE_LOCK), Err(BASE_LOCK * 2));
        // Other names are not affected.
        assert!(l.begin_at("bobby", t).is_ok());
    }

    #[test]
    fn success_resets_and_lock_is_capped() {
        let l = LoginLimiter::default();
        let t = Instant::now();
        for _ in 0..FREE_ATTEMPTS {
            l.begin_at("alice", t).unwrap();
        }
        l.success("alice");
        assert!(l.begin_at("alice", t).is_ok());
        assert_eq!(lock_for(100), MAX_LOCK);
    }
}
