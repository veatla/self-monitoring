//! Client side of the sync protocol (see `server/`). Whole-day documents are
//! pushed when dirty and everything newer than `cursor` is pulled.

use crate::db::{Db, DayRecord, HealthRecord, StepsRecord};
use crate::settings::Settings;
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
    steps: &'a [StepsRecord],
    health: &'a [HealthRecord],
}

#[derive(Deserialize)]
struct SyncResponse {
    cursor: i64,
    days: Vec<DayRecord>,
    steps: Vec<StepsRecord>,
    /// Absent in answers from servers that predate health metrics.
    #[serde(default)]
    health: Vec<HealthRecord>,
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

/// Server address without a trailing slash. A pasted endpoint such as
/// `http://host/api/sync` is reduced to `http://host`.
pub(crate) fn base_url(url: &str) -> String {
    let mut base = url.trim().trim_end_matches('/');
    for suffix in ["/api/sync", "/api/login", "/api/register", "/api"] {
        if let Some(stripped) = base.strip_suffix(suffix) {
            base = stripped;
            break;
        }
    }
    base.to_string()
}

#[cfg(test)]
mod tests {
    use super::base_url;

    #[test]
    fn base_url_accepts_plain_and_pasted_endpoint_addresses() {
        assert_eq!(base_url("http://1.2.3.4"), "http://1.2.3.4");
        assert_eq!(base_url(" https://example.com/ "), "https://example.com");
        assert_eq!(base_url("http://204.168.245.42/api/sync"), "http://204.168.245.42");
        assert_eq!(base_url("https://example.com/api/"), "https://example.com");
        assert_eq!(base_url("https://example.com/sub/api/sync"), "https://example.com/sub");
    }
}

pub(crate) fn describe(err: ureq::Error) -> String {
    match err {
        ureq::Error::Status(401, _) => "Неверный логин, пароль или токен".into(),
        ureq::Error::Status(409, _) => "Такой пользователь уже существует".into(),
        ureq::Error::Status(403, _) => "Регистрация на сервере отключена".into(),
        ureq::Error::Status(404, _) => "Файл не найден на сервере".into(),
        ureq::Error::Status(429, resp) => match resp.header("retry-after").and_then(|s| s.parse::<u64>().ok()) {
            Some(secs) => format!("Слишком много неудачных попыток входа, подождите {} мин.", secs.div_ceil(60)),
            None => "Слишком много неудачных попыток входа, попробуйте позже".into(),
        },
        ureq::Error::Status(502, _) => "Хранилище медиа не удалило файл, попробуйте ещё раз".into(),
        ureq::Error::Status(503, _) => "На сервере не настроено хранилище медиа (B2)".into(),
        ureq::Error::Status(code, _) => format!("Сервер ответил кодом {code}"),
        other => format!("Нет связи с сервером: {other}"),
    }
}

/// Logs in or registers, stores the token in settings and starts a first sync.
pub fn authenticate(
    app: &AppHandle,
    username: &str,
    password: &str,
    register: bool,
) -> Result<(), String> {
    let base = base_url(crate::settings::SERVER_URL);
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

/// One push + pull round against the server in `settings`. Does nothing when
/// sync is not configured. Returns `Ok(false)` in that case and `Ok(true)` after
/// a successful round.
pub fn run(db: &Db, settings: &Settings) -> Result<bool, String> {
    run_with_timeout(db, settings, Duration::from_secs(30))
}

fn run_with_timeout(db: &Db, settings: &Settings, timeout: Duration) -> Result<bool, String> {
    let url = base_url(&settings.server_url);
    let token = settings.sync_token.clone();
    if url.is_empty() || token.is_empty() {
        return Ok(false);
    }

    let dirty_days = db.dirty_days();
    let dirty_steps = db.dirty_steps();
    let dirty_health = db.dirty_health();
    let cursor = db.get_meta(CURSOR_KEY).and_then(|v| v.parse().ok()).unwrap_or(0);
    let resp: SyncResponse = ureq::post(&format!("{url}/api/sync"))
        .timeout(timeout)
        .set("Authorization", &format!("Bearer {token}"))
        .send_json(SyncRequest { cursor, days: &dirty_days, steps: &dirty_steps, health: &dirty_health })
        .map_err(describe)?
        .into_json()
        .map_err(|e| e.to_string())?;

    for d in &dirty_days {
        db.mark_clean(&d.date, d.updated_at);
    }
    for s in &dirty_steps {
        db.mark_steps_clean(&s.date, s.updated_at);
    }
    for h in &dirty_health {
        db.mark_health_clean(&h.date, h.updated_at);
    }
    for d in &resp.days {
        db.apply_remote_day(d);
    }
    for h in &resp.health {
        db.apply_remote_health(h);
    }
    for s in &resp.steps {
        db.apply_remote_steps(s);
    }
    db.set_meta(CURSOR_KEY, &resp.cursor.to_string());
    Ok(true)
}

/// App-level round: serialized, and tells the UI to refresh afterwards.
pub fn run_once(app: &AppHandle) -> Result<(), String> {
    let state = app.state::<AppState>();
    let Ok(_guard) = state.sync_lock.try_lock() else { return Ok(()) };
    let settings = state.settings.lock().unwrap().clone();
    if run(&state.db, &settings)? {
        let _ = app.emit("synced", ());
    }
    Ok(())
}

/// Sync right before deciding whether to cover the screen, so a day finished on
/// another device is known. Waits for a round already in progress and gives up
/// after a few seconds when the server is unreachable (the local state is used).
#[cfg_attr(not(desktop), allow(dead_code))]
pub fn refresh_before_show(app: &AppHandle) {
    const BUDGET: Duration = Duration::from_secs(6);
    let state = app.state::<AppState>();
    let started = std::time::Instant::now();
    let _guard = loop {
        if let Ok(g) = state.sync_lock.try_lock() {
            break g;
        }
        if started.elapsed() > BUDGET {
            return;
        }
        std::thread::sleep(Duration::from_millis(100));
    };
    let settings = state.settings.lock().unwrap().clone();
    let left = BUDGET.saturating_sub(started.elapsed()).max(Duration::from_secs(1));
    match run_with_timeout(&state.db, &settings, left) {
        Ok(true) => {
            let _ = app.emit("synced", ());
        }
        Ok(false) => {}
        Err(e) => eprintln!("sync before show failed: {e}"),
    }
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

/// On the phone the background network traffic stops while the app is not on screen
/// (a socket with pings and a poll every few minutes keep the radio awake and drain
/// the battery). Opening the app syncs at once; `ReportWorker` sends the day report.
pub(crate) fn paused_in_background() -> bool {
    #[cfg(target_os = "android")]
    {
        !crate::android_bridge::is_foreground()
    }
    #[cfg(not(target_os = "android"))]
    {
        false
    }
}

pub fn start(app: AppHandle) {
    crate::realtime::start(app.clone());
    std::thread::spawn(move || {
        loop {
            if paused_in_background() {
                std::thread::sleep(Duration::from_secs(15));
                continue;
            }
            if let Err(e) = run_once(&app) {
                eprintln!("sync failed: {e}");
            }
            std::thread::sleep(INTERVAL);
        }
    });
}
