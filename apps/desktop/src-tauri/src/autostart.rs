//! Launch at Windows logon. Written by hand instead of the Tauri plugin: the plugin
//! stores the exe path without quotes, which breaks paths with spaces.

use auto_launch::{AutoLaunch, AutoLaunchBuilder};
use tauri::AppHandle;

fn manager(app: &AppHandle) -> Result<AutoLaunch, String> {
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;
    AutoLaunchBuilder::new()
        // Same name as the old plugin used, so the old entry is overwritten.
        .set_app_name(&app.package_info().name)
        .set_app_path(&format!("\"{}\"", exe.display()))
        .set_windows_enable_mode(auto_launch::WindowsEnableMode::CurrentUser)
        .build()
        .map_err(|e| e.to_string())
}

#[tauri::command]
pub fn get_autostart(app: AppHandle) -> Result<bool, String> {
    manager(&app)?.is_enabled().map_err(|e| e.to_string())
}

#[tauri::command]
pub fn set_autostart(app: AppHandle, enabled: bool) -> Result<(), String> {
    let m = manager(&app)?;
    if enabled { m.enable() } else { m.disable() }.map_err(|e| e.to_string())
}

/// If autostart is on, point it at the exe that is running now (e.g. after a
/// reinstall or after a debug build took the entry). Debug builds never touch it.
pub fn refresh(app: &AppHandle) {
    if cfg!(debug_assertions) {
        return;
    }
    if let Ok(m) = manager(app) {
        if m.is_enabled().unwrap_or(false) {
            let _ = m.enable();
        }
    }
}
