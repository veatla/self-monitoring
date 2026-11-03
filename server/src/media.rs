//! Photo and video gallery. Files live in a Backblaze B2 bucket; the server keeps
//! an index, makes small JPEG previews and hands out short-lived presigned URLs
//! for the originals, so full-size bytes never pass through it and the bucket keys
//! never leave it.
//!
//! Previews are served from the server at a URL that never changes for a given
//! file (`/api/media/thumb/{id}?sig=...`) with `immutable` caching, so the app's
//! web view keeps them on the device and downloads each preview only once.

use super::{Shared, user_from_token};
use axum::Json;
use axum::extract::{Path, Query, State};
use axum::http::{HeaderMap, HeaderValue, StatusCode, header};
use axum::response::{IntoResponse, Response};
use chrono::{DateTime, NaiveDate};
use hmac::{Hmac, Mac};
use image::codecs::jpeg::JpegEncoder;
use image::{DynamicImage, ImageDecoder, ImageReader};
use rand::Rng;
use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize};
use sha2::Sha256;
use std::io::{Cursor, Read};
use std::time::Duration;

/// Largest object a single presigned PUT can carry.
const MAX_SIZE: i64 = 5 * 1024 * 1024 * 1024;
/// Originals bigger than this are not downloaded to make a preview.
const MAX_PREVIEW_SOURCE: u64 = 100 * 1024 * 1024;
const UPLOAD_TTL: u32 = 3600;
const VIEW_TTL: u32 = 3600;
const MAX_PAGE: i64 = 100;
/// Longest side of a preview in pixels.
const THUMB_PX: u32 = 400;
const DAY_MS: i64 = 86_400_000;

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
CREATE INDEX IF NOT EXISTS media_user_n ON media (user_id, n);
CREATE INDEX IF NOT EXISTS media_user_taken ON media (user_id, taken_at DESC, n DESC);
CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);";

/// Brings an existing database up to date and returns the secret that signs
/// preview URLs (created on first start).
pub fn migrate(conn: &Connection) -> rusqlite::Result<Vec<u8>> {
    conn.execute_batch(SCHEMA)?;
    // NULL = preview not made yet, empty = the file cannot be previewed.
    let _ = conn.execute("ALTER TABLE media ADD COLUMN thumb BLOB", []);
    let existing: Option<String> =
        conn.query_row("SELECT value FROM meta WHERE key = 'thumb_secret'", [], |r| r.get(0)).optional()?;
    let secret = match existing {
        Some(s) => s,
        None => {
            let bytes: [u8; 32] = rand::thread_rng().r#gen();
            let s: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
            conn.execute("INSERT INTO meta (key, value) VALUES ('thumb_secret', ?1)", params![s])?;
            s
        }
    };
    Ok(secret.into_bytes())
}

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

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

fn unhex(s: &str) -> Option<Vec<u8>> {
    if s.len() % 2 != 0 || !s.is_ascii() {
        return None;
    }
    (0..s.len()).step_by(2).map(|i| u8::from_str_radix(&s[i..i + 2], 16).ok()).collect()
}

fn mac(secret: &[u8], id: &str) -> Hmac<Sha256> {
    let mut m = Hmac::<Sha256>::new_from_slice(secret).expect("hmac accepts any key length");
    m.update(id.as_bytes());
    m
}

/// Relative URL of a file's preview. The signature depends only on the id, so
/// the URL is the same on every request and the web view can cache the image.
pub fn thumb_path(secret: &[u8], id: &str) -> String {
    format!("/api/media/thumb/{id}?sig={}", hex(&mac(secret, id).finalize().into_bytes()))
}

fn sig_valid(secret: &[u8], id: &str, sig: &str) -> bool {
    unhex(sig).is_some_and(|s| mac(secret, id).verify_slice(&s).is_ok())
}

fn internal<E>(_: E) -> StatusCode {
    StatusCode::INTERNAL_SERVER_ERROR
}

// ---------------------------------------------------------------- previews

/// Decodes an image, applies its EXIF rotation and returns a small JPEG.
pub fn make_thumb(bytes: &[u8]) -> Option<Vec<u8>> {
    let mut decoder = ImageReader::new(Cursor::new(bytes)).with_guessed_format().ok()?.into_decoder().ok()?;
    let orientation = decoder.orientation().ok();
    let mut img = DynamicImage::from_decoder(decoder).ok()?;
    if let Some(o) = orientation {
        img.apply_orientation(o);
    }
    let rgb = img.thumbnail(THUMB_PX, THUMB_PX).to_rgb8();
    let mut out = Vec::new();
    JpegEncoder::new_with_quality(&mut out, 80).encode_image(&rgb).ok()?;
    Some(out)
}

