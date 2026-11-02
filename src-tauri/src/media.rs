//! Gallery commands. They only talk to the sync server (`server/`), which owns
//! the B2 keys and returns presigned URLs. The file bytes go from the web view
//! straight to B2 and are never kept on the device.

use crate::state::AppState;
use crate::sync::{base_url, describe};
use serde::Deserialize;
use serde_json::{Value, json};
use std::time::Duration;
use tauri::State;

fn post(state: &AppState, path: &str, body: Value) -> Result<ureq::Response, String> {
    let (url, token) = {
        let s = state.settings.lock().unwrap();
        (base_url(&s.server_url), s.sync_token.clone())
    };
    if url.is_empty() || token.is_empty() {
        return Err("Войдите на сервер синхронизации".into());
    }
    ureq::post(&format!("{url}/api/media/{path}"))
        .timeout(Duration::from_secs(30))
        .set("Authorization", &format!("Bearer {token}"))
        .send_json(body)
        .map_err(describe)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NewMedia {
    kind: String,
    content_type: String,
    size: i64,
    taken_at: i64,
    thumb: bool,
}

/// Registers an upload; returns `{id, upload_url, thumb_upload_url}`.
#[tauri::command]
pub async fn media_init(state: State<'_, AppState>, media: NewMedia) -> Result<Value, String> {
    post(
        &state,
        "init",
        json!({
            "kind": media.kind,
            "content_type": media.content_type,
            "size": media.size,
            "taken_at": media.taken_at,
            "thumb": media.thumb,
        }),
    )?
    .into_json()
    .map_err(|e| e.to_string())
}

#[tauri::command]
pub async fn media_complete(state: State<'_, AppState>, id: String) -> Result<(), String> {
    post(&state, "complete", json!({ "id": id })).map(|_| ())
}

/// Preview URLs come from the server as paths. Make them absolute so the web
/// view can load them (and keep them in its HTTP cache, they never change).
fn absolutize(state: &AppState, value: &mut Value, list: &str, field: &str) {
    let base = base_url(&state.settings.lock().unwrap().server_url);
    if let Some(items) = value.get_mut(list).and_then(Value::as_array_mut) {
        for item in items {
            if let Some(Value::String(url)) = item.get_mut(field) {
                if url.starts_with('/') {
                    *url = format!("{base}{url}");
                }
            }
        }
    }
}

/// One page of the gallery, newest first: `{items, next_before}`. `day`
/// (`YYYY-MM-DD`) limits it to one album. `before` is the previous page's `next_before`.
#[tauri::command]
pub async fn media_list(
    state: State<'_, AppState>,
    before: Option<Value>,
    day: Option<String>,
    tz_offset_min: i64,
) -> Result<Value, String> {
    let mut page: Value = post(
        &state,
        "list",
        json!({ "before": before, "day": day, "tz_offset_min": tz_offset_min, "limit": 60 }),
    )?
    .into_json()
    .map_err(|e| e.to_string())?;
    absolutize(&state, &mut page, "items", "thumb_url");
    Ok(page)
}

/// One album per day: `{albums: [{day, count, cover_thumb_url}], next_before}`.
#[tauri::command]
pub async fn media_albums(
    state: State<'_, AppState>,
    before: Option<String>,
    tz_offset_min: i64,
) -> Result<Value, String> {
    let mut page: Value = post(&state, "albums", json!({ "before": before, "tz_offset_min": tz_offset_min }))?
        .into_json()
        .map_err(|e| e.to_string())?;
    absolutize(&state, &mut page, "albums", "cover_thumb_url");
    Ok(page)
}

#[tauri::command]
pub async fn media_delete(state: State<'_, AppState>, id: String) -> Result<(), String> {
    post(&state, "delete", json!({ "id": id })).map(|_| ())
}
