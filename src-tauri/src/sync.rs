//! Client side of the sync protocol (see `server/`). Whole-day documents are
//! pushed when dirty and everything newer than `cursor` is pulled.

use crate::db::{DayRecord, StepsRecord};
use crate::state::AppState;
use serde::{Deserialize, Serialize};
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};

const CURSOR_KEY: &str = "sync_cursor";
const INTERVAL: Duration = Duration::from_secs(300);

#[derive(Serialize)]
struct SyncRequest<'a> {
    cursor: i64,
    days: &'a [DayRecord],
    steps: Vec<StepsRecord>,
}

#[derive(Deserialize)]
struct SyncResponse {
    cursor: i64,
    days: Vec<DayRecord>,
    steps: Vec<StepsRecord>,
}

#[derive(Serialize)]
struct Credentials<'a> {
    username: &'a str,
    password: &'a str,
}

#[derive(Deserialize)]
struct TokenResponse {
    token: String,
}

fn base_url(url: &str) -> String {
    url.trim().trim_end_matches('/').to_string()
}

fn describe(err: ureq::Error) -> String {
    match err {
        ureq::Error::Status(401, _) => "Неверный логин, пароль или токен".into(),
        ureq::Error::Status(409, _) => "Такой пользователь уже существует".into(),
        ureq::Error::Status(403, _) => "Регистрация на сервере отключена".into(),
        ureq::Error::Status(code, _) => format!("Сервер ответил кодом {code}"),
        other => format!("Нет связи с сервером: {other}"),
    }
}

/// Logs in or registers, stores the token in settings and starts a first sync.
pub fn authenticate(
    app: &AppHandle,
    server_url: &str,
    username: &str,
    password: &str,
    register: bool,
) -> Result<(), String> {
    let base = base_url(server_url);
    if base.is_empty() || username.trim().is_empty() || password.is_empty() {
        return Err("Заполните адрес сервера, логин и пароль".into());
    }
    let path = if register { "register" } else { "login" };
    let resp: TokenResponse = ureq::post(&format!("{base}/api/{path}"))
        .timeout(Duration::from_secs(15))
        .send_json(Credentials { username: username.trim(), password })
        .map_err(describe)?
        .into_json()
        .map_err(|e| e.to_string())?;

    let state = app.state::<AppState>();
    {
        let mut s = state.settings.lock().unwrap();
        s.server_url = base;
        s.sync_username = username.trim().to_string();
        s.sync_token = resp.token;
    }
    state.save();
    state.db.set_meta(CURSOR_KEY, "0");
    spawn(app);
    Ok(())
}

pub fn logout(app: &AppHandle) {
    let state = app.state::<AppState>();
    state.settings.lock().unwrap().sync_token.clear();
    state.save();
}

/// One push + pull round. Does nothing when sync is not configured.
pub fn run_once(app: &AppHandle) -> Result<(), String> {
    let state = app.state::<AppState>();
    let Ok(_guard) = state.sync_lock.try_lock() else { return Ok(()) };
    let (url, token) = {
        let s = state.settings.lock().unwrap();
        (base_url(&s.server_url), s.sync_token.clone())
    };
    if url.is_empty() || token.is_empty() {
        return Ok(());
    }

    let dirty = state.db.dirty_days();
    let cursor = state.db.get_meta(CURSOR_KEY).and_then(|v| v.parse().ok()).unwrap_or(0);
    let resp: SyncResponse = ureq::post(&format!("{url}/api/sync"))
        .timeout(Duration::from_secs(30))
        .set("Authorization", &format!("Bearer {token}"))
        .send_json(SyncRequest { cursor, days: &dirty, steps: vec![] })
        .map_err(describe)?
        .into_json()
        .map_err(|e| e.to_string())?;

    for d in &dirty {
        state.db.mark_clean(&d.date, d.updated_at);
    }
    for d in &resp.days {
        state.db.apply_remote_day(d);
    }
    for s in &resp.steps {
        state.db.apply_remote_steps(s);
    }
    state.db.set_meta(CURSOR_KEY, &resp.cursor.to_string());
    let _ = app.emit("synced", ());
    Ok(())
}

/// Fire-and-forget sync after a local change.
pub fn spawn(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        if let Err(e) = run_once(&app) {
            eprintln!("sync failed: {e}");
        }
    });
}

pub fn start(app: AppHandle) {
    std::thread::spawn(move || {
        loop {
            if let Err(e) = run_once(&app) {
                eprintln!("sync failed: {e}");
            }
            std::thread::sleep(INTERVAL);
        }
    });
}