fn download(url: &str) -> Result<Vec<u8>, String> {
    let resp = ureq::get(url).timeout(Duration::from_secs(120)).call().map_err(|e| e.to_string())?;
    let mut buf = Vec::new();
    resp.into_reader().take(MAX_PREVIEW_SOURCE).read_to_end(&mut buf).map_err(|e| e.to_string())?;
    Ok(buf)
}

enum Cached {
    /// A preview is stored.
    Ready(Vec<u8>),
    /// Previously tried and the file cannot be previewed.
    Unavailable,
    /// Not generated yet.
    Missing,
}

fn cached_thumb(st: &Shared, id: &str) -> rusqlite::Result<Option<Cached>> {
    let conn = st.conn.lock().unwrap();
    let row: Option<Option<Vec<u8>>> =
        conn.query_row("SELECT thumb FROM media WHERE id = ?1", params![id], |r| r.get(0)).optional()?;
    Ok(row.map(|t| match t {
        None => Cached::Missing,
        Some(b) if b.is_empty() => Cached::Unavailable,
        Some(b) => Cached::Ready(b),
    }))
}

/// Makes and stores the preview of a file (blocking: downloads from B2 and decodes).
/// Photos are previewed from the original; for videos (or photos the decoder does
/// not know, e.g. HEIC) the small JPEG sent by the client is used when there is one.
/// Network errors are not stored, so the next request tries again.
fn ensure_thumb(st: &Shared, id: &str) -> Result<Option<Vec<u8>>, String> {
    let s3 = st.s3.as_ref().ok_or("storage is not configured")?;
    match cached_thumb(st, id).map_err(|e| e.to_string())? {
        None => return Ok(None),
        Some(Cached::Ready(b)) => return Ok(Some(b)),
        Some(Cached::Unavailable) => return Ok(None),
        Some(Cached::Missing) => {}
    }
    let (kind, key, thumb_key): (String, String, Option<String>) = st
        .conn
        .lock()
        .unwrap()
        .query_row("SELECT kind, object_key, thumb_key FROM media WHERE id = ?1", params![id], |r| {
            Ok((r.get(0)?, r.get(1)?, r.get(2)?))
        })
        .map_err(|e| e.to_string())?;

    let mut thumb = None;
    if kind == "photo" {
        thumb = make_thumb(&download(&s3.presign("GET", &key, 300))?);
    }
    if thumb.is_none() {
        if let Some(tk) = thumb_key {
            let bytes = download(&s3.presign("GET", &tk, 300))?;
            thumb = make_thumb(&bytes).or(Some(bytes).filter(|b| !b.is_empty()));
        }
    }
    st.conn
        .lock()
        .unwrap()
        .execute("UPDATE media SET thumb = ?2 WHERE id = ?1", params![id, thumb.clone().unwrap_or_default()])
        .map_err(|e| e.to_string())?;
    Ok(thumb)
}

/// Generation is memory hungry (a decoded photo is tens of MB), so only a couple
/// run at a time no matter how many previews the app asks for at once.
async fn generate(st: Shared, id: String) -> Result<Option<Vec<u8>>, String> {
    let _permit = st.gate.acquire().await.map_err(|e| e.to_string())?;
    let worker = st.clone();
    tokio::task::spawn_blocking(move || ensure_thumb(&worker, &id)).await.map_err(|e| e.to_string())?
}

#[derive(Deserialize)]
pub struct ThumbQuery {
    sig: String,
}

pub async fn thumb(State(st): State<Shared>, Path(id): Path<String>, Query(q): Query<ThumbQuery>) -> Response {
    if !sig_valid(&st.thumb_secret, &id, &q.sig) {
        return StatusCode::FORBIDDEN.into_response();
    }
    let bytes = match cached_thumb(&st, &id) {
        Ok(None) => return StatusCode::NOT_FOUND.into_response(),
        Ok(Some(Cached::Ready(b))) => Some(b),
        Ok(Some(Cached::Unavailable)) => None,
        Ok(Some(Cached::Missing)) => match generate(st.clone(), id).await {
            Ok(b) => b,
            Err(e) => {
                eprintln!("preview failed: {e}");
                return StatusCode::BAD_GATEWAY.into_response();
            }
        },
        Err(_) => return StatusCode::INTERNAL_SERVER_ERROR.into_response(),
    };
    match bytes {
        Some(b) => (
            [
                (header::CONTENT_TYPE, HeaderValue::from_static("image/jpeg")),
                (header::CACHE_CONTROL, HeaderValue::from_static("private, max-age=31536000, immutable")),
            ],
            b,
        )
            .into_response(),
        None => StatusCode::NOT_FOUND.into_response(),
    }
}

