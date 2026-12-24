//! Sync server for control-myself. Documents are whole days and step counts,
//! merged last-write-wins by the client-provided `updated_at`.

use argon2::password_hash::{PasswordHash, PasswordHasher, PasswordVerifier, SaltString, rand_core::OsRng};
use argon2::Argon2;
use axum::extract::State;
use axum::http::{HeaderMap, StatusCode, header};
use axum::response::{IntoResponse, Response};
use axum::routing::post;
use axum::{Json, Router};
use rand::Rng;
use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::sync::{Arc, Mutex};

mod hub;
pub mod releases;
mod limiter;
mod media;
pub mod s3;

pub struct AppState {
    conn: Mutex<Connection>,
    allow_registration: bool,
    /// Media storage; the gallery endpoints answer 503 while this is `None`.
    s3: Option<s3::S3Config>,
    /// Signs preview URLs.
    thumb_secret: Vec<u8>,
    /// Limits how many previews are generated at once.
    gate: tokio::sync::Semaphore,
    /// Tells connected devices of a user that something changed.
    hub: hub::Hub,
    /// Refuses logins for a while after repeated wrong passwords.
    logins: limiter::LoginLimiter,
}

pub type Shared = Arc<AppState>;

impl AppState {
    pub fn new(conn: Connection, allow_registration: bool) -> rusqlite::Result<Shared> {
        Self::with_storage(conn, allow_registration, None)
    }

    pub fn with_storage(conn: Connection, allow_registration: bool, s3: Option<s3::S3Config>) -> rusqlite::Result<Shared> {
        let thumb_secret = media::migrate(&conn)?;
        conn.execute_batch(
            "CREATE TABLE IF NOT EXISTS users (
                id INTEGER PRIMARY KEY,
                username TEXT NOT NULL UNIQUE COLLATE NOCASE,
                password_hash TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS tokens (
                token TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id)
            );
            CREATE TABLE IF NOT EXISTS days (
                user_id INTEGER NOT NULL,
                date TEXT NOT NULL,
                status TEXT NOT NULL,
                weight_kg REAL,
                comment TEXT NOT NULL DEFAULT '',
                tasks TEXT NOT NULL DEFAULT '[]',
                updated_at INTEGER NOT NULL,
                seq INTEGER NOT NULL,
                PRIMARY KEY (user_id, date)
            );
            CREATE TABLE IF NOT EXISTS steps (
                user_id INTEGER NOT NULL,
                date TEXT NOT NULL,
                steps INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                seq INTEGER NOT NULL,
                PRIMARY KEY (user_id, date)
            );
            CREATE TABLE IF NOT EXISTS health (
                user_id INTEGER NOT NULL,
                date TEXT NOT NULL,
                data TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                seq INTEGER NOT NULL,
                PRIMARY KEY (user_id, date)
            );
            CREATE TABLE IF NOT EXISTS counter (id INTEGER PRIMARY KEY CHECK (id = 1), value INTEGER NOT NULL);
            INSERT OR IGNORE INTO counter (id, value) VALUES (1, 0);",
        )?;
        hash_stored_tokens(&conn)?;
        Ok(Arc::new(Self { conn: Mutex::new(conn), allow_registration, s3, thumb_secret, gate: tokio::sync::Semaphore::new(2), hub: hub::Hub::default(), logins: limiter::LoginLimiter::default() }))
    }
}

pub fn router(state: Shared) -> Router {
    Router::new()
        .route("/api/register", post(register))
        .route("/api/login", post(login))
        .route("/api/logout", post(logout))
        .route("/api/sync", post(sync))
        .route("/api/ws", axum::routing::get(hub::ws))
        .route("/api/media/init", post(media::init))
        .route("/api/media/complete", post(media::complete))
        .route("/api/media/list", post(media::list))
        .route("/api/media/albums", post(media::albums))
        .route("/api/media/thumb/{id}", axum::routing::get(media::thumb))
        .route("/api/media/delete", post(media::delete))
        .with_state(state)
}

#[derive(Deserialize)]
struct Credentials {
    username: String,
    password: String,
}

#[derive(Serialize)]
struct TokenResponse {
    token: String,
}

