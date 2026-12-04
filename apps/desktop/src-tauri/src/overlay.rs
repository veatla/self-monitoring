use crate::state::AppState;
use std::sync::atomic::Ordering;
use tauri::{
    AppHandle, Manager, PhysicalPosition, PhysicalSize, WebviewUrl, WebviewWindow,
    WebviewWindowBuilder, WindowEvent,
};

#[derive(Clone, Copy)]
enum Lock {
    Exercises,
    Rest,
}

fn close_all_with_prefix(app: &AppHandle, prefix: &str) {
    for (label, window) in app.webview_windows() {
        if label.starts_with(prefix) {
            let _ = window.destroy();
        }
    }
}

/// Matches `--background` in `src/app.css`; stops WebView2 from flashing white.
const BACKGROUND: tauri::window::Color = tauri::window::Color(9, 9, 11, 255);

fn open_on_all_monitors(app: &AppHandle, prefix: &str, route: &str, lock: Lock) {
    close_all_with_prefix(app, prefix);
    let monitors = app.available_monitors().unwrap_or_default();
    for (i, monitor) in monitors.iter().enumerate() {
        let label = format!("{prefix}{i}");
        let built = WebviewWindowBuilder::new(app, &label, WebviewUrl::App(route.into()))
            .decorations(false)
            .always_on_top(true)
            .skip_taskbar(true)
            .resizable(false)
            .visible(false)
            .background_color(BACKGROUND)
            .build();
        let Ok(window) = built else { continue };
        let pos = monitor.position();
        let size = monitor.size();
        let _ = window.set_position(PhysicalPosition::new(pos.x, pos.y));
        let _ = window.set_size(PhysicalSize::new(size.width, size.height));
        let handle = app.clone();
        window.on_window_event(move |event| {
            if let WindowEvent::CloseRequested { api, .. } = event {
                let state = handle.state::<AppState>();
                let locked = match lock {
                    Lock::Exercises => state.exercises_active.load(Ordering::SeqCst),
                    Lock::Rest => state.rest_active.load(Ordering::SeqCst),
                };
                if locked {
                    api.prevent_close();
                }
            }
        });
        let _ = window.show();
        if i == 0 {
            let _ = window.set_focus();
        }
    }
}

/// Covers every monitor with the exercises checklist.
pub fn show_exercises(app: &AppHandle) {
    let state = app.state::<AppState>();
    if state.exercises_active.swap(true, Ordering::SeqCst) {
        return;
    }
    open_on_all_monitors(app, "overlay-", "overlay/exercises", Lock::Exercises);
}

pub fn finish_exercises(app: &AppHandle) {
    app.state::<AppState>().exercises_active.store(false, Ordering::SeqCst);
    close_all_with_prefix(app, "overlay-");
}

/// Covers every monitor with the eye rest timer.
pub fn show_rest(app: &AppHandle) {
    let state = app.state::<AppState>();
    if state.exercises_active.load(Ordering::SeqCst)
        || state.rest_active.swap(true, Ordering::SeqCst)
    {
        return;
    }
    crate::media_pause::pause_all();
    open_on_all_monitors(app, "rest-", "overlay/rest", Lock::Rest);
}

pub fn finish_rest(app: &AppHandle) {
    app.state::<AppState>().rest_active.store(false, Ordering::SeqCst);
    close_all_with_prefix(app, "rest-");
}

/// Small non-focusable banner asking to press the game's pause key.
pub fn show_pause_hint(app: &AppHandle, key: &str) {
    close_pause_hint(app);
    let route = format!("overlay/pause-hint?key={}", urlencode(key));
    let built = WebviewWindowBuilder::new(app, "pause-hint", WebviewUrl::App(route.into()))
        .decorations(false)
        .always_on_top(true)
        .skip_taskbar(true)
        .resizable(false)
        .focusable(false)
        .focused(false)
        .inner_size(460.0, 90.0)
        .background_color(BACKGROUND)
        .build();
    if let Ok(window) = built {
        center_top(app, &window);
    }
}

pub fn close_pause_hint(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("pause-hint") {
        let _ = w.destroy();
    }
}

/// Asks whether a just-closed fullscreen process is a game.
pub fn show_game_prompt(app: &AppHandle, exe: &str) {
    if let Some(w) = app.get_webview_window("game-prompt") {
        let _ = w.destroy();
    }
    let route = format!("game-prompt?exe={}", urlencode(exe));
    let _ = WebviewWindowBuilder::new(app, "game-prompt", WebviewUrl::App(route.into()))
        .title("Это игра?")
        .always_on_top(true)
        .resizable(false)
        .center()
        .inner_size(460.0, 340.0)
        .background_color(BACKGROUND)
        .build();
}

pub fn show_settings(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.show();
        let _ = w.unminimize();
        let _ = w.set_focus();
    }
}

/// Closes every locking window regardless of progress.
pub fn emergency_close(app: &AppHandle) {
    crate::keyhook::cancel_wait();
    close_pause_hint(app);
    finish_exercises(app);
    finish_rest(app);
}

fn center_top(app: &AppHandle, window: &WebviewWindow) {
    if let Ok(Some(monitor)) = app.primary_monitor() {
        let m_pos = monitor.position();
        let m_size = monitor.size();
        if let Ok(w_size) = window.outer_size() {
            let x = m_pos.x + (m_size.width as i32 - w_size.width as i32) / 2;
            let _ = window.set_position(PhysicalPosition::new(x, m_pos.y + 40));
        }
    }
}

fn urlencode(s: &str) -> String {
    s.bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' => (b as char).to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect()
}
