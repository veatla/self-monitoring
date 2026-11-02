//! Photo and video gallery. Files live in a Backblaze B2 bucket; the server only
//! keeps an index and hands out short-lived presigned URLs, so media bytes never
//! pass through it and the bucket keys never leave it.

use super::{Shared, user_from_token};
use axum::Json;
use axum::extract::State;
use axum::http::{HeaderMap, StatusCode};
use rand::Rng;
use rusqlite::{OptionalExtension, params};
use serde::{Deserialize, Serialize};

/// Largest object a single presigned PUT can carry.
const MAX_SIZE: i64 = 5 * 1024 * 1024 * 1024;
const UPLOAD_TTL: u32 = 3600;
const VIEW_TTL: u32 = 3600;
const MAX_PAGE: i64 = 100;

pub const SCHEMA: &str = "CREATE TABLE IF NOT EXISTS media (
    n INTEGER PRIMARY KEY AUTOINCREMENT,
    id TEXT NOT NULL UNIQUE,
    user_id INTEGER NOT NULL,
    kind TEXT NOT NULL,
    content_type TEXT NOT NULL,
    size INTEGER NOT NULL,
    taken_at INTEGER NOT NULL,
    object_key TEXT NOT NULL,
    thumb_key TEXT,
    uploaded INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS media_user_n ON media (user_id, n);";

fn extension(content_type: &str) -> &'static str {
    match content_type {
        "image/jpeg" => "jpg",
        "image/png" => "png",
        "image/webp" => "webp",
        "image/heic" => "heic",
        "image/heif" => "heif",
        "image/gif" => "gif",
        "video/mp4" => "mp4",
        "video/quicktime" => "mov",
        "video/webm" => "webm",
        "video/3gpp" => "3gp",
        "video/x-matroska" => "mkv",
        _ => "bin",
    }
}

