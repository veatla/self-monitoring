//! Observes (never blocks) a single key so the rest overlay appears only after
//! the user pressed the game's pause key.

use std::sync::atomic::{AtomicU32, Ordering};
use tauri::AppHandle;

static WAIT_VK: AtomicU32 = AtomicU32::new(0);

pub fn key_to_vk(key: &str) -> Option<u32> {
    let k = key.trim();
    let lower = k.to_ascii_lowercase();
    match lower.as_str() {
        "esc" | "escape" => return Some(0x1B),
        "pause" => return Some(0x13),
        "space" => return Some(0x20),
        "enter" | "return" => return Some(0x0D),
        "tab" => return Some(0x09),
        "p" => return Some(0x50),
        _ => {}
    }
    if let Some(n) = lower.strip_prefix('f').and_then(|n| n.parse::<u32>().ok()) {
        if (1..=12).contains(&n) {
            return Some(0x70 + n - 1);
        }
    }
    let mut chars = k.chars();
    match (chars.next(), chars.next()) {
        (Some(c), None) if c.is_ascii_alphanumeric() => Some(c.to_ascii_uppercase() as u32),
        _ => None,
    }
}

pub fn wait_for_key(vk: u32) {
    WAIT_VK.store(vk, Ordering::SeqCst);
}

pub fn cancel_wait() {
    WAIT_VK.store(0, Ordering::SeqCst);
}

#[cfg(windows)]
mod imp {
    use super::*;
    use std::sync::OnceLock;
    use std::sync::mpsc::{Sender, channel};
    use windows::Win32::Foundation::{LPARAM, LRESULT, WPARAM};
    use windows::Win32::System::LibraryLoader::GetModuleHandleW;
    use windows::Win32::UI::WindowsAndMessaging::{
        CallNextHookEx, DispatchMessageW, GetMessageW, KBDLLHOOKSTRUCT, MSG, SetWindowsHookExW,
        TranslateMessage, WH_KEYBOARD_LL, WM_KEYDOWN, WM_SYSKEYDOWN,
    };

    static SENDER: OnceLock<Sender<()>> = OnceLock::new();

    unsafe extern "system" fn hook_proc(code: i32, wparam: WPARAM, lparam: LPARAM) -> LRESULT {
        if code >= 0 && (wparam.0 as u32 == WM_KEYDOWN || wparam.0 as u32 == WM_SYSKEYDOWN) {
            let kb = unsafe { &*(lparam.0 as *const KBDLLHOOKSTRUCT) };
            let wanted = WAIT_VK.load(Ordering::SeqCst);
            if wanted != 0 && kb.vkCode == wanted {
                WAIT_VK.store(0, Ordering::SeqCst);
                if let Some(tx) = SENDER.get() {
                    let _ = tx.send(());
                }
            }
        }
        unsafe { CallNextHookEx(None, code, wparam, lparam) }
    }

    pub fn start(app: AppHandle) {
        let (tx, rx) = channel::<()>();
        let _ = SENDER.set(tx);

        std::thread::spawn(move || {
            while rx.recv().is_ok() {
                let handle = app.clone();
                let _ = app.run_on_main_thread(move || {
                    crate::overlay::close_pause_hint(&handle);
                    crate::overlay::show_rest(&handle);
                });
            }
        });

        std::thread::spawn(|| unsafe {
            let Ok(module) = GetModuleHandleW(None) else { return };
            if SetWindowsHookExW(WH_KEYBOARD_LL, Some(hook_proc), Some(module.into()), 0).is_err() {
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
