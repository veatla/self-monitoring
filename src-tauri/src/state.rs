use crate::db::Db;
use crate::settings::Settings;
use std::path::PathBuf;
use std::sync::Mutex;
use std::sync::atomic::AtomicBool;
#[cfg(desktop)]
use crate::scheduler::Reminders;
#[cfg(desktop)]
use tauri::menu::CheckMenuItem;
#[cfg(desktop)]
use tauri::{AppHandle, Manager, Wry};

pub struct AppState {
    pub settings: Mutex<Settings>,
    pub settings_path: PathBuf,
    pub db: Db,
    /// While true, exercise overlays cannot be closed.
    #[cfg_attr(not(desktop), allow(dead_code))]
    pub exercises_active: AtomicBool,
    /// While true, rest overlays cannot be closed.
    #[cfg_attr(not(desktop), allow(dead_code))]
    pub rest_active: AtomicBool,
    #[cfg(desktop)]
    pub tray_toggle: Mutex<Option<CheckMenuItem<Wry>>>,
    /// Exercises and rest waiting to be shown (see `scheduler.rs`).
    #[cfg(desktop)]
    pub reminders: Mutex<Reminders>,
    /// A listed game or fullscreen app is running right now.
    #[cfg(desktop)]
    pub game_running: AtomicBool,
    /// Held during a sync run so runs never overlap.
    pub sync_lock: Mutex<()>,
}

impl AppState {
    pub fn new(settings_path: PathBuf, db: Db) -> Self {
        Self {
            settings: Mutex::new(Settings::load(&settings_path)),
            settings_path,
            db,
            exercises_active: AtomicBool::new(false),
            rest_active: AtomicBool::new(false),
            #[cfg(desktop)]
            tray_toggle: Mutex::new(None),
            #[cfg(desktop)]
            reminders: Mutex::new(Reminders::default()),
            #[cfg(desktop)]
            game_running: AtomicBool::new(false),
            sync_lock: Mutex::new(()),
        }
    }

    pub fn save(&self) {
        self.settings.lock().unwrap().save(&self.settings_path);
    }
}

#[cfg(desktop)]
/// Flips eye breaks on or off, persists it and syncs the tray checkbox.
pub fn toggle_eyes_break(app: &AppHandle) -> bool {
    let state = app.state::<AppState>();
    let enabled = {
        let mut s = state.settings.lock().unwrap();
        s.eyes_break_enabled = !s.eyes_break_enabled;
        s.eyes_break_enabled
    };
    state.save();
    if let Some(item) = state.tray_toggle.lock().unwrap().as_ref() {
        let _ = item.set_checked(enabled);
    }
    enabled
}
