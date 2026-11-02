//! Day-level rules: when exercises are shown and how a day gets its status.

use crate::db::{DayRecord, DayTask, now_ms, today};
use crate::settings::Settings;
use crate::state::AppState;
use tauri::{AppHandle, Manager};

/// Today's record, with the task list aligned to the current settings.
pub fn today_record(state: &AppState) -> DayRecord {
    let settings = state.settings.lock().unwrap().clone();
    let date = today();
    let existing = state.db.get_day(&date);
    build_record(&date, existing, &settings)
}

pub fn build_record(date: &str, existing: Option<DayRecord>, settings: &Settings) -> DayRecord {
    let mut record = existing.unwrap_or_else(|| DayRecord {
        date: date.to_string(),
        status: "pending".into(),
        weight_kg: None,
        comment: String::new(),
        tasks: vec![],
        updated_at: 0,
        steps: None,
    });
    record.tasks = settings
        .tasks
        .iter()
        .map(|t| DayTask {
            id: t.id.clone(),
            title: t.title.clone(),
            count: t.count,
            done: record.tasks.iter().any(|d| d.id == t.id && d.done),
        })
        .collect();
    record
}

pub fn all_done(record: &DayRecord) -> bool {
    !record.tasks.is_empty() && record.tasks.iter().all(|t| t.done)
}

/// Exercises are shown automatically only while the day is still open.
pub fn should_auto_show(state: &AppState) -> bool {
    let status = state.db.get_day(&today()).map(|d| d.status);
    !matches!(status.as_deref(), Some("done") | Some("skipped"))
}

pub fn save(state: &AppState, mut record: DayRecord) -> DayRecord {
    record.updated_at = now_ms();
    state.db.upsert_day(&record);
    record
}

pub fn set_task_done(app: &AppHandle, id: &str, done: bool) -> DayRecord {
    let state = app.state::<AppState>();
    let mut record = today_record(&state);
    for t in record.tasks.iter_mut().filter(|t| t.id == id) {
        t.done = done;
    }
    save(&state, record)
}

pub fn finalize(
    app: &AppHandle,
    status: &str,
    weight_kg: Option<f64>,
    comment: String,
) -> Result<DayRecord, String> {
    let state = app.state::<AppState>();
    let mut record = today_record(&state);
    if status == "done" && !all_done(&record) {
        return Err("Не все упражнения отмечены".into());
    }
    record.status = status.to_string();
    record.weight_kg = weight_kg.or(record.weight_kg);
    record.comment = comment;
    Ok(save(&state, record))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn build_record_keeps_done_flags_by_id() {
        let settings = Settings::default();
        let existing = DayRecord {
            date: "2026-01-01".into(),
            status: "pending".into(),
            weight_kg: None,
            comment: String::new(),
            tasks: vec![DayTask { id: "squats".into(), title: "old".into(), count: 1, done: true }],
            updated_at: 1,
            steps: None,
        };
        let r = build_record("2026-01-01", Some(existing), &settings);
        assert_eq!(r.tasks.len(), 2);
        assert!(r.tasks[0].done && r.tasks[0].title == "Приседания");
        assert!(!r.tasks[1].done);
        assert!(!all_done(&r));
    }
}
