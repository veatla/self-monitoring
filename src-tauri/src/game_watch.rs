//! Polls the foreground window, tracks fullscreen/known games, schedules eye
//! breaks and asks about unknown games once they are closed.

use tauri::AppHandle;

#[cfg(windows)]
mod imp {
    use super::*;
    use crate::settings::GameKind;
    use crate::state::AppState;
    use std::sync::atomic::Ordering;
    use std::time::Duration;
    use tauri::Manager;
    use windows::Win32::Foundation::{CloseHandle, HWND, RECT};
    use windows::Win32::Graphics::Gdi::{GetMonitorInfoW, MONITOR_DEFAULTTONEAREST, MONITORINFO, MonitorFromWindow};
    use windows::Win32::System::Threading::{
        GetExitCodeProcess, OpenProcess, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION,
        QueryFullProcessImageNameW,
    };
    use windows::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, GetWindowRect, GetWindowThreadProcessId};
    use windows::core::PWSTR;

    const TICK: Duration = Duration::from_secs(2);
    const STILL_ACTIVE: u32 = 259;
    /// A fullscreen process must run this long to be worth asking about.
    const MIN_SECS_TO_ASK: u64 = 60;

    struct Tracked {
        pid: u32,
        exe: String,
        seen_fullscreen: bool,
        /// Seconds the process spent in the foreground.
        active_secs: u64,
        /// Foreground seconds since the last break.
        since_break: u64,
    }

    fn exe_of(pid: u32) -> Option<String> {
        unsafe {
            let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
            let mut buf = [0u16; 520];
            let mut len = buf.len() as u32;
            let ok = QueryFullProcessImageNameW(handle, PROCESS_NAME_WIN32, PWSTR(buf.as_mut_ptr()), &mut len).is_ok();
            let _ = CloseHandle(handle);
            if !ok {
                return None;
            }
            let path = String::from_utf16_lossy(&buf[..len as usize]);
            path.rsplit(['\\', '/']).next().map(|s| s.to_string())
        }
    }

    fn is_alive(pid: u32) -> bool {
        unsafe {
            let Ok(handle) = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid) else {
                return false;
            };
            let mut code = 0u32;
            let ok = GetExitCodeProcess(handle, &mut code).is_ok();
            let _ = CloseHandle(handle);
            ok && code == STILL_ACTIVE
        }
    }

    fn covers_monitor(hwnd: HWND) -> bool {
        unsafe {
            let mut rect = RECT::default();
            if GetWindowRect(hwnd, &mut rect).is_err() {
                return false;
            }
            let monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST);
            let mut info = MONITORINFO { cbSize: std::mem::size_of::<MONITORINFO>() as u32, ..Default::default() };
            if !GetMonitorInfoW(monitor, &mut info).as_bool() {
                return false;
            }
            let m = info.rcMonitor;
            rect.left <= m.left && rect.top <= m.top && rect.right >= m.right && rect.bottom >= m.bottom
        }
    }

    /// Returns (pid, exe, is_fullscreen) of the foreground window.
    fn foreground() -> Option<(u32, String, bool)> {
        unsafe {
            let hwnd = GetForegroundWindow();
            if hwnd.0.is_null() {
                return None;
            }
            let mut pid = 0u32;
            GetWindowThreadProcessId(hwnd, Some(&mut pid));
            if pid == 0 {
                return None;
            }
            Some((pid, exe_of(pid)?, covers_monitor(hwnd)))
        }
    }

    pub fn start(app: AppHandle) {
        std::thread::spawn(move || {
            let own_pid = std::process::id();
            let mut tracked: Option<Tracked> = None;
            loop {
                std::thread::sleep(TICK);
                tick(&app, own_pid, &mut tracked);
            }
        });
    }

    fn tick(app: &AppHandle, own_pid: u32, tracked: &mut Option<Tracked>) {
        let state = app.state::<AppState>();
        let settings = state.settings.lock().unwrap().clone();
        let fg = foreground();

        // The tracked process ended: ask about it if it was an unknown fullscreen app.
        if let Some(t) = tracked.as_ref() {
            if !is_alive(t.pid) {
                let known = settings.find_game(&t.exe).is_some();
                let ignored = settings.ignored_exes.iter().any(|e| e.eq_ignore_ascii_case(&t.exe));
                if !known && !ignored && t.seen_fullscreen && t.active_secs >= MIN_SECS_TO_ASK {
                    let (handle, exe) = (app.clone(), t.exe.clone());
                    let _ = app.run_on_main_thread(move || crate::overlay::show_game_prompt(&handle, &exe));
                }
                *tracked = None;
            }
        }

        if let Some((pid, exe, fullscreen)) = &fg {
            let excluded = *pid == own_pid
                || settings.fullscreen_exclusions.iter().any(|e| e.eq_ignore_ascii_case(exe));
            let known = settings.find_game(exe).is_some();
            if !excluded && (known || *fullscreen) {
                let same = tracked.as_ref().is_some_and(|t| t.pid == *pid);
                if !same {
                    *tracked = Some(Tracked {
                        pid: *pid,
                        exe: exe.clone(),
                        seen_fullscreen: false,
                        active_secs: 0,
                        since_break: 0,
                    });
                }
                let t = tracked.as_mut().unwrap();
                t.seen_fullscreen |= *fullscreen;
                t.active_secs += TICK.as_secs();
                if settings.eyes_break_enabled {
                    t.since_break += TICK.as_secs();
                }
            }
        }

        let Some(t) = tracked.as_mut() else { return };
        let foreground_is_tracked = fg.as_ref().is_some_and(|(pid, _, _)| *pid == t.pid);
        let Some(game) = settings.find_game(&t.exe) else { return };
        if game.kind != GameKind::Focus
            || !settings.eyes_break_enabled
            || !foreground_is_tracked
            || state.exercises_active.load(Ordering::SeqCst)
            || state.rest_active.load(Ordering::SeqCst)
        {
            return;
        }
        if t.since_break >= u64::from(settings.break_interval_min) * 60 {
            t.since_break = 0;
            match crate::keyhook::key_to_vk(&game.pause_key) {
                Some(vk) => {
                    crate::keyhook::wait_for_key(vk);
                    let (handle, key) = (app.clone(), game.pause_key.clone());
                    let _ = app.run_on_main_thread(move || crate::overlay::show_pause_hint(&handle, &key));
                }
                None => {
                    let handle = app.clone();
                    let _ = app.run_on_main_thread(move || crate::overlay::show_rest(&handle));
                }
            }
        }
    }
}

#[cfg(windows)]
pub fn start(app: AppHandle) {
    imp::start(app);
}

#[cfg(not(windows))]
pub fn start(_app: AppHandle) {}
