use crate::db::Db;
use crate::settings::Settings;
use std::path::PathBuf;
use std::sync::Mutex;
use std::sync::atomic::AtomicBool;
use tauri::menu::CheckMenuItem;
use tauri::{AppHandle, Manager, Wry};

pub struct AppState {
    pub settings: Mutex<Settings>,
    pub settings_path: PathBuf,
    pub db: Db,
    /// While true, exercise overlays cannot be closed.
    pub exercises_active: AtomicBool,
    /// While true, rest overlays cannot be closed.
    pub rest_active: AtomicBool,
    pub tray_toggle: Mutex<Option<CheckMenuItem<Wry>>>,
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
            tray_toggle: Mutex::new(None),
            sync_lock: Mutex::new(()),
        }
    }

    pub fn save(&self) {
        self.settings.lock().unwrap().save(&self.settings_path);
    }
}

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
