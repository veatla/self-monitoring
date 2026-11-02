use crate::days;
use crate::db::DayRecord;
use crate::settings::{Game, GameKind, Settings};
use crate::state::AppState;
use tauri::{AppHandle, State};

fn check_weight(weight: Option<f64>) -> Result<(), String> {
    match weight {
        Some(w) if !(20.0..=400.0).contains(&w) => Err("Вес должен быть от 20 до 400 кг".into()),
        _ => Ok(()),
    }
}

#[tauri::command]
pub fn get_settings(state: State<AppState>) -> Settings {
    state.settings.lock().unwrap().clone()
}

/// Persists settings and re-registers hotkeys. Settings are saved even when a
/// hotkey is invalid; the hotkey error is returned so the UI can show it.
/// Sync credentials are owned by the sync commands and are never overwritten here.
#[tauri::command]
pub fn save_settings(app: AppHandle, state: State<AppState>, mut settings: Settings) -> Result<(), String> {
    let enabled = settings.eyes_break_enabled;
    {
        let mut current = state.settings.lock().unwrap();
        settings.server_url = current.server_url.clone();
        settings.sync_username = current.sync_username.clone();
        settings.sync_token = current.sync_token.clone();
        *current = settings;
    }
    state.save();
    if let Some(item) = state.tray_toggle.lock().unwrap().as_ref() {
        let _ = item.set_checked(enabled);
    }
    crate::shortcuts::register(&app)
}

#[tauri::command]
pub fn get_today(state: State<AppState>) -> DayRecord {
    days::today_record(&state)
}

/// Marks a task. The overlay stays open until the user presses "Готово".
#[tauri::command]
pub fn set_task_done(app: AppHandle, id: String, done: bool) -> DayRecord {
    days::set_task_done(&app, &id, done)
}

#[tauri::command]
pub fn complete_day(app: AppHandle, weight_kg: Option<f64>, comment: String) -> Result<(), String> {
    check_weight(weight_kg)?;
    days::finalize(&app, "done", weight_kg, comment)?;
    crate::overlay::finish_exercises(&app);
    crate::sync::spawn(&app);
    Ok(())
}

/// "Пропустить": the day is recorded as skipped unless it is completed later.
#[tauri::command]
pub fn skip_day(app: AppHandle, weight_kg: Option<f64>, comment: String) -> Result<(), String> {
    check_weight(weight_kg)?;
    days::finalize(&app, "skipped", weight_kg, comment)?;
    crate::overlay::finish_exercises(&app);
    crate::sync::spawn(&app);
    Ok(())
}

#[tauri::command]
pub fn get_days(state: State<AppState>, from: String, to: String) -> Vec<DayRecord> {
    state.db.days_range(&from, &to)
}

#[tauri::command]
pub fn save_day_notes(
    app: AppHandle,
    state: State<AppState>,
    date: String,
    weight_kg: Option<f64>,
    comment: String,
) -> Result<DayRecord, String> {
    check_weight(weight_kg)?;
    let settings = state.settings.lock().unwrap().clone();
    let mut record = days::build_record(&date, state.db.get_day(&date), &settings);
    record.weight_kg = weight_kg;
    record.comment = comment;
    let saved = days::save(&state, record);
    crate::sync::spawn(&app);
    Ok(saved)
}

/// Manual status change from the calendar: `pending`, `done` or `skipped`.
#[tauri::command]
pub fn set_day_status(
    app: AppHandle,
    state: State<AppState>,
    date: String,
    status: String,
) -> Result<DayRecord, String> {
    if !matches!(status.as_str(), "pending" | "done" | "skipped") {
        return Err("Неизвестный статус".into());
    }
    let settings = state.settings.lock().unwrap().clone();
    let mut record = days::build_record(&date, state.db.get_day(&date), &settings);
    record.status = status;
    let saved = days::save(&state, record);
    crate::sync::spawn(&app);
    Ok(saved)
}

#[tauri::command]
pub async fn sync_login(
    app: AppHandle,
    server_url: String,
    username: String,
    password: String,
    register: bool,
) -> Result<(), String> {
    crate::sync::authenticate(&app, &server_url, &username, &password, register)
}

#[tauri::command]
pub async fn sync_now(app: AppHandle) -> Result<(), String> {
    crate::sync::run_once(&app)
}

#[tauri::command]
pub fn sync_logout(app: AppHandle) {
    crate::sync::logout(&app);
}

#[tauri::command]
pub fn finish_rest(app: AppHandle) {
    crate::overlay::finish_rest(&app);
}

#[tauri::command]
pub fn emergency_close(app: AppHandle) {
    crate::overlay::emergency_close(&app);
}

#[tauri::command]
pub fn toggle_eyes_break(app: AppHandle) -> bool {
    crate::state::toggle_eyes_break(&app)
}

#[tauri::command]
pub fn add_game(state: State<AppState>, exe: String, kind: GameKind, pause_key: String) {
    {
        let mut s = state.settings.lock().unwrap();
        s.games.retain(|g| !g.exe.eq_ignore_ascii_case(&exe));
        s.games.push(Game { exe, kind, pause_key });
    }
    state.save();
}

#[tauri::command]
pub fn ignore_exe(state: State<AppState>, exe: String) {
    {
        let mut s = state.settings.lock().unwrap();
        if !s.ignored_exes.iter().any(|e| e.eq_ignore_ascii_case(&exe)) {
            s.ignored_exes.push(exe);
        }
    }
    state.save();
}
