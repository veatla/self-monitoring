/// The only sync server the app talks to.
pub const SERVER_URL: &str = "https://vod.gand.one";

use serde::{Deserialize, Serialize};
use std::path::PathBuf;

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Task {
    pub id: String,
    pub title: String,
    pub count: u32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum GameKind {
    /// Requires constant attention (Dota, Deadlock): the exercises and the rest are
    /// never shown during the game, only after it has been closed for a while.
    Focus,
    /// Does not need constant attention (Minecraft): the rest appears as usual.
    Casual,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Game {
    /// Executable file name, e.g. `dota2.exe`.
    pub exe: String,
    pub kind: GameKind,
    /// Key that pauses this game, pressed by the user before the rest overlay.
    pub pause_key: String,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub tasks: Vec<Task>,
    pub games: Vec<Game>,
    /// Executables the user said are not games.
    pub ignored_exes: Vec<String>,
    /// Executables that are never treated as games (browsers, players).
    pub fullscreen_exclusions: Vec<String>,
    pub excluded_users: Vec<String>,
    /// Desktop: local time (HH:MM) from which the exercises overlay is shown (once a day,
    /// then on every unlock until the day is done or skipped).
    pub exercise_time: String,
    pub eyes_break_enabled: bool,
    pub break_interval_min: u32,
    pub break_duration_sec: u32,
    /// Minutes to wait after a Focus game is closed before the exercises or rest are shown.
    pub game_grace_min: u32,
    pub toggle_hotkey: String,
    pub emergency_hotkey: String,
    pub server_url: String,
    pub sync_username: String,
    pub sync_token: String,
    /// Phone: local times (HH:MM) of the "do your exercises" notifications.
    pub reminder_times: Vec<String>,
    /// Phone: local time (HH:MM) when the day report is sent to the server.
    pub report_time: String,
    /// Phone: reminder sound - "notification" (default), "ringtone", "alarm" or "silent".
    pub reminder_sound: String,
    /// Daily steps goal shown in the calendar.
    pub steps_goal: u32,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            tasks: vec![
                Task { id: "squats".into(), title: "Приседания".into(), count: 15 },
                Task { id: "pushups".into(), title: "Отжимания".into(), count: 10 },
            ],
            games: vec![],
            ignored_exes: vec![],
            fullscreen_exclusions: ["chrome.exe", "msedge.exe", "firefox.exe", "vlc.exe", "powerpnt.exe", "explorer.exe"]
                .iter()
                .map(|s| s.to_string())
                .collect(),
            excluded_users: vec!["Guest".into(), "Гость".into()],
            exercise_time: "22:00".into(),
            eyes_break_enabled: true,
            break_interval_min: 20,
            break_duration_sec: 20,
            game_grace_min: 5,
            toggle_hotkey: "Ctrl+Alt+E".into(),
            emergency_hotkey: "Ctrl+Alt+Shift+Q".into(),
            server_url: SERVER_URL.into(),
            sync_username: String::new(),
            sync_token: String::new(),
            reminder_times: vec!["10:00".into(), "18:00".into()],
            report_time: "22:00".into(),
            reminder_sound: "notification".into(),
            steps_goal: 10000,
        }
    }
}

impl Settings {
    pub fn load(path: &PathBuf) -> Self {
        let mut s: Self = std::fs::read_to_string(path)
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
        // The address is not configurable: drop whatever an older version saved.
        s.server_url = SERVER_URL.into();
        s
    }

    pub fn save(&self, path: &PathBuf) {
        if let Some(dir) = path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        if let Ok(json) = serde_json::to_string_pretty(self) {
            let _ = std::fs::write(path, json);
        }
    }

    /// True once the local time has reached `exercise_time` (an invalid value counts as 22:00).
    #[cfg_attr(not(desktop), allow(dead_code))]
    pub fn exercise_time_reached(&self) -> bool {
        let at = chrono::NaiveTime::parse_from_str(self.exercise_time.trim(), "%H:%M")
            .unwrap_or_else(|_| chrono::NaiveTime::from_hms_opt(22, 0, 0).unwrap());
        chrono::Local::now().time() >= at
    }

    #[cfg_attr(not(desktop), allow(dead_code))]
    pub fn find_game(&self, exe: &str) -> Option<&Game> {
        self.games.iter().find(|g| g.exe.eq_ignore_ascii_case(exe))
    }

    #[cfg_attr(not(desktop), allow(dead_code))]
    pub fn is_user_excluded(&self, user: &str) -> bool {
        self.excluded_users.iter().any(|u| u.eq_ignore_ascii_case(user))
    }
}
