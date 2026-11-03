//! Decides when the exercises and the eye rest are shown on the desktop.
//!
//! The rest timer always runs while the user is active. A reminder that comes
//! due while a "blocking" game runs (a Focus game or an unknown fullscreen app)
//! is held back and shown only after the game has been closed for the grace
//! period, so restarting a crashed game does not bring the overlay up in between.
//! The user can also snooze a reminder for a fixed time or until the game closes.
//! This module is pure logic, so it is unit tested without any windows.

#[derive(Default, Clone, Debug, PartialEq)]
pub struct Deferral {
    /// The reminder is waiting to be shown.
    pub pending: bool,
    /// Not before this time (ms since epoch).
    pub until_ms: i64,
    /// Wait until no game is running; the grace period starts then.
    pub after_game: bool,
}

#[derive(Default, Clone, Debug, PartialEq)]
pub struct Reminders {
    pub exercises: Deferral,
    pub rest: Deferral,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    Exercises,
    Rest,
}

impl Reminders {
    fn get_mut(&mut self, kind: Kind) -> &mut Deferral {
        match kind {
            Kind::Exercises => &mut self.exercises,
            Kind::Rest => &mut self.rest,
        }
    }

    /// Queues a reminder to be shown as soon as nothing blocks it.
    pub fn request(&mut self, kind: Kind) {
        *self.get_mut(kind) = Deferral { pending: true, until_ms: 0, after_game: false };
    }

    /// "Напомнить через N минут", or `None` for "Напомнить потом" (after the game).
    pub fn snooze(&mut self, kind: Kind, minutes: Option<u32>, now_ms: i64) {
        *self.get_mut(kind) = match minutes {
            Some(m) => Deferral { pending: true, until_ms: now_ms + i64::from(m) * 60_000, after_game: false },
            None => Deferral { pending: true, until_ms: 0, after_game: true },
        };
    }
}

#[derive(Debug, PartialEq)]
pub enum Action {
    ShowExercises,
    /// `pause_key` is set for a Casual game in the foreground: the user presses it
    /// to pause the game, and only then the rest screen covers the monitor.
    ShowRest { pause_key: Option<String> },
}

pub struct Inputs {
    pub now_ms: i64,
    pub tick_secs: u64,
    /// No keyboard or mouse input for a while: the rest timer does not advance.
    pub user_idle: bool,
    /// A Focus game or an unknown fullscreen app is running.
    pub blocking: bool,
    /// Any listed game or fullscreen app is running (Casual ones too).
    pub any_game_running: bool,
    /// Pause key of the Casual game in the foreground, if there is one.
    pub casual_pause_key: Option<String>,
    /// An exercises or rest overlay is already on screen.
    pub overlay_busy: bool,
    pub eyes_break_enabled: bool,
    pub break_interval_min: u32,
    pub grace_min: u32,
}

#[derive(Default)]
pub struct Planner {
    rest_secs: u64,
    was_blocking: bool,
    grace_until_ms: i64,
}

fn ready(d: &Deferral, now_ms: i64) -> bool {
    d.pending && !d.after_game && now_ms >= d.until_ms
}

impl Planner {
    pub fn tick(&mut self, reminders: &mut Reminders, i: &Inputs) -> Option<Action> {
        let grace_ms = i64::from(i.grace_min) * 60_000;

        // A blocking game just closed: hold everything back for the grace period.
        // Starting a game again within it cancels the countdown.
        if i.blocking {
            self.grace_until_ms = 0;
        } else if self.was_blocking {
            self.grace_until_ms = i.now_ms + grace_ms;
        }
        self.was_blocking = i.blocking;

        // "Remind me later" waits for the game to close, then for the grace period.
        for d in [&mut reminders.exercises, &mut reminders.rest] {
            if d.after_game && !i.any_game_running {
                d.after_game = false;
                d.until_ms = i.now_ms + grace_ms;
            }
        }

        // The rest timer always runs while the user is active.
        if !i.eyes_break_enabled {
            reminders.rest.pending = false;
            self.rest_secs = 0;
        } else {
            if !i.user_idle {
                self.rest_secs += i.tick_secs;
            }
            if !reminders.rest.pending && self.rest_secs >= u64::from(i.break_interval_min) * 60 {
                reminders.request(Kind::Rest);
                self.rest_secs = 0;
            }
        }

        if i.blocking || i.now_ms < self.grace_until_ms || i.overlay_busy {
            return None;
        }
        if ready(&reminders.exercises, i.now_ms) {
            reminders.exercises.pending = false;
            return Some(Action::ShowExercises);
        }
        if ready(&reminders.rest, i.now_ms) {
            reminders.rest.pending = false;
            self.rest_secs = 0;
            return Some(Action::ShowRest { pause_key: i.casual_pause_key.clone() });
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const MIN: i64 = 60_000;

    fn inputs(now_ms: i64) -> Inputs {
        Inputs {
            now_ms,
            tick_secs: 60,
            user_idle: false,
            blocking: false,
            any_game_running: false,
            casual_pause_key: None,
            overlay_busy: false,
            eyes_break_enabled: true,
            break_interval_min: 20,
            grace_min: 5,
        }
    }

    /// Runs one tick per minute from `start` to `end` (minutes), returning the first action.
    fn run(p: &mut Planner, r: &mut Reminders, start: i64, end: i64, f: impl Fn(&mut Inputs)) -> Option<(i64, Action)> {
        for m in start..end {
            let mut i = inputs(m * MIN);
            f(&mut i);
            if let Some(a) = p.tick(r, &mut i) {
                return Some((m, a));
            }
        }
        None
    }

    #[test]
    fn rest_appears_after_the_interval_of_activity() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        let (minute, action) = run(&mut p, &mut r, 1, 60, |_| {}).unwrap();
        assert_eq!(minute, 20);
        assert_eq!(action, Action::ShowRest { pause_key: None });
    }

    #[test]
    fn idle_time_does_not_advance_the_rest_timer() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        assert!(run(&mut p, &mut r, 1, 100, |i| i.user_idle = true).is_none());
    }

