//! Polls the system every couple of seconds (foreground window, running game
//! processes, user idle time), feeds that to the `scheduler::Planner` and asks
//! about unknown fullscreen apps once they are closed.

use tauri::AppHandle;

#[cfg(windows)]
mod imp {
    use super::*;
    use crate::scheduler::{Action, Inputs, Planner};
    use crate::settings::GameKind;
    use crate::state::AppState;
    use std::collections::HashSet;
    use std::sync::atomic::Ordering;
    use std::time::Duration;
    use tauri::Manager;
    use windows::Win32::Foundation::{CloseHandle, HWND, RECT};
    use windows::Win32::Graphics::Gdi::{GetMonitorInfoW, MONITOR_DEFAULTTONEAREST, MONITORINFO, MonitorFromWindow};
    use windows::Win32::System::Diagnostics::ToolHelp::{
        CreateToolhelp32Snapshot, PROCESSENTRY32W, Process32FirstW, Process32NextW, TH32CS_SNAPPROCESS,
    };
    use windows::Win32::System::SystemInformation::GetTickCount;
    use windows::Win32::System::Threading::{
        GetExitCodeProcess, OpenProcess, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION,
        QueryFullProcessImageNameW,
    };
    use windows::Win32::UI::Input::KeyboardAndMouse::{GetLastInputInfo, LASTINPUTINFO};
    use windows::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, GetWindowRect, GetWindowThreadProcessId};
    use windows::core::PWSTR;

    const TICK: Duration = Duration::from_secs(2);
    const STILL_ACTIVE: u32 = 259;
    /// A fullscreen process must run this long to be worth asking about.
    const MIN_SECS_TO_ASK: u64 = 60;
    /// No input for this long means the user is away and the rest timer pauses.
    const IDLE_AFTER_SECS: u64 = 300;

    struct Tracked {
        pid: u32,
        exe: String,
        seen_fullscreen: bool,
        /// Seconds the process spent in the foreground.
        active_secs: u64,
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

    /// Lower-case names of all running executables.
    fn running_exes() -> HashSet<String> {
        let mut names = HashSet::new();
        unsafe {
            let Ok(snapshot) = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) else {
                return names;
            };
            let mut entry = PROCESSENTRY32W { dwSize: std::mem::size_of::<PROCESSENTRY32W>() as u32, ..Default::default() };
            if Process32FirstW(snapshot, &mut entry).is_ok() {
                loop {
                    let len = entry.szExeFile.iter().position(|&c| c == 0).unwrap_or(entry.szExeFile.len());
                    names.insert(String::from_utf16_lossy(&entry.szExeFile[..len]).to_lowercase());
                    if Process32NextW(snapshot, &mut entry).is_err() {
                        break;
                    }
                }
            }
            let _ = CloseHandle(snapshot);
        }
        names
    }

    fn idle_secs() -> u64 {
        unsafe {
            let mut info = LASTINPUTINFO { cbSize: std::mem::size_of::<LASTINPUTINFO>() as u32, dwTime: 0 };
            if !GetLastInputInfo(&mut info).as_bool() {
                return 0;
            }
            u64::from(GetTickCount().wrapping_sub(info.dwTime) / 1000)
        }
    }

    pub fn start(app: AppHandle) {
        std::thread::spawn(move || {
            let own_pid = std::process::id();
            let mut tracked: Option<Tracked> = None;
            let mut planner = Planner::default();
            // Day on which the scheduled exercises were already requested.
            let mut exercises_day: Option<chrono::NaiveDate> = None;
            loop {
                std::thread::sleep(TICK);
                let today = chrono::Local::now().date_naive();
                if exercises_day != Some(today) {
                    let due = app.state::<AppState>().settings.lock().unwrap().exercise_time_reached();
                    if due {
                        exercises_day = Some(today);
                        crate::session::trigger_exercises(&app);
                    }
                }
                tick(&app, own_pid, &mut tracked, &mut planner);
            }
        });
    }

    fn tick(app: &AppHandle, own_pid: u32, tracked: &mut Option<Tracked>, planner: &mut Planner) {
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
                || settings.fullscreen_exclusions.iter().any(|e| e.eq_ignore_ascii_case(exe))
                || settings.ignored_exes.iter().any(|e| e.eq_ignore_ascii_case(exe));
            let known = settings.find_game(exe).is_some();
            if !excluded && (known || *fullscreen) {
                if !tracked.as_ref().is_some_and(|t| t.pid == *pid) {
                    *tracked = Some(Tracked { pid: *pid, exe: exe.clone(), seen_fullscreen: false, active_secs: 0 });
                }
                let t = tracked.as_mut().unwrap();
                t.seen_fullscreen |= *fullscreen;
                t.active_secs += TICK.as_secs();
            }
        }

        // Which listed games are running, in any window state.
        let running = running_exes();
        let is_running = |exe: &str| running.contains(&exe.to_lowercase());
        let focus_running = settings.games.iter().any(|g| g.kind == GameKind::Focus && is_running(&g.exe));
        let casual_running = settings.games.iter().any(|g| g.kind == GameKind::Casual && is_running(&g.exe));

        // A fullscreen app that is not a known Casual game counts as a Focus game.
        let tracked_fullscreen = tracked.as_ref().filter(|t| t.seen_fullscreen);
        let tracked_blocks = tracked_fullscreen
            .is_some_and(|t| settings.find_game(&t.exe).is_none_or(|g| g.kind == GameKind::Focus));

        let casual_pause_key = fg
            .as_ref()
            .and_then(|(_, exe, _)| settings.find_game(exe))
            .filter(|g| g.kind == GameKind::Casual && crate::keyhook::key_to_vk(&g.pause_key).is_some())
            .map(|g| g.pause_key.clone());

        let blocking = focus_running || tracked_blocks;
        let any_game_running = blocking || casual_running || tracked_fullscreen.is_some();
        state.game_running.store(any_game_running, Ordering::SeqCst);

        let inputs = Inputs {
            now_ms: crate::db::now_ms(),
            tick_secs: TICK.as_secs(),
            user_idle: idle_secs() >= IDLE_AFTER_SECS,
            blocking,
            any_game_running,
            casual_pause_key,
            overlay_busy: state.exercises_active.load(Ordering::SeqCst) || state.rest_active.load(Ordering::SeqCst),
            eyes_break_enabled: settings.eyes_break_enabled,
            break_interval_min: settings.break_interval_min,
            grace_min: settings.game_grace_min,
        };
        let action = planner.tick(&mut state.reminders.lock().unwrap(), &inputs);

        match action {
            Some(Action::ShowExercises) => {
                if crate::days::is_day_open(&state.db) {
                    let handle = app.clone();
                    let _ = app.run_on_main_thread(move || crate::overlay::show_exercises(&handle));
                }
            }
            Some(Action::ShowRest { pause_key }) => {
                let key_and_vk =
                    pause_key.and_then(|k| crate::keyhook::key_to_vk(&k).map(|vk| (k, vk)));
                match key_and_vk {
                    // A Casual game does not pause by itself: press its key first.
                    Some((key, vk)) => {
                        crate::keyhook::wait_for_key(vk);
                        let handle = app.clone();
                        let _ = app.run_on_main_thread(move || crate::overlay::show_pause_hint(&handle, &key));
                    }
                    None => {
                        let handle = app.clone();
                        let _ = app.run_on_main_thread(move || crate::overlay::show_rest(&handle));
                    }
                }
            }
            None => {}
        }
    }
}

#[cfg(windows)]
pub fn start(app: AppHandle) {
    imp::start(app);
}

#[cfg(not(windows))]
pub fn start(_app: AppHandle) {}