fn new_id() -> String {
    let bytes: [u8; 16] = rand::thread_rng().r#gen();
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

#[derive(Deserialize)]
pub struct InitRequest {
    kind: String,
    content_type: String,
    size: i64,
    taken_at: i64,
    /// The client sends a small JPEG preview next to the original.
    #[serde(default)]
    thumb: bool,
}

#[derive(Serialize)]
pub struct InitResponse {
    id: String,
    upload_url: String,
    thumb_upload_url: Option<String>,
}

pub async fn init(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<InitRequest>,
) -> Result<Json<InitResponse>, StatusCode> {
    let s3 = st.s3.as_ref().ok_or(StatusCode::SERVICE_UNAVAILABLE)?;
    let prefix = match req.kind.as_str() {
        "photo" => "image/",
        "video" => "video/",
        _ => return Err(StatusCode::BAD_REQUEST),
    };
    if !req.content_type.starts_with(prefix) || req.size <= 0 || req.size > MAX_SIZE {
        return Err(StatusCode::BAD_REQUEST);
    }

    let conn = st.conn.lock().unwrap();
    let user = user_from_token(&conn, &headers)?;
    let id = new_id();
    let key = format!("{user}/{id}.{}", extension(&req.content_type));
    let thumb_key = req.thumb.then(|| format!("{user}/{id}.thumb.jpg"));
    conn.execute(
        "INSERT INTO media (id, user_id, kind, content_type, size, taken_at, object_key, thumb_key)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)",
        params![id, user, req.kind, req.content_type, req.size, req.taken_at, key, thumb_key],
    )
    .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;

    Ok(Json(InitResponse {
        id,
        upload_url: s3.presign("PUT", &key, UPLOAD_TTL),
        thumb_upload_url: thumb_key.map(|k| s3.presign("PUT", &k, UPLOAD_TTL)),
    }))
}

#[derive(Deserialize)]
pub struct IdRequest {
    id: String,
}

/// The client calls this after its PUT succeeded; only then the file shows up in the list.
pub async fn complete(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<IdRequest>,
) -> Result<StatusCode, StatusCode> {
    let conn = st.conn.lock().unwrap();
    let user = user_from_token(&conn, &headers)?;
    let changed = conn
        .execute("UPDATE media SET uploaded = 1 WHERE id = ?1 AND user_id = ?2", params![req.id, user])
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    if changed == 0 { Err(StatusCode::NOT_FOUND) } else { Ok(StatusCode::NO_CONTENT) }
}

#[derive(Deserialize)]
pub struct ListRequest {
    /// Return items older than this `n` (the previous page's `next_before`).
    before: Option<i64>,
    limit: Option<i64>,
}

#[derive(Serialize)]
pub struct Item {
    id: String,
    kind: String,
    content_type: String,
    size: i64,
    taken_at: i64,
    url: String,
    thumb_url: Option<String>,
}

#[derive(Serialize)]
pub struct ListResponse {
    items: Vec<Item>,
    next_before: Option<i64>,
}

pub async fn list(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<ListRequest>,
) -> Result<Json<ListResponse>, StatusCode> {
    let s3 = st.s3.as_ref().ok_or(StatusCode::SERVICE_UNAVAILABLE)?;
    let limit = req.limit.unwrap_or(50).clamp(1, MAX_PAGE);
    let conn = st.conn.lock().unwrap();
    let user = user_from_token(&conn, &headers)?;

    let rows: Vec<(i64, Item)> = conn
        .prepare(
            "SELECT n, id, kind, content_type, size, taken_at, object_key, thumb_key FROM media
             WHERE user_id = ?1 AND uploaded = 1 AND n < ?2 ORDER BY n DESC LIMIT ?3",
        )
        .and_then(|mut q| {
            q.query_map(params![user, req.before.unwrap_or(i64::MAX), limit], |r| {
                let key: String = r.get(6)?;
                let thumb: Option<String> = r.get(7)?;
                Ok((
                    r.get(0)?,
                    Item {
                        id: r.get(1)?,
                        kind: r.get(2)?,
                        content_type: r.get(3)?,
                        size: r.get(4)?,
                        taken_at: r.get(5)?,
                        url: s3.presign("GET", &key, VIEW_TTL),
                        thumb_url: thumb.map(|k| s3.presign("GET", &k, VIEW_TTL)),
                    },
                ))
            })?
            .collect()
        })
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;

    let next_before = if rows.len() as i64 == limit { rows.last().map(|(n, _)| *n) } else { None };
    Ok(Json(ListResponse { items: rows.into_iter().map(|(_, i)| i).collect(), next_before }))
}

/// Removes the objects from the bucket first, then the index row, so a failed
/// delete in B2 leaves the item visible instead of orphaning the files.
pub async fn delete(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<IdRequest>,
) -> Result<StatusCode, StatusCode> {
    let s3 = st.s3.clone().ok_or(StatusCode::SERVICE_UNAVAILABLE)?;
    let (user, keys) = {
        let conn = st.conn.lock().unwrap();
        let user = user_from_token(&conn, &headers)?;
        let row: Option<(String, Option<String>)> = conn
            .query_row(
                "SELECT object_key, thumb_key FROM media WHERE id = ?1 AND user_id = ?2",
                params![req.id, user],
                |r| Ok((r.get(0)?, r.get(1)?)),
            )
            .optional()
            .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
        let (key, thumb) = row.ok_or(StatusCode::NOT_FOUND)?;
        (user, std::iter::once(key).chain(thumb).collect::<Vec<_>>())
    };

    let result = tokio::task::spawn_blocking(move || keys.iter().try_for_each(|k| s3.delete_object(k)))
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    if let Err(e) = result {
        eprintln!("b2 delete failed: {e}");
        return Err(StatusCode::BAD_GATEWAY);
    }

    st.conn
        .lock()
        .unwrap()
        .execute("DELETE FROM media WHERE id = ?1 AND user_id = ?2", params![req.id, user])
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    Ok(StatusCode::NO_CONTENT)
}
