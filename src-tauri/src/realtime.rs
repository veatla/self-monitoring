//! Keeps a WebSocket to the sync server (`/api/ws`). The server only says that
//! something changed; the data itself is pulled through the regular sync.

use crate::state::AppState;
use crate::sync::{base_url, run_once};
use std::io;
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager};
use tungstenite::client::IntoClientRequest;
use tungstenite::stream::MaybeTlsStream;
use tungstenite::{Error, Message};

/// The server pings every 25 s; silence for longer than this means a dead link.
const SILENCE_LIMIT: Duration = Duration::from_secs(70);
const READ_TICK: Duration = Duration::from_secs(10);
const RETRY_MIN: Duration = Duration::from_secs(2);
const RETRY_MAX: Duration = Duration::from_secs(60);

fn ws_url(server_url: &str) -> String {
    let base = base_url(server_url);
    if let Some(rest) = base.strip_prefix("https://") {
        format!("wss://{rest}/api/ws")
    } else if let Some(rest) = base.strip_prefix("http://") {
        format!("ws://{rest}/api/ws")
    } else {
        format!("ws://{base}/api/ws")
    }
}

#[cfg(test)]
mod tests {
    use super::ws_url;

    #[test]
    fn ws_url_follows_the_scheme_of_the_server_address() {
        assert_eq!(ws_url("http://1.2.3.4:8787"), "ws://1.2.3.4:8787/api/ws");
        assert_eq!(ws_url(" https://example.com/api/sync "), "wss://example.com/api/ws");
    }
}

pub fn start(app: AppHandle) {
    std::thread::spawn(move || {
        let mut delay = RETRY_MIN;
        loop {
            let (url, token) = {
                let state = app.state::<AppState>();
                let s = state.settings.lock().unwrap();
                (s.server_url.clone(), s.sync_token.clone())
            };
            if url.trim().is_empty() || token.is_empty() {
                std::thread::sleep(Duration::from_secs(5));
                continue;
            }
            if crate::sync::paused_in_background() {
                std::thread::sleep(Duration::from_secs(15));
                continue;
            }
            match session(&app, &url, &token, &mut delay) {
                Ok(()) => {}
                Err(e) => eprintln!("realtime: {e}"),
            }
            std::thread::sleep(delay);
            delay = (delay * 2).min(RETRY_MAX);
        }
    });
}

/// One connection. Returns when it drops or the account changes.
fn session(app: &AppHandle, url: &str, token: &str, delay: &mut Duration) -> Result<(), String> {
    let mut request = ws_url(url).into_client_request().map_err(|e| e.to_string())?;
    request
        .headers_mut()
        .insert("Authorization", format!("Bearer {token}").parse().map_err(|_| "bad token".to_string())?);
    let (mut socket, _) = tungstenite::connect(request).map_err(|e| e.to_string())?;
    let timeout = Some(READ_TICK);
    match socket.get_mut() {
        MaybeTlsStream::Plain(s) => s.set_read_timeout(timeout),
        MaybeTlsStream::Rustls(s) => s.get_mut().set_read_timeout(timeout),
        _ => Ok(()),
    }
    .map_err(|e| e.to_string())?;

    *delay = RETRY_MIN;
    eprintln!("realtime: connected to {}", ws_url(url));
    // Catch up with whatever changed while the link was down (or the PC slept).
    if let Err(e) = run_once(app) {
        eprintln!("sync failed: {e}");
    }

    let mut last_seen = Instant::now();
    loop {
        match socket.read() {
            Ok(Message::Text(text)) => {
                last_seen = Instant::now();
                eprintln!("realtime: event {}", text.as_str());
                notify(app, text.as_str());
            }
            Ok(Message::Close(_)) => return Ok(()),
            Ok(_) => last_seen = Instant::now(),
            Err(Error::Io(e)) if matches!(e.kind(), io::ErrorKind::WouldBlock | io::ErrorKind::TimedOut) => {
                if last_seen.elapsed() > SILENCE_LIMIT {
                    return Err("no pings from the server".into());
                }
                // App left the screen: close the socket so the radio can sleep.
                if crate::sync::paused_in_background() {
                    return Ok(());
                }
                let state = app.state::<AppState>();
                let s = state.settings.lock().unwrap();
                if s.sync_token != token || s.server_url != url {
                    return Ok(());
                }
            }
            Err(Error::ConnectionClosed | Error::AlreadyClosed) => return Ok(()),
            Err(e) => return Err(e.to_string()),
        }
    }
}

fn notify(app: &AppHandle, kind: &str) {
    if matches!(kind, "days" | "all") {
        if let Err(e) = run_once(app) {
            eprintln!("sync failed: {e}");
        }
    }
    if matches!(kind, "media" | "all") {
        let _ = app.emit("media-changed", ());
    }
}
