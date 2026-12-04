//! Shows the exercises overlay on Windows logon and unlock.

use crate::settings::Settings;
use crate::state::AppState;
use tauri::{AppHandle, Manager};

fn current_user() -> String {
    std::env::var("USERNAME").unwrap_or_default()
}

/// Runs on its own thread: it syncs first (the day may already be done on the
/// phone) and only then decides whether to show the overlay.
pub fn trigger_exercises(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        crate::sync::refresh_before_show(&app);
        show_if_open(&app);
    });
}

fn show_if_open(app: &AppHandle) {
    let skip = {
        let state = app.state::<AppState>();
        let s: std::sync::MutexGuard<Settings> = state.settings.lock().unwrap();
        s.is_user_excluded(&current_user())
            || !s.exercise_time_reached()
            || !crate::days::is_day_open(&state.db)
    };
    if skip {
        return;
    }
    // The watcher shows it as soon as no blocking game runs (see `scheduler.rs`).
    app.state::<AppState>().reminders.lock().unwrap().request(crate::scheduler::Kind::Exercises);
}

#[cfg(windows)]
mod imp {
    use super::*;
    use std::sync::OnceLock;
    use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
    use windows::Win32::System::LibraryLoader::GetModuleHandleW;
    use windows::Win32::System::RemoteDesktop::{NOTIFY_FOR_THIS_SESSION, WTSRegisterSessionNotification};
    use windows::Win32::UI::WindowsAndMessaging::{
        CreateWindowExW, DefWindowProcW, DispatchMessageW, GetMessageW, HWND_MESSAGE, MSG,
        RegisterClassW, TranslateMessage, WINDOW_EX_STYLE, WINDOW_STYLE, WNDCLASSW,
    };
    use windows::core::w;

    const WM_WTSSESSION_CHANGE: u32 = 0x02B1;
    const WTS_SESSION_LOGON: usize = 5;
    const WTS_SESSION_UNLOCK: usize = 8;

    static APP: OnceLock<AppHandle> = OnceLock::new();

    unsafe extern "system" fn wnd_proc(hwnd: HWND, msg: u32, wparam: WPARAM, lparam: LPARAM) -> LRESULT {
        if msg == WM_WTSSESSION_CHANGE
            && (wparam.0 == WTS_SESSION_LOGON || wparam.0 == WTS_SESSION_UNLOCK)
        {
            if let Some(app) = APP.get() {
                trigger_exercises(app);
            }
            return LRESULT(0);
        }
        unsafe { DefWindowProcW(hwnd, msg, wparam, lparam) }
    }

    pub fn start(app: AppHandle) {
        let _ = APP.set(app);
        std::thread::spawn(|| unsafe {
            let Ok(module) = GetModuleHandleW(None) else { return };
            let hinst = module.into();
            let class = WNDCLASSW {
                lpfnWndProc: Some(wnd_proc),
                hInstance: hinst,
                lpszClassName: w!("ControlMyselfSession"),
                ..Default::default()
            };
            RegisterClassW(&class);
            let Ok(hwnd) = CreateWindowExW(
                WINDOW_EX_STYLE(0),
                w!("ControlMyselfSession"),
                w!("session"),
                WINDOW_STYLE(0),
                0,
                0,
                0,
                0,
                Some(HWND_MESSAGE),
                None,
                Some(hinst),
                None,
            ) else {
                return;
            };
            if WTSRegisterSessionNotification(hwnd, NOTIFY_FOR_THIS_SESSION).is_err() {
                return;
            }
            let mut msg = MSG::default();
            while GetMessageW(&mut msg, None, 0, 0).as_bool() {
                let _ = TranslateMessage(&msg);
                DispatchMessageW(&msg);
            }
        });
    }
}

#[cfg(windows)]
pub fn start(app: AppHandle) {
    imp::start(app);
}

#[cfg(not(windows))]
pub fn start(_app: AppHandle) {}