fn new_token() -> String {
    let bytes: [u8; 32] = rand::thread_rng().r#gen();
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

/// Only the hash of a token is stored, so a copy of the database does not give
/// access to the accounts. Tokens are 256 random bits: a fast hash is enough.
fn token_hash(token: &str) -> String {
    Sha256::digest(token.as_bytes()).iter().map(|b| format!("{b:02x}")).collect()
}

/// Replaces tokens that older versions stored as is, so devices stay logged in.
/// Runs once: the mark in `meta` is written in the same transaction.
fn hash_stored_tokens(conn: &Connection) -> rusqlite::Result<()> {
    let tx = conn.unchecked_transaction()?;
    if tx.execute("INSERT OR IGNORE INTO meta (key, value) VALUES ('tokens_hashed', '1')", [])? == 1 {
        let tokens: Vec<String> = tx
            .prepare("SELECT token FROM tokens")?
            .query_map([], |r| r.get(0))?
            .collect::<rusqlite::Result<_>>()?;
        for token in tokens {
            tx.execute("UPDATE tokens SET token = ?2 WHERE token = ?1", params![token, token_hash(&token)])?;
        }
    }
    tx.commit()
}

fn issue_token(conn: &Connection, user_id: i64) -> Result<String, StatusCode> {
    let token = new_token();
    conn.execute("INSERT INTO tokens (token, user_id) VALUES (?1, ?2)", params![token_hash(&token), user_id])
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    Ok(token)
}

async fn register(State(st): State<Shared>, Json(c): Json<Credentials>) -> Result<Json<TokenResponse>, StatusCode> {
    if !st.allow_registration {
        return Err(StatusCode::FORBIDDEN);
    }
    let username = c.username.trim();
    if !(3..=32).contains(&username.chars().count()) || c.password.chars().count() < 8 {
        return Err(StatusCode::BAD_REQUEST);
    }
    let salt = SaltString::generate(&mut OsRng);
    let hash = Argon2::default()
        .hash_password(c.password.as_bytes(), &salt)
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?
        .to_string();

    let conn = st.conn.lock().unwrap();
    match conn.execute(
        "INSERT INTO users (username, password_hash) VALUES (?1, ?2)",
        params![username, hash],
    ) {
        Ok(_) => {}
        Err(rusqlite::Error::SqliteFailure(e, _)) if e.code == rusqlite::ErrorCode::ConstraintViolation => {
            return Err(StatusCode::CONFLICT);
        }
        Err(_) => return Err(StatusCode::INTERNAL_SERVER_ERROR),
    }
    let token = issue_token(&conn, conn.last_insert_rowid())?;
    Ok(Json(TokenResponse { token }))
}

/// Hash checked when the username does not exist, so the answer takes as long as
/// for a real account and does not reveal which names are taken.
static DUMMY_HASH: std::sync::LazyLock<String> = std::sync::LazyLock::new(|| {
    Argon2::default()
        .hash_password(b"not a real password", &SaltString::generate(&mut OsRng))
        .expect("argon2 hashes a constant")
        .to_string()
});

async fn login(State(st): State<Shared>, Json(c): Json<Credentials>) -> Response {
    let username = c.username.trim();
    // The limiter key folds case exactly like NOCASE in SQLite (ASCII only).
    // Folding more would give two accounts one key, and logging into one of them
    // would reset the guessing counter of the other.
    let name = username.to_ascii_lowercase();
    if let Err(wait) = st.logins.begin(&name) {
        let secs = wait.as_secs().max(1).to_string();
        return (StatusCode::TOO_MANY_REQUESTS, [(header::RETRY_AFTER, secs)]).into_response();
    }
    let row: Option<(i64, String)> = {
        let conn = st.conn.lock().unwrap();
        match conn
            .query_row("SELECT id, password_hash FROM users WHERE username = ?1", params![username], |r| {
                Ok((r.get(0)?, r.get(1)?))
            })
            .optional()
        {
            Ok(r) => r,
            Err(_) => return StatusCode::INTERNAL_SERVER_ERROR.into_response(),
        }
    };
    // Argon2 takes tens of milliseconds: off the async threads and without the
    // database lock, so login attempts do not stall sync for everyone.
    let hash = row.as_ref().map_or_else(|| DUMMY_HASH.clone(), |(_, h)| h.clone());
    let password = c.password;
    let verified = tokio::task::spawn_blocking(move || {
        PasswordHash::new(&hash).is_ok_and(|p| Argon2::default().verify_password(password.as_bytes(), &p).is_ok())
    })
    .await
    .unwrap_or(false);
    let Some((id, _)) = row.filter(|_| verified) else {
        return StatusCode::UNAUTHORIZED.into_response();
    };
    st.logins.success(&name);
    let conn = st.conn.lock().unwrap();
    match issue_token(&conn, id) {
        Ok(token) => Json(TokenResponse { token }).into_response(),
        Err(s) => s.into_response(),
    }
}

/// Revokes the token the request was made with.
async fn logout(State(st): State<Shared>, headers: HeaderMap) -> Result<StatusCode, StatusCode> {
    let token = bearer(&headers)?;
    st.conn
        .lock()
        .unwrap()
        .execute("DELETE FROM tokens WHERE token = ?1", params![token_hash(token)])
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Serialize, Deserialize, Clone)]
struct DayDoc {
    date: String,
    status: String,
    weight_kg: Option<f64>,
    #[serde(default)]
    comment: String,
    #[serde(default)]
    tasks: serde_json::Value,
    updated_at: i64,
}

#[derive(Serialize, Deserialize, Clone)]
struct StepsDoc {
    date: String,
    steps: i64,
    updated_at: i64,
}

