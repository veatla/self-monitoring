use crate::state::{AppState, toggle_eyes_break};
use tauri::{AppHandle, Manager};
use tauri_plugin_global_shortcut::{GlobalShortcutExt, ShortcutState};

/// (Re)registers the toggle and emergency hotkeys from settings.
pub fn register(app: &AppHandle) -> Result<(), String> {
    let (toggle, emergency) = {
        let state = app.state::<AppState>();
        let s = state.settings.lock().unwrap();
        (s.toggle_hotkey.clone(), s.emergency_hotkey.clone())
    };
    let gs = app.global_shortcut();
    gs.unregister_all().map_err(|e| e.to_string())?;

    gs.on_shortcut(toggle.as_str(), |app, _sc, event| {
        if event.state() == ShortcutState::Pressed {
            toggle_eyes_break(app);
        }
    })
    .map_err(|e| format!("toggle hotkey: {e}"))?;

    gs.on_shortcut(emergency.as_str(), |app, _sc, event| {
        if event.state() == ShortcutState::Pressed {
            crate::overlay::emergency_close(app);
        }
    })
    .map_err(|e| format!("emergency hotkey: {e}"))?;
    Ok(())
}