    #[test]
    fn rest_is_off_when_eye_breaks_are_disabled() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        assert!(run(&mut p, &mut r, 1, 100, |i| i.eyes_break_enabled = false).is_none());
    }

    #[test]
    fn nothing_is_shown_while_a_blocking_game_runs_and_rest_follows_the_grace_period() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        let playing = |i: &mut Inputs| {
            i.blocking = true;
            i.any_game_running = true;
        };
        // Due at minute 20, but the game is running until minute 90.
        assert!(run(&mut p, &mut r, 1, 90, playing).is_none());
        assert!(r.rest.pending);
        // The game closes at minute 90: shown 5 minutes later, not before.
        let (minute, action) = run(&mut p, &mut r, 90, 200, |_| {}).unwrap();
        assert_eq!(minute, 95);
        assert_eq!(action, Action::ShowRest { pause_key: None });
    }

    #[test]
    fn restarting_the_game_within_the_grace_period_skips_the_overlay() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        r.request(Kind::Exercises);
        let playing = |i: &mut Inputs| {
            i.blocking = true;
            i.any_game_running = true;
        };
        assert!(run(&mut p, &mut r, 1, 10, playing).is_none());
        // Closed at 10, relaunched at 13 (crash), closed again at 40.
        assert!(run(&mut p, &mut r, 10, 13, |_| {}).is_none());
        assert!(run(&mut p, &mut r, 13, 40, playing).is_none());
        let (minute, action) = run(&mut p, &mut r, 40, 100, |_| {}).unwrap();
        assert_eq!(minute, 45);
        assert_eq!(action, Action::ShowExercises);
    }

    #[test]
    fn exercises_come_before_rest() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        r.request(Kind::Exercises);
        r.request(Kind::Rest);
        assert_eq!(p.tick(&mut r, &inputs(MIN)), Some(Action::ShowExercises));
        assert_eq!(p.tick(&mut r, &inputs(2 * MIN)), Some(Action::ShowRest { pause_key: None }));
    }

    #[test]
    fn nothing_new_is_shown_over_an_open_overlay() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        r.request(Kind::Rest);
        let mut i = inputs(MIN);
        i.overlay_busy = true;
        assert_eq!(p.tick(&mut r, &i), None);
        assert!(r.rest.pending);
    }

    #[test]
    fn snooze_for_minutes_comes_back_at_that_time() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        r.snooze(Kind::Exercises, Some(15), 0);
        assert!(run(&mut p, &mut r, 1, 15, |_| {}).is_none());
        let (minute, action) = run(&mut p, &mut r, 15, 30, |_| {}).unwrap();
        assert_eq!(minute, 15);
        assert_eq!(action, Action::ShowExercises);
    }

    #[test]
    fn snooze_until_the_game_closes_waits_for_it_plus_the_grace_period() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        r.snooze(Kind::Exercises, None, 0);
        // A Casual game keeps running (not blocking) for 30 minutes. Eye breaks are
        // off here so that only the snoozed exercises are under test.
        let casual = |i: &mut Inputs| {
            i.any_game_running = true;
            i.eyes_break_enabled = false;
        };
        assert!(run(&mut p, &mut r, 1, 30, casual).is_none());
        let (minute, action) = run(&mut p, &mut r, 30, 100, |i| i.eyes_break_enabled = false).unwrap();
        assert_eq!(minute, 35);
        assert_eq!(action, Action::ShowExercises);
    }

    #[test]
    fn casual_game_in_the_foreground_hands_over_its_pause_key() {
        let (mut p, mut r) = (Planner::default(), Reminders::default());
        let (_, action) = run(&mut p, &mut r, 1, 60, |i| {
            i.any_game_running = true;
            i.casual_pause_key = Some("Esc".into());
        })
        .unwrap();
        assert_eq!(action, Action::ShowRest { pause_key: Some("Esc".into()) });
    }
}