/// Daily health metrics from the phone as a JSON object (see `HealthRecord` in the client).
#[derive(Serialize, Deserialize, Clone)]
struct HealthDoc {
    date: String,
    data: serde_json::Value,
    updated_at: i64,
}

/// Upper bound for one day of metrics; a day with many workouts is a few KB.
const MAX_HEALTH_BYTES: usize = 64 * 1024;

#[derive(Deserialize)]
struct SyncRequest {
    cursor: i64,
    #[serde(default)]
    days: Vec<DayDoc>,
    #[serde(default)]
    steps: Vec<StepsDoc>,
    #[serde(default)]
    health: Vec<HealthDoc>,
}

#[derive(Serialize)]
struct SyncResponse {
    cursor: i64,
    days: Vec<DayDoc>,
    steps: Vec<StepsDoc>,
    health: Vec<HealthDoc>,
}

fn valid_date(d: &str) -> bool {
    let b = d.as_bytes();
    b.len() == 10
        && b.iter().enumerate().all(|(i, c)| if i == 4 || i == 7 { *c == b'-' } else { c.is_ascii_digit() })
}

fn bearer(headers: &HeaderMap) -> Result<&str, StatusCode> {
    headers
        .get("authorization")
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Bearer "))
        .ok_or(StatusCode::UNAUTHORIZED)
}

fn user_from_token(conn: &Connection, headers: &HeaderMap) -> Result<i64, StatusCode> {
    let token = bearer(headers)?;
    conn.query_row("SELECT user_id FROM tokens WHERE token = ?1", params![token_hash(token)], |r| r.get(0))
        .optional()
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?
        .ok_or(StatusCode::UNAUTHORIZED)
}

fn next_seq(conn: &Connection) -> rusqlite::Result<i64> {
    conn.query_row("UPDATE counter SET value = value + 1 WHERE id = 1 RETURNING value", [], |r| r.get(0))
}