// ----------------------------------------------------------------- uploads

#[derive(Deserialize)]
pub struct InitRequest {
    kind: String,
    content_type: String,
    size: i64,
    taken_at: i64,
    /// The client sends a small JPEG preview next to the original (videos only:
    /// the server cannot decode them).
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
    .map_err(internal)?;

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

/// The client calls this after its PUT succeeded; only then the file shows up in
/// the list. The preview is made right away in the background, so the first
/// request for it is usually served from the database.
pub async fn complete(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<IdRequest>,
) -> Result<StatusCode, StatusCode> {
    let (user, changed) = {
        let conn = st.conn.lock().unwrap();
        let user = user_from_token(&conn, &headers)?;
        let changed = conn
            .execute("UPDATE media SET uploaded = 1 WHERE id = ?1 AND user_id = ?2", params![req.id, user])
            .map_err(internal)?;
        (user, changed)
    };
    if changed == 0 {
        return Err(StatusCode::NOT_FOUND);
    }
    st.hub.notify(user, crate::hub::MEDIA);
    let id = req.id;
    tokio::spawn(async move {
        if let Err(e) = generate(st, id).await {
            eprintln!("preview failed: {e}");
        }
    });
    Ok(StatusCode::NO_CONTENT)
}

// -------------------------------------------------------------------- list

#[derive(Serialize, Deserialize, Clone, Copy)]
pub struct ListCursor {
    taken_at: i64,
    n: i64,
}

#[derive(Deserialize)]
pub struct ListRequest {
    /// Return items after this one (the previous page's `next_before`).
    before: Option<ListCursor>,
    limit: Option<i64>,
    /// Only this local day, `YYYY-MM-DD`; needs `tz_offset_min`.
    day: Option<String>,
    /// Minutes east of UTC of the client, to decide where a day starts.
    #[serde(default)]
    tz_offset_min: i64,
}

#[derive(Serialize)]
pub struct Item {
    id: String,
    kind: String,
    content_type: String,
    size: i64,
    taken_at: i64,
    url: String,
    thumb_url: String,
}

#[derive(Serialize)]
pub struct ListResponse {
    items: Vec<Item>,
    next_before: Option<ListCursor>,
}

/// Start and end (ms, end exclusive) of a local day.
fn day_range(day: &str, tz_offset_min: i64) -> Option<(i64, i64)> {
    let d = NaiveDate::parse_from_str(day, "%Y-%m-%d").ok()?;
    let start = d.and_hms_opt(0, 0, 0)?.and_utc().timestamp_millis() - tz_offset_min * 60_000;
    Some((start, start + DAY_MS))
}

fn day_of(taken_at: i64, tz_offset_min: i64) -> String {
    DateTime::from_timestamp_millis(taken_at + tz_offset_min * 60_000)
        .map(|d| d.format("%Y-%m-%d").to_string())
        .unwrap_or_default()
}

/// Newest first by capture time, so files picked from the old gallery land on
/// the day they were shot.
pub async fn list(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<ListRequest>,
) -> Result<Json<ListResponse>, StatusCode> {
    let s3 = st.s3.as_ref().ok_or(StatusCode::SERVICE_UNAVAILABLE)?;
    let limit = req.limit.unwrap_or(60).clamp(1, MAX_PAGE);
    let (lo, hi) = match &req.day {
        Some(d) => day_range(d, req.tz_offset_min).ok_or(StatusCode::BAD_REQUEST)?,
        None => (i64::MIN, i64::MAX),
    };
    let cur = req.before.unwrap_or(ListCursor { taken_at: i64::MAX, n: i64::MAX });
    let conn = st.conn.lock().unwrap();
    let user = user_from_token(&conn, &headers)?;

    let rows: Vec<(ListCursor, Item)> = conn
        .prepare(
            "SELECT n, id, kind, content_type, size, taken_at, object_key FROM media
             WHERE user_id = ?1 AND uploaded = 1 AND taken_at >= ?2 AND taken_at < ?3
               AND (taken_at < ?4 OR (taken_at = ?4 AND n < ?5))
             ORDER BY taken_at DESC, n DESC LIMIT ?6",
        )
        .and_then(|mut q| {
            q.query_map(params![user, lo, hi, cur.taken_at, cur.n, limit], |r| {
                let id: String = r.get(1)?;
                let key: String = r.get(6)?;
                let taken_at: i64 = r.get(5)?;
                Ok((
                    ListCursor { taken_at, n: r.get(0)? },
                    Item {
                        thumb_url: thumb_path(&st.thumb_secret, &id),
                        id,
                        kind: r.get(2)?,
                        content_type: r.get(3)?,
                        size: r.get(4)?,
                        taken_at,
                        url: s3.presign("GET", &key, VIEW_TTL),
                    },
                ))
            })?
            .collect()
        })
        .map_err(internal)?;

    let next_before = if rows.len() as i64 == limit { rows.last().map(|(c, _)| *c) } else { None };
    Ok(Json(ListResponse { items: rows.into_iter().map(|(_, i)| i).collect(), next_before }))
}

// ------------------------------------------------------------------ albums

#[derive(Deserialize)]
pub struct AlbumsRequest {
    /// Return days older than this one (`YYYY-MM-DD`, the previous `next_before`).
    before: Option<String>,
    limit: Option<usize>,
    #[serde(default)]
    tz_offset_min: i64,
}

#[derive(Serialize)]
pub struct Album {
    day: String,
    count: i64,
    cover_thumb_url: String,
}

#[derive(Serialize)]
pub struct AlbumsResponse {
    albums: Vec<Album>,
    next_before: Option<String>,
}

/// One album per local day. The cover is the day's newest file.
pub async fn albums(
    State(st): State<Shared>,
    headers: HeaderMap,
    Json(req): Json<AlbumsRequest>,
) -> Result<Json<AlbumsResponse>, StatusCode> {
    let limit = req.limit.unwrap_or(60).clamp(1, 200);
    let conn = st.conn.lock().unwrap();
    let user = user_from_token(&conn, &headers)?;

    let rows: Vec<(String, i64)> = conn
        .prepare("SELECT id, taken_at FROM media WHERE user_id = ?1 AND uploaded = 1 ORDER BY taken_at DESC, n DESC")
        .and_then(|mut q| q.query_map(params![user], |r| Ok((r.get(0)?, r.get(1)?)))?.collect())
        .map_err(internal)?;

    let mut days: Vec<Album> = Vec::new();
    for (id, taken_at) in rows {
        let day = day_of(taken_at, req.tz_offset_min);
        match days.last_mut() {
            Some(a) if a.day == day => a.count += 1,
            _ => days.push(Album { day, count: 1, cover_thumb_url: thumb_path(&st.thumb_secret, &id) }),
        }
    }
    // Files are ordered by time, so days come out newest first, except when the
    // local-day rule reorders neighbours; keep the list strictly descending.
    days.sort_by(|a, b| b.day.cmp(&a.day));
    days.dedup_by(|b, a| {
        if a.day == b.day {
            a.count += b.count;
            true
        } else {
            false
        }
    });

    let rest: Vec<Album> = match &req.before {
        Some(b) => days.into_iter().filter(|a| a.day < *b).collect(),
        None => days,
    };
    let more = rest.len() > limit;
    let albums: Vec<Album> = rest.into_iter().take(limit).collect();
    let next_before = if more { albums.last().map(|a| a.day.clone()) } else { None };
    Ok(Json(AlbumsResponse { albums, next_before }))
}

// ------------------------------------------------------------------ delete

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
            .map_err(internal)?;
        let (key, thumb) = row.ok_or(StatusCode::NOT_FOUND)?;
        (user, std::iter::once(key).chain(thumb).collect::<Vec<_>>())
    };

    let result = tokio::task::spawn_blocking(move || keys.iter().try_for_each(|k| s3.delete_object(k)))
        .await
        .map_err(internal)?;
    if let Err(e) = result {
        eprintln!("b2 delete failed: {e}");
        return Err(StatusCode::BAD_GATEWAY);
    }

    st.conn
        .lock()
        .unwrap()
        .execute("DELETE FROM media WHERE id = ?1 AND user_id = ?2", params![req.id, user])
        .map_err(internal)?;
    st.hub.notify(user, crate::hub::MEDIA);
    Ok(StatusCode::NO_CONTENT)
}
