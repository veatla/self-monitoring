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
    /// Requires constant attention (Dota, Deadlock): eye breaks are on.
    Focus,
    /// Does not need constant attention (Minecraft): eye breaks are off.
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
    pub eyes_break_enabled: bool,
    pub break_interval_min: u32,
    pub break_duration_sec: u32,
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
            eyes_break_enabled: true,
            break_interval_min: 20,
            break_duration_sec: 20,
            toggle_hotkey: "Ctrl+Alt+E".into(),
            emergency_hotkey: "Ctrl+Alt+Shift+Q".into(),
            server_url: String::new(),
            sync_username: String::new(),
            sync_token: String::new(),
            reminder_times: vec!["10:00".into(), "18:00".into()],
            report_time: "22:00".into(),
            reminder_sound: "notification".into(),
        }
    }
}

impl Settings {
    pub fn load(path: &PathBuf) -> Self {
        std::fs::read_to_string(path)
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default()
    }

    pub fn save(&self, path: &PathBuf) {
        if let Some(dir) = path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        if let Ok(json) = serde_json::to_string_pretty(self) {
            let _ = std::fs::write(path, json);
        }
    }

    pub fn find_game(&self, exe: &str) -> Option<&Game> {
        self.games.iter().find(|g| g.exe.eq_ignore_ascii_case(exe))
    }

    pub fn is_user_excluded(&self, user: &str) -> bool {
        self.excluded_users.iter().any(|u| u.eq_ignore_ascii_case(user))
    }
}
