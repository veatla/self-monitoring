#[cfg(desktop)]
mod commands;
#[cfg(desktop)]
mod days;
#[cfg(desktop)]
mod db;
#[cfg(desktop)]
mod game_watch;
#[cfg(desktop)]
mod keyhook;
#[cfg(desktop)]
mod overlay;
#[cfg(desktop)]
mod session;
#[cfg(desktop)]
mod settings;
#[cfg(desktop)]
mod shortcuts;
#[cfg(desktop)]
mod state;
#[cfg(desktop)]
mod sync;
#[cfg(desktop)]
mod tray;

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
            let dir = app.path().app_config_dir()?;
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
            commands::set_task_done,
            commands::complete_day,
            commands::skip_day,
            commands::get_days,
            commands::save_day_notes,
            commands::set_day_status,
            commands::sync_login,
            commands::sync_now,
            commands::sync_logout,
            commands::finish_rest,
            commands::emergency_close,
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
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
