#[cfg(target_os = "android")]
mod android_bridge;
mod commands;
mod days;
mod db;
#[cfg(desktop)]
mod game_watch;
#[cfg(desktop)]
mod keyhook;
#[cfg(desktop)]
mod overlay;
#[cfg(desktop)]
mod scheduler;
#[cfg(desktop)]
mod session;
mod media;
mod realtime;
mod settings;
#[cfg(desktop)]
mod shortcuts;
mod state;
mod sync;
#[cfg(desktop)]
mod tray;

/// Directory shared with the Android background code. On Android the Kotlin
/// side exports `CONTROL_MYSELF_DIR` before the app starts.
fn data_dir(app: &tauri::App) -> Result<std::path::PathBuf, Box<dyn std::error::Error>> {
    use tauri::Manager;
    if let Some(dir) = std::env::var_os("CONTROL_MYSELF_DIR") {
        return Ok(dir.into());
    }
    Ok(app.path().app_config_dir()?)
}

#[cfg(desktop)]
#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    use tauri::{Manager, WindowEvent};

    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_global_shortcut::Builder::new().build())
        .plugin(tauri_plugin_autostart::init(
            tauri_plugin_autostart::MacosLauncher::LaunchAgent,
            None,
        ))
        .setup(|app| {
            let dir = data_dir(app)?;
            let db = db::Db::open(&dir.join("control-myself.db"))?;
            app.manage(state::AppState::new(dir.join("settings.json"), db));
            let handle = app.handle().clone();
            sync::start(handle.clone());

            tray::setup(&handle)?;
            if let Err(e) = shortcuts::register(&handle) {
                eprintln!("hotkey registration failed: {e}");
            }
            keyhook::start(handle.clone());
            session::start(handle.clone());
            game_watch::start(handle.clone());

            // The app autostarts at logon, so show the exercises right away.
            session::trigger_exercises(&handle);

            // Closing the settings window hides it; the app lives in the tray.
            if let Some(main) = app.get_webview_window("main") {
                let w = main.clone();
                main.on_window_event(move |event| {
                    if let WindowEvent::CloseRequested { api, .. } = event {
                        api.prevent_close();
                        let _ = w.hide();
                    }
                });
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            commands::get_settings,
            commands::save_settings,
            commands::get_today,
            commands::steps_status,
            commands::health_status,
            commands::set_task_done,
            commands::add_extra_task,
            commands::remove_extra_task,
            commands::complete_day,
            commands::skip_day,
            commands::get_days,
            commands::save_day_notes,
            commands::set_day_status,
            commands::sync_login,
            commands::sync_now,
            commands::sync_logout,
            media::media_init,
            media::media_complete,
            media::media_list,
            media::media_albums,
            media::media_delete,
            commands::finish_rest,
            commands::emergency_close,
            commands::preview_rest,
            commands::snooze_reminder,
            commands::get_game_running,
            commands::toggle_eyes_break,
            commands::add_game,
            commands::ignore_exe,
        ])
        .build(tauri::generate_context!())
        .expect("error while building tauri application")
        .run(|_app, event| {
            if let tauri::RunEvent::ExitRequested { api, code, .. } = event {
                if code.is_none() {
                    api.prevent_exit();
                }
            }
        });
}

#[cfg(mobile)]
#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            use tauri::Manager;
            let dir = data_dir(app)?;
            let db = db::Db::open(&dir.join("control-myself.db"))?;
            app.manage(state::AppState::new(dir.join("settings.json"), db));
            #[cfg(target_os = "android")]
            android_bridge::set_app(app.handle().clone());
            sync::start(app.handle().clone());
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            commands::get_settings,
            commands::save_settings,
            commands::get_today,
            commands::steps_status,
            commands::health_status,
            commands::set_task_done,
            commands::add_extra_task,
            commands::remove_extra_task,
            commands::complete_day,
            commands::skip_day,
            commands::get_days,
            commands::save_day_notes,
            commands::set_day_status,
            commands::sync_login,
            commands::sync_now,
            commands::sync_logout,
            media::media_init,
            media::media_complete,
            media::media_list,
            media::media_albums,
            media::media_delete,
        ])
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
