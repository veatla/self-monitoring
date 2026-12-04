use crate::days;
use crate::db::DayRecord;
use crate::settings::Settings;
use crate::state::AppState;
use tauri::{AppHandle, State};

fn check_weight(weight: Option<f64>) -> Result<(), String> {
    match weight {
        Some(w) if !(20.0..=400.0).contains(&w) => Err("Вес должен быть от 20 до 400 кг".into()),
        _ => Ok(()),
    }
}

fn settings_of(state: &AppState) -> Settings {
    state.settings.lock().unwrap().clone()
}

#[tauri::command]
pub fn get_settings(state: State<AppState>) -> Settings {
    settings_of(&state)
}

/// Persists settings and re-registers hotkeys. Settings are saved even when a
/// hotkey is invalid; the hotkey error is returned so the UI can show it.
/// Sync credentials are owned by the sync commands and are never overwritten here.
#[tauri::command]
#[cfg_attr(not(desktop), allow(unused_variables))]
pub fn save_settings(app: AppHandle, state: State<AppState>, mut settings: Settings) -> Result<(), String> {
    {
        let mut current = state.settings.lock().unwrap();
        settings.server_url = current.server_url.clone();
        settings.sync_username = current.sync_username.clone();
        settings.sync_token = current.sync_token.clone();
        *current = settings;
    }
    state.save();
    #[cfg(desktop)]
    {
        let enabled = state.settings.lock().unwrap().eyes_break_enabled;
        if let Some(item) = state.tray_toggle.lock().unwrap().as_ref() {
            let _ = item.set_checked(enabled);
        }
        return crate::shortcuts::register(&app);
    }
    #[cfg(not(desktop))]
    Ok(())
}

#[tauri::command]
pub fn get_today(state: State<AppState>) -> DayRecord {
    days::today_record(&state.db, &settings_of(&state))
}

/// Marks a task. The exercises screen stays open until the user presses "Готово".
/// Why steps are missing on the phone (set by the Kotlin side), if it knows.
#[tauri::command]
pub fn steps_status(state: State<AppState>) -> Option<String> {
    state.db.get_meta("steps_status").filter(|s| !s.is_empty())
}

/// Which Health Connect metrics are unavailable on the phone (set by the Kotlin side), if any.
#[tauri::command]
pub fn health_status(state: State<AppState>) -> Option<String> {
    state.db.get_meta("health_status").filter(|s| !s.is_empty())
}

#[tauri::command]
pub fn set_task_done(state: State<AppState>, id: String, done: bool) -> DayRecord {
    days::set_task_done(&state.db, &settings_of(&state), &id, done)
}

#[tauri::command]
pub fn add_extra_task(app: AppHandle, state: State<AppState>, title: String, count: u32) -> Result<DayRecord, String> {
    let record = days::add_extra_task(&state.db, &settings_of(&state), &title, count)?;
    crate::sync::spawn(&app);
    Ok(record)
}

#[tauri::command]
pub fn remove_extra_task(app: AppHandle, state: State<AppState>, id: String) -> DayRecord {
    let record = days::remove_extra_task(&state.db, &settings_of(&state), &id);
    crate::sync::spawn(&app);
    record
}

#[tauri::command]
pub fn complete_day(
    app: AppHandle,
    state: State<AppState>,
    weight_kg: Option<f64>,
    comment: String,
) -> Result<(), String> {
    check_weight(weight_kg)?;
    days::finalize(&state.db, &settings_of(&state), "done", weight_kg, Some(comment))?;
    #[cfg(desktop)]
    crate::overlay::finish_exercises(&app);
    crate::sync::spawn(&app);
    Ok(())
}

/// "Пропустить": the day is recorded as skipped unless it is completed later.
#[tauri::command]
pub fn skip_day(
    app: AppHandle,
    state: State<AppState>,
    weight_kg: Option<f64>,
    comment: String,
) -> Result<(), String> {
    check_weight(weight_kg)?;
    days::finalize(&state.db, &settings_of(&state), "skipped", weight_kg, Some(comment))?;
    #[cfg(desktop)]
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
    let mut record = days::build_record(&date, state.db.get_day(&date), &settings_of(&state));
    record.weight_kg = weight_kg;
    record.comment = comment;
    let saved = days::save(&state.db, record);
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
    let mut record = days::build_record(&date, state.db.get_day(&date), &settings_of(&state));
    record.status = status;
    let saved = days::save(&state.db, record);
    crate::sync::spawn(&app);
    Ok(saved)
}

#[tauri::command]
pub async fn sync_login(
    app: AppHandle,
    username: String,
    password: String,
    register: bool,
) -> Result<(), String> {
    crate::sync::authenticate(&app, &username, &password, register)
}

#[tauri::command]
pub async fn sync_now(app: AppHandle) -> Result<(), String> {
    crate::sync::run_once(&app)
}

#[tauri::command]
pub fn sync_logout(app: AppHandle) {
    crate::sync::logout(&app);
}

#[cfg(desktop)]
mod desktop {
    use crate::settings::{Game, GameKind};
    use crate::state::AppState;
    use tauri::{AppHandle, State};

    #[tauri::command]
    pub fn finish_rest(app: AppHandle) {
        crate::overlay::finish_rest(&app);
    }

    /// "Напомнить через N минут" (`minutes`) or "Напомнить потом" (`None`: after the
    /// game is closed). Closes the overlay of that kind and shows it again later.
    #[tauri::command]
    pub fn snooze_reminder(
        app: AppHandle,
        state: State<AppState>,
        kind: String,
        minutes: Option<u32>,
    ) -> Result<(), String> {
        use crate::scheduler::Kind;
        if minutes.is_some_and(|m| !(1..=180).contains(&m)) {
            return Err("Время напоминания должно быть от 1 до 180 минут".into());
        }
        let kind = match kind.as_str() {
            "exercises" => Kind::Exercises,
            "rest" => Kind::Rest,
            _ => return Err("Неизвестный тип напоминания".into()),
        };
        state.reminders.lock().unwrap().snooze(kind, minutes, crate::db::now_ms());
        match kind {
            Kind::Exercises => crate::overlay::finish_exercises(&app),
            Kind::Rest => crate::overlay::finish_rest(&app),
        }
        Ok(())
    }

    #[tauri::command]
    pub fn get_game_running(state: State<AppState>) -> bool {
        state.game_running.load(std::sync::atomic::Ordering::SeqCst)
    }

    /// Shows the eye rest screen right away so the user can check that it works.
    #[tauri::command]
    pub fn preview_rest(app: AppHandle) {
        crate::overlay::show_rest(&app);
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
}

#[cfg(desktop)]
pub use desktop::*;
