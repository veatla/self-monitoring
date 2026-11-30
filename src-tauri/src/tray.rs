use crate::state::{AppState, toggle_eyes_break};
use tauri::menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem};
use tauri::tray::TrayIconBuilder;
use tauri::{AppHandle, Manager};

pub fn setup(app: &AppHandle) -> tauri::Result<()> {
    let enabled = app.state::<AppState>().settings.lock().unwrap().eyes_break_enabled;
    let toggle = CheckMenuItem::with_id(app, "toggle_break", "Отдых для глаз", true, enabled, None::<&str>)?;
    let exercises = MenuItem::with_id(app, "show_exercises", "Показать упражнения", true, None::<&str>)?;
    let settings = MenuItem::with_id(app, "settings", "Настройки", true, None::<&str>)?;
    let emergency = MenuItem::with_id(app, "emergency", "Аварийно закрыть оверлей", true, None::<&str>)?;
    let quit = MenuItem::with_id(app, "quit", "Выход", true, None::<&str>)?;
    let sep = PredefinedMenuItem::separator(app)?;
    let menu = Menu::with_items(app, &[&toggle, &exercises, &settings, &emergency, &sep, &quit])?;

    *app.state::<AppState>().tray_toggle.lock().unwrap() = Some(toggle);

    let mut builder = TrayIconBuilder::new().tooltip("control-myself").menu(&menu);
    if let Some(icon) = app.default_window_icon() {
        builder = builder.icon(icon.clone());
    }
    builder
        .on_menu_event(|app, event| match event.id.as_ref() {
            "toggle_break" => {
                toggle_eyes_break(app);
            }
            "show_exercises" => crate::overlay::show_exercises(app),
            "settings" => crate::overlay::show_settings(app),
            "emergency" => crate::overlay::emergency_close(app),
            "quit" => {
                // Закрываем окна до выхода, иначе WebView2 при завершении процесса
                // ругается на Chrome_WidgetWin_0 и процесс возвращает код 255.
                for (_, window) in app.webview_windows() {
                    let _ = window.destroy();
                }
                app.exit(0);
            }
            _ => {}
        })
        .build(app)?;
    Ok(())
}