async fn sync(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<SyncRequest>,
) -> Result<Json<SyncResponse>, StatusCode> {
    let mut conn = st.conn.lock().unwrap();
    let user = user_from_token(&conn, &headers)?;

    if req.days.iter().any(|d| !valid_date(&d.date) || !matches!(d.status.as_str(), "pending" | "done" | "skipped"))
        || req.steps.iter().any(|s| !valid_date(&s.date) || s.steps < 0)
        || req.health.iter().any(|h| {
            !valid_date(&h.date) || !h.data.is_object() || h.data.to_string().len() > MAX_HEALTH_BYTES
        })
    {
        return Err(StatusCode::BAD_REQUEST);
    }

    let tx = conn.transaction().map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    let mut wrote = false;
    let internal = |_| StatusCode::INTERNAL_SERVER_ERROR;

    for d in &req.days {
        let existing: Option<i64> = tx
            .query_row("SELECT updated_at FROM days WHERE user_id = ?1 AND date = ?2", params![user, d.date], |r| r.get(0))
            .optional()
            .map_err(internal)?;
        if existing.is_some_and(|e| e >= d.updated_at) {
            continue;
        }
        let seq = next_seq(&tx).map_err(internal)?;
        tx.execute(
            "INSERT INTO days (user_id, date, status, weight_kg, comment, tasks, updated_at, seq)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
             ON CONFLICT(user_id, date) DO UPDATE SET status = ?3, weight_kg = ?4, comment = ?5,
                tasks = ?6, updated_at = ?7, seq = ?8",
            params![user, d.date, d.status, d.weight_kg, d.comment, d.tasks.to_string(), d.updated_at, seq],
        )
        .map_err(internal)?;
        wrote = true;
    }
    for s in &req.steps {
        let existing: Option<i64> = tx
            .query_row("SELECT updated_at FROM steps WHERE user_id = ?1 AND date = ?2", params![user, s.date], |r| r.get(0))
            .optional()
            .map_err(internal)?;
        if existing.is_some_and(|e| e >= s.updated_at) {
            continue;
        }
        let seq = next_seq(&tx).map_err(internal)?;
        tx.execute(
            "INSERT INTO steps (user_id, date, steps, updated_at, seq) VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(user_id, date) DO UPDATE SET steps = ?3, updated_at = ?4, seq = ?5",
            params![user, s.date, s.steps, s.updated_at, seq],
        )
        .map_err(internal)?;
        wrote = true;
    }
    for h in &req.health {
        let existing: Option<i64> = tx
            .query_row("SELECT updated_at FROM health WHERE user_id = ?1 AND date = ?2", params![user, h.date], |r| r.get(0))
            .optional()
            .map_err(internal)?;
        if existing.is_some_and(|e| e >= h.updated_at) {
            continue;
        }
        let seq = next_seq(&tx).map_err(internal)?;
        tx.execute(
            "INSERT INTO health (user_id, date, data, updated_at, seq) VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(user_id, date) DO UPDATE SET data = ?3, updated_at = ?4, seq = ?5",
            params![user, h.date, h.data.to_string(), h.updated_at, seq],
        )
        .map_err(internal)?;
        wrote = true;
    }

    let mut cursor = req.cursor;
    let days: Vec<(i64, DayDoc)> = tx
        .prepare(
            "SELECT seq, date, status, weight_kg, comment, tasks, updated_at FROM days
             WHERE user_id = ?1 AND seq > ?2 ORDER BY seq",
        )
        .and_then(|mut st| {
            st.query_map(params![user, req.cursor], |r| {
                let tasks: String = r.get(5)?;
                Ok((
                    r.get(0)?,
                    DayDoc {
                        date: r.get(1)?,
                        status: r.get(2)?,
                        weight_kg: r.get(3)?,
                        comment: r.get(4)?,
                        tasks: serde_json::from_str(&tasks).unwrap_or(serde_json::Value::Array(vec![])),
                        updated_at: r.get(6)?,
                    },
                ))
            })?
            .collect()
        })
        .map_err(internal)?;
    let steps: Vec<(i64, StepsDoc)> = tx
        .prepare("SELECT seq, date, steps, updated_at FROM steps WHERE user_id = ?1 AND seq > ?2 ORDER BY seq")
        .and_then(|mut st| {
            st.query_map(params![user, req.cursor], |r| {
                Ok((r.get(0)?, StepsDoc { date: r.get(1)?, steps: r.get(2)?, updated_at: r.get(3)? }))
            })?
            .collect()
        })
        .map_err(internal)?;
    let health: Vec<(i64, HealthDoc)> = tx
        .prepare("SELECT seq, date, data, updated_at FROM health WHERE user_id = ?1 AND seq > ?2 ORDER BY seq")
        .and_then(|mut st| {
            st.query_map(params![user, req.cursor], |r| {
                let data: String = r.get(2)?;
                Ok((
                    r.get(0)?,
                    HealthDoc {
                        date: r.get(1)?,
                        data: serde_json::from_str(&data).unwrap_or(serde_json::Value::Null),
                        updated_at: r.get(3)?,
                    },
                ))
            })?
            .collect()
        })
        .map_err(internal)?;
    tx.commit().map_err(internal)?;
    if wrote {
        st.hub.notify(user, hub::DAYS);
    }

    cursor = days
        .iter()
        .map(|(s, _)| *s)
        .chain(steps.iter().map(|(s, _)| *s))
        .chain(health.iter().map(|(s, _)| *s))
        .fold(cursor, i64::max);
    Ok(Json(SyncResponse {
        cursor,
        days: days.into_iter().map(|(_, d)| d).collect(),
        steps: steps.into_iter().map(|(_, s)| s).collect(),
        health: health.into_iter().map(|(_, h)| h).collect(),
    }))
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::Body;
    use axum::http::Request;
    use http_body_util::BodyExt;
    use tower::ServiceExt;

    fn app(allow: bool) -> Router {
        router(AppState::new(Connection::open_in_memory().unwrap(), allow).unwrap())
    }

    async fn call(app: &Router, path: &str, token: Option<&str>, body: serde_json::Value) -> (StatusCode, serde_json::Value) {
        let mut req = Request::post(path).header("content-type", "application/json");
        if let Some(t) = token {
            req = req.header("authorization", format!("Bearer {t}"));
        }
        let resp = app.clone().oneshot(req.body(Body::from(body.to_string())).unwrap()).await.unwrap();
        let status = resp.status();
        let bytes = resp.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&bytes).unwrap_or(serde_json::Value::Null))
    }

    fn creds(u: &str, p: &str) -> serde_json::Value {
        serde_json::json!({"username": u, "password": p})
    }

    fn day(date: &str, status: &str, updated_at: i64) -> serde_json::Value {
        serde_json::json!({"date": date, "status": status, "weight_kg": 80.0, "comment": "", "tasks": [], "updated_at": updated_at})
    }

    #[tokio::test]
    async fn register_login_and_duplicate() {
        let app = app(true);
        let (s, v) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        assert_eq!(s, StatusCode::OK);
        assert!(v["token"].as_str().unwrap().len() == 64);
        let (s, _) = call(&app, "/api/register", None, creds("ALICE", "password1")).await;
        assert_eq!(s, StatusCode::CONFLICT);
        let (s, _) = call(&app, "/api/login", None, creds("alice", "wrong-pass")).await;
        assert_eq!(s, StatusCode::UNAUTHORIZED);
        let (s, _) = call(&app, "/api/login", None, creds("alice", "password1")).await;
        assert_eq!(s, StatusCode::OK);
    }

    #[tokio::test]
    async fn login_is_locked_after_repeated_wrong_passwords() {
        let app = app(true);
        call(&app, "/api/register", None, creds("alice", "password1")).await;
        // A correct login in between resets the counter.
        for _ in 0..4 {
            let (s, _) = call(&app, "/api/login", None, creds("alice", "wrong-pass")).await;
            assert_eq!(s, StatusCode::UNAUTHORIZED);
        }
        let (s, _) = call(&app, "/api/login", None, creds("alice", "password1")).await;
        assert_eq!(s, StatusCode::OK);

        for _ in 0..5 {
            let (s, _) = call(&app, "/api/login", None, creds("Alice", "wrong-pass")).await;
            assert_eq!(s, StatusCode::UNAUTHORIZED);
        }
        // Locked now, even with the right password and another letter case.
        let (s, _) = call(&app, "/api/login", None, creds("ALICE", "password1")).await;
        assert_eq!(s, StatusCode::TOO_MANY_REQUESTS);
        // Unknown names answer 401 like wrong passwords.
        let (s, _) = call(&app, "/api/login", None, creds("nobody", "password1")).await;
        assert_eq!(s, StatusCode::UNAUTHORIZED);
    }

    #[tokio::test]
    async fn registration_can_be_disabled_and_validates_input() {
        let (s, _) = call(&app(false), "/api/register", None, creds("alice", "password1")).await;
        assert_eq!(s, StatusCode::FORBIDDEN);
        let (s, _) = call(&app(true), "/api/register", None, creds("al", "password1")).await;
        assert_eq!(s, StatusCode::BAD_REQUEST);
        let (s, _) = call(&app(true), "/api/register", None, creds("alice", "short")).await;
        assert_eq!(s, StatusCode::BAD_REQUEST);
    }

    #[tokio::test]
    async fn logout_revokes_only_its_own_token() {
        let app = app(true);
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let (_, b) = call(&app, "/api/login", None, creds("alice", "password1")).await;
        let pull = serde_json::json!({"cursor": 0});

        let (s, _) = call(&app, "/api/logout", a["token"].as_str(), serde_json::json!({})).await;
        assert_eq!(s, StatusCode::NO_CONTENT);
        let (s, _) = call(&app, "/api/sync", a["token"].as_str(), pull.clone()).await;
        assert_eq!(s, StatusCode::UNAUTHORIZED);
        let (s, _) = call(&app, "/api/sync", b["token"].as_str(), pull).await;
        assert_eq!(s, StatusCode::OK);
    }

    #[test]
    fn plain_tokens_of_older_versions_are_hashed_once() {
        let st = AppState::new(Connection::open_in_memory().unwrap(), true).unwrap();
        let conn = st.conn.lock().unwrap();
        // As left by a version that stored tokens as is.
        conn.execute_batch("DELETE FROM meta WHERE key = 'tokens_hashed'; INSERT INTO users VALUES (7, 'old', 'x'); INSERT INTO tokens VALUES ('plain', 7);").unwrap();
        let mut headers = HeaderMap::new();
        headers.insert("authorization", "Bearer plain".parse().unwrap());

        for _ in 0..2 {
            hash_stored_tokens(&conn).unwrap();
            assert_eq!(user_from_token(&conn, &headers), Ok(7));
        }
        let stored: String = conn.query_row("SELECT token FROM tokens", [], |r| r.get(0)).unwrap();
        assert_eq!(stored, token_hash("plain"));
    }

    #[tokio::test]
    async fn a_lookalike_account_does_not_reset_the_lockout() {
        let app = app(true);
        call(&app, "/api/register", None, creds("mike", "password1")).await;
        // U+212A KELVIN SIGN: Unicode lowercases it to 'k', SQLite NOCASE does not.
        let (s, _) = call(&app, "/api/register", None, creds("mi\u{212A}e", "password2")).await;
        assert_eq!(s, StatusCode::OK);
        for _ in 0..5 {
            call(&app, "/api/login", None, creds("mike", "wrong-pass")).await;
            call(&app, "/api/login", None, creds("mi\u{212A}e", "password2")).await;
        }
        let (s, _) = call(&app, "/api/login", None, creds("mike", "wrong-pass")).await;
        assert_eq!(s, StatusCode::TOO_MANY_REQUESTS);
    }

    #[tokio::test]
    async fn sync_requires_token() {
        let (s, _) = call(&app(true), "/api/sync", None, serde_json::json!({"cursor": 0})).await;
        assert_eq!(s, StatusCode::UNAUTHORIZED);
    }

    #[tokio::test]
    async fn health_metrics_sync_newer_wins_and_non_objects_are_rejected() {
        let app = app(true);
        let (_, v) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let token = v["token"].as_str().unwrap().to_string();

        let doc = |hr: i64, at: i64| serde_json::json!({"date": "2026-01-01", "data": {"hr_avg": hr}, "updated_at": at});
        let (s, a) = call(&app, "/api/sync", Some(&token), serde_json::json!({"cursor": 0, "health": [doc(70, 10)]})).await;
        assert_eq!(s, StatusCode::OK);
        assert_eq!(a["health"][0]["data"]["hr_avg"], 70);
        let cursor = a["cursor"].as_i64().unwrap();

        // An older document does not replace the stored one.
        let (_, b) = call(&app, "/api/sync", Some(&token), serde_json::json!({"cursor": 0, "health": [doc(99, 5)]})).await;
        assert_eq!(b["health"][0]["data"]["hr_avg"], 70);
        // Nothing changed since the cursor, so nothing comes back.
        let (_, c) = call(&app, "/api/sync", Some(&token), serde_json::json!({"cursor": cursor})).await;
        assert_eq!(c["health"].as_array().unwrap().len(), 0);

        let bad = serde_json::json!({"date": "2026-01-01", "data": [1], "updated_at": 20});
        let (s, _) = call(&app, "/api/sync", Some(&token), serde_json::json!({"cursor": 0, "health": [bad]})).await;
        assert_eq!(s, StatusCode::BAD_REQUEST);
    }

    #[tokio::test]
    async fn two_devices_converge_and_newer_wins() {
        let app = app(true);
        let (_, v) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let token = v["token"].as_str().unwrap().to_string();

        // Device A pushes a day.
        let (s, a) = call(&app, "/api/sync", Some(&token), serde_json::json!({"cursor": 0, "days": [day("2026-01-01", "done", 100)]})).await;
        assert_eq!(s, StatusCode::OK);
        let cursor_a = a["cursor"].as_i64().unwrap();
        assert!(cursor_a > 0);

        // Device B (cursor 0) receives it and pushes an older edit that must lose,
        // plus phone steps for the same date.
        let (_, b) = call(
            &app,
            "/api/sync",
            Some(&token),
            serde_json::json!({"cursor": 0, "days": [day("2026-01-01", "skipped", 50)],
                "steps": [{"date": "2026-01-01", "steps": 4321, "updated_at": 1}]}),
        )
        .await;
        assert_eq!(b["days"][0]["status"], "done");
        assert_eq!(b["steps"][0]["steps"], 4321);

        // Device A pulls only what changed since its cursor: the steps, not the day.
        let (_, a2) = call(&app, "/api/sync", Some(&token), serde_json::json!({"cursor": cursor_a})).await;
        assert_eq!(a2["days"].as_array().unwrap().len(), 0);
        assert_eq!(a2["steps"].as_array().unwrap().len(), 1);
    }

    #[tokio::test]
    async fn users_do_not_see_each_other() {
        let app = app(true);
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let (_, b) = call(&app, "/api/register", None, creds("bobby", "password2")).await;
        call(&app, "/api/sync", a["token"].as_str(), serde_json::json!({"cursor": 0, "days": [day("2026-01-01", "done", 1)]})).await;
        let (_, got) = call(&app, "/api/sync", b["token"].as_str(), serde_json::json!({"cursor": 0})).await;
        assert!(got["days"].as_array().unwrap().is_empty());
    }

    #[tokio::test]
    async fn rejects_invalid_documents() {
        let app = app(true);
        let (_, v) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let (s, _) = call(&app, "/api/sync", v["token"].as_str(), serde_json::json!({"cursor": 0, "days": [day("not-a-date", "done", 1)]})).await;
        assert_eq!(s, StatusCode::BAD_REQUEST);
        let (s, _) = call(&app, "/api/sync", v["token"].as_str(), serde_json::json!({"cursor": 0, "days": [day("2026-01-01", "weird", 1)]})).await;
        assert_eq!(s, StatusCode::BAD_REQUEST);
    }

    fn media_app() -> Router {
        let s3 = s3::S3Config::new("http://127.0.0.1:1", Some("us-west-004".into()), "bkt".into(), "kid".into(), "secret".into());
        router(AppState::with_storage(Connection::open_in_memory().unwrap(), true, s3).unwrap())
    }

    #[tokio::test]
    async fn media_is_unavailable_without_storage_and_requires_a_token() {
        let app = app(true);
        let (_, v) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let body = serde_json::json!({"kind": "photo", "content_type": "image/jpeg", "size": 10, "taken_at": 1});
        let (s, _) = call(&app, "/api/media/init", v["token"].as_str(), body.clone()).await;
        assert_eq!(s, StatusCode::SERVICE_UNAVAILABLE);
        let (s, _) = call(&media_app(), "/api/media/init", None, body).await;
        assert_eq!(s, StatusCode::UNAUTHORIZED);
    }

    #[tokio::test]
    async fn media_upload_list_and_isolation() {
        let app = media_app();
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let (_, b) = call(&app, "/api/register", None, creds("bobby", "password2")).await;
        let (a, b) = (a["token"].as_str().unwrap().to_string(), b["token"].as_str().unwrap().to_string());

        let init = serde_json::json!({"kind": "video", "content_type": "video/mp4", "size": 1000, "taken_at": 5, "thumb": true});
        let (s, r) = call(&app, "/api/media/init", Some(&a), init).await;
        assert_eq!(s, StatusCode::OK);
        let id = r["id"].as_str().unwrap().to_string();
        assert!(r["upload_url"].as_str().unwrap().starts_with("http://127.0.0.1:1/bkt/1/"));
        assert!(r["thumb_upload_url"].as_str().unwrap().contains(".thumb.jpg?"));

        // Not listed until the client confirms the upload.
        let (_, l) = call(&app, "/api/media/list", Some(&a), serde_json::json!({})).await;
        assert!(l["items"].as_array().unwrap().is_empty());

        // Another user cannot confirm it.
        let (s, _) = call(&app, "/api/media/complete", Some(&b), serde_json::json!({"id": id})).await;
        assert_eq!(s, StatusCode::NOT_FOUND);
        let (s, _) = call(&app, "/api/media/complete", Some(&a), serde_json::json!({"id": id})).await;
        assert_eq!(s, StatusCode::NO_CONTENT);

        let (_, l) = call(&app, "/api/media/list", Some(&a), serde_json::json!({})).await;
        assert_eq!(l["items"][0]["id"], id.as_str());
        assert_eq!(l["items"][0]["kind"], "video");
        assert!(l["items"][0]["url"].as_str().unwrap().contains("X-Amz-Signature="));
        let (_, l) = call(&app, "/api/media/list", Some(&b), serde_json::json!({})).await;
        assert!(l["items"].as_array().unwrap().is_empty());
        let (s, _) = call(&app, "/api/media/delete", Some(&b), serde_json::json!({"id": id})).await;
        assert_eq!(s, StatusCode::NOT_FOUND);
    }

    #[tokio::test]
    async fn media_init_validates_input_and_list_paginates() {
        let app = media_app();
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let t = a["token"].as_str().unwrap().to_string();
        for bad in [
            serde_json::json!({"kind": "photo", "content_type": "video/mp4", "size": 10, "taken_at": 1}),
            serde_json::json!({"kind": "doc", "content_type": "image/jpeg", "size": 10, "taken_at": 1}),
            serde_json::json!({"kind": "photo", "content_type": "image/jpeg", "size": 0, "taken_at": 1}),
        ] {
            let (s, _) = call(&app, "/api/media/init", Some(&t), bad).await;
            assert_eq!(s, StatusCode::BAD_REQUEST);
        }
        for i in 0..3 {
            let (_, r) = call(&app, "/api/media/init", Some(&t), serde_json::json!({"kind": "photo", "content_type": "image/jpeg", "size": 10, "taken_at": i})).await;
            call(&app, "/api/media/complete", Some(&t), serde_json::json!({"id": r["id"]})).await;
        }
        let (_, p1) = call(&app, "/api/media/list", Some(&t), serde_json::json!({"limit": 2})).await;
        assert_eq!(p1["items"].as_array().unwrap().len(), 2);
        assert_eq!(p1["items"][0]["taken_at"], 2);
        let before = p1["next_before"].clone();
        assert!(before["taken_at"].is_i64());
        let (_, p2) = call(&app, "/api/media/list", Some(&t), serde_json::json!({"limit": 2, "before": before})).await;
        assert_eq!(p2["items"].as_array().unwrap().len(), 1);
        assert!(p2["next_before"].is_null());
    }

    async fn upload(app: &Router, t: &str, taken_at: i64) -> String {
        let (_, r) = call(app, "/api/media/init", Some(t), serde_json::json!({"kind": "photo", "content_type": "image/jpeg", "size": 10, "taken_at": taken_at})).await;
        call(app, "/api/media/complete", Some(t), serde_json::json!({"id": r["id"]})).await;
        r["id"].as_str().unwrap().to_string()
    }

    async fn get(app: &Router, uri: &str) -> (StatusCode, axum::http::HeaderMap, Vec<u8>) {
        let resp = app.clone().oneshot(Request::get(uri).body(Body::empty()).unwrap()).await.unwrap();
        let (status, headers) = (resp.status(), resp.headers().clone());
        (status, headers, resp.into_body().collect().await.unwrap().to_bytes().to_vec())
    }

    const DAY: i64 = 86_400_000;

    #[tokio::test]
    async fn albums_group_by_local_day_and_list_filters_by_day() {
        let app = media_app();
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let t = a["token"].as_str().unwrap().to_string();
        // 2026-01-01 23:30 UTC, 2026-01-02 00:30 UTC (the same local day at UTC+3), 2026-01-05 12:00 UTC.
        let base = 1_767_225_600_000; // 2026-01-01T00:00:00Z
        let late = base + 23 * 3_600_000 + 1_800_000;
        for ts in [late, late + 3_600_000, base + 4 * DAY + 12 * 3_600_000] {
            upload(&app, &t, ts).await;
        }

        let (_, alb) = call(&app, "/api/media/albums", Some(&t), serde_json::json!({"tz_offset_min": 180})).await;
        let days: Vec<_> = alb["albums"].as_array().unwrap().iter().map(|a| (a["day"].as_str().unwrap(), a["count"].as_i64().unwrap())).collect();
        assert_eq!(days, vec![("2026-01-05", 1), ("2026-01-02", 2)]);
        assert!(alb["albums"][0]["cover_thumb_url"].as_str().unwrap().starts_with("/api/media/thumb/"));

        // In UTC the same files fall on different days.
        let (_, utc) = call(&app, "/api/media/albums", Some(&t), serde_json::json!({"tz_offset_min": 0})).await;
        assert_eq!(utc["albums"].as_array().unwrap().len(), 3);

        let (_, one) = call(&app, "/api/media/list", Some(&t), serde_json::json!({"day": "2026-01-02", "tz_offset_min": 180})).await;
        assert_eq!(one["items"].as_array().unwrap().len(), 2);
        let (s, _) = call(&app, "/api/media/list", Some(&t), serde_json::json!({"day": "nope"})).await;
        assert_eq!(s, StatusCode::BAD_REQUEST);

        let (_, page) = call(&app, "/api/media/albums", Some(&t), serde_json::json!({"tz_offset_min": 180, "limit": 1})).await;
        assert_eq!(page["next_before"], "2026-01-05");
        let (_, rest) = call(&app, "/api/media/albums", Some(&t), serde_json::json!({"tz_offset_min": 180, "before": "2026-01-05"})).await;
        assert_eq!(rest["albums"][0]["day"], "2026-01-02");
    }

    #[tokio::test]
    async fn list_is_ordered_by_capture_time_not_upload_time() {
        let app = media_app();
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let t = a["token"].as_str().unwrap().to_string();
        upload(&app, &t, 200).await;
        upload(&app, &t, 100).await; // uploaded later but older
        upload(&app, &t, 300).await;
        let (_, l) = call(&app, "/api/media/list", Some(&t), serde_json::json!({"limit": 2})).await;
        let order: Vec<_> = l["items"].as_array().unwrap().iter().map(|i| i["taken_at"].as_i64().unwrap()).collect();
        assert_eq!(order, vec![300, 200]);
        let (_, l2) = call(&app, "/api/media/list", Some(&t), serde_json::json!({"limit": 2, "before": l["next_before"]})).await;
        assert_eq!(l2["items"][0]["taken_at"], 100);
    }

    #[tokio::test]
    async fn preview_urls_are_stable_signed_and_cacheable() {
        let app = media_app();
        let (_, a) = call(&app, "/api/register", None, creds("alice", "password1")).await;
        let t = a["token"].as_str().unwrap().to_string();
        let id = upload(&app, &t, 1).await;

        let first = call(&app, "/api/media/list", Some(&t), serde_json::json!({})).await.1["items"][0]["thumb_url"].as_str().unwrap().to_string();
        let second = call(&app, "/api/media/list", Some(&t), serde_json::json!({})).await.1["items"][0]["thumb_url"].as_str().unwrap().to_string();
        assert_eq!(first, second, "the URL must not change or the device cache never hits");

        let (s, _, _) = get(&app, &format!("/api/media/thumb/{id}?sig=00")).await;
        assert_eq!(s, StatusCode::FORBIDDEN);
        let (s, _, _) = get(&app, "/api/media/thumb/unknown?sig=zz").await;
        assert_eq!(s, StatusCode::FORBIDDEN);

        // A stored preview is served with long-lived caching headers.
        let png = {
            let mut buf = Vec::new();
            let img = image::RgbImage::from_pixel(800, 400, image::Rgb([200, 30, 30]));
            image::DynamicImage::ImageRgb8(img).write_to(&mut std::io::Cursor::new(&mut buf), image::ImageFormat::Png).unwrap();
            buf
        };
        let thumb = media::make_thumb(&png).unwrap();
        let decoded = image::load_from_memory(&thumb).unwrap();
        assert_eq!((decoded.width(), decoded.height()), (400, 200));

        // Reach into the same database through the router's state to store it.
        let st = AppState::with_storage(Connection::open_in_memory().unwrap(), true, None).unwrap();
        st.conn.lock().unwrap().execute(
            "INSERT INTO media (id, user_id, kind, content_type, size, taken_at, object_key, thumb) VALUES ('abc', 1, 'photo', 'image/jpeg', 1, 1, 'k', ?1)",
            params![thumb],
        ).unwrap();
        let router = router(st.clone());
        let ok = media::thumb_path(&st.thumb_secret, "abc");
        let (s, h, body) = get(&router, &ok).await;
        assert_eq!(s, StatusCode::OK);
        assert_eq!(h["content-type"], "image/jpeg");
        assert!(h["cache-control"].to_str().unwrap().contains("immutable"));
        assert_eq!(body, thumb);
    }
}
