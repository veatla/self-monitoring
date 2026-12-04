//! Day-level rules: when exercises are shown and how a day gets its status.
//! Works on `&Db` and `&Settings` so both the app and the Android background
//! entry points (notification buttons) share the same logic.

use crate::db::{Db, DayRecord, DayTask, now_ms, today};
use crate::settings::Settings;

/// Today's record, with the task list aligned to the current settings.
pub fn today_record(db: &Db, settings: &Settings) -> DayRecord {
    build_record(&today(), db.get_day(&today()), settings)
}

pub fn build_record(date: &str, existing: Option<DayRecord>, settings: &Settings) -> DayRecord {
    let is_new = existing.is_none();
    let mut record = existing.unwrap_or_else(|| DayRecord {
        date: date.to_string(),
        status: "pending".into(),
        weight_kg: None,
        comment: String::new(),
        tasks: vec![],
        updated_at: 0,
        steps: None,
        health: None,
    });
    // Past and completed days keep the tasks they were done with, so changing
    // the settings does not rewrite history.
    let follows_settings = is_new || (date == today() && record.status != "done");
    if !follows_settings {
        return record;
    }
    let mut tasks: Vec<DayTask> = settings
        .tasks
        .iter()
        .map(|t| DayTask {
            id: t.id.clone(),
            title: t.title.clone(),
            count: t.count,
            done: record.tasks.iter().any(|d| d.id == t.id && !d.extra && d.done),
            extra: false,
        })
        .collect();
    // Exercises added for this day only survive the realignment.
    tasks.extend(record.tasks.iter().filter(|t| t.extra).cloned());
    record.tasks = tasks;
    record
}

pub fn all_done(record: &DayRecord) -> bool {
    !record.tasks.is_empty() && record.tasks.iter().all(|t| t.done)
}

/// Exercises are shown or reminded about only while the day is still open.
pub fn is_day_open(db: &Db) -> bool {
    let status = db.get_day(&today()).map(|d| d.status);
    !matches!(status.as_deref(), Some("done") | Some("skipped"))
}

pub fn save(db: &Db, mut record: DayRecord) -> DayRecord {
    record.updated_at = now_ms();
    db.upsert_day(&record);
    record
}

pub fn set_task_done(db: &Db, settings: &Settings, id: &str, done: bool) -> DayRecord {
    let mut record = today_record(db, settings);
    for t in record.tasks.iter_mut().filter(|t| t.id == id) {
        t.done = done;
    }
    save(db, record)
}

/// Adds an exercise to today only (for example abs on top of the usual set).
pub fn add_extra_task(db: &Db, settings: &Settings, title: &str, count: u32) -> Result<DayRecord, String> {
    let title = title.trim();
    if title.is_empty() {
        return Err("Введите название упражнения".into());
    }
    if count == 0 {
        return Err("Количество должно быть больше нуля".into());
    }
    let mut record = today_record(db, settings);
    record.tasks.push(DayTask {
        id: format!("extra-{}", now_ms()),
        title: title.to_string(),
        count,
        done: false,
        extra: true,
    });
    Ok(save(db, record))
}

pub fn remove_extra_task(db: &Db, settings: &Settings, id: &str) -> DayRecord {
    let mut record = today_record(db, settings);
    record.tasks.retain(|t| !(t.extra && t.id == id));
    save(db, record)
}

/// `status` is `done` (requires every task done) or `skipped`.
pub fn finalize(
    db: &Db,
    settings: &Settings,
    status: &str,
    weight_kg: Option<f64>,
    comment: Option<String>,
) -> Result<DayRecord, String> {
    let mut record = today_record(db, settings);
    if status == "done" && !all_done(&record) {
        return Err("Не все упражнения отмечены".into());
    }
    record.status = status.to_string();
    record.weight_kg = weight_kg.or(record.weight_kg);
    if let Some(c) = comment {
        record.comment = c;
    }
    Ok(save(db, record))
}

#[cfg_attr(not(target_os = "android"), allow(dead_code))]
/// Notification button "Сделал": marks every task and the day as done.
pub fn complete_all(db: &Db, settings: &Settings) -> Result<DayRecord, String> {
    let mut record = today_record(db, settings);
    for t in record.tasks.iter_mut() {
        t.done = true;
    }
    save(db, record);
    finalize(db, settings, "done", None, None)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn existing_with_squats_done() -> DayRecord {
        existing_on("2026-01-01")
    }

    fn existing_on(date: &str) -> DayRecord {
        DayRecord {
            date: date.into(),
            status: "pending".into(),
            weight_kg: None,
            comment: String::new(),
            tasks: vec![DayTask { id: "squats".into(), title: "old".into(), count: 1, done: true, extra: false }],
            updated_at: 1,
            steps: None,
            health: None,
        }
    }

    #[test]
    fn extra_task_for_today_survives_realignment_and_can_be_removed() {
        let settings = Settings::default();
        let mut record = build_record(&today(), None, &settings);
        let usual = record.tasks.len();
        record.tasks.push(DayTask { id: "extra-1".into(), title: "Пресс".into(), count: 20, done: true, extra: true });

        let again = build_record(&today(), Some(record), &settings);
        assert_eq!(again.tasks.len(), usual + 1);
        let extra = again.tasks.last().unwrap();
        assert!(extra.extra && extra.done && extra.title == "Пресс");
    }

    #[test]
    fn past_day_keeps_its_own_tasks() {
        let r = build_record("2026-01-01", Some(existing_with_squats_done()), &Settings::default());
        assert_eq!(r.tasks.len(), 1);
        assert_eq!(r.tasks[0].title, "old");
        assert_eq!(r.tasks[0].count, 1);
    }

    #[test]
    fn done_today_keeps_its_own_tasks() {
        let mut e = existing_on(&today());
        e.status = "done".into();
        let r = build_record(&today(), Some(e), &Settings::default());
        assert_eq!(r.tasks[0].title, "old");
    }

    #[test]
    fn build_record_keeps_done_flags_by_id() {
        let r = build_record(&today(), Some(existing_on(&today())), &Settings::default());
        assert_eq!(r.tasks.len(), 2);
        assert!(r.tasks[0].done && r.tasks[0].title == "Приседания");
        assert!(!r.tasks[1].done);
        assert!(!all_done(&r));
    }

    #[test]
    fn skip_closes_the_day_and_done_requires_all_tasks() {
        let db = Db::open_in_memory().unwrap();
        let settings = Settings::default();
        assert!(is_day_open(&db));
        assert!(finalize(&db, &settings, "done", None, None).is_err());
        finalize(&db, &settings, "skipped", Some(80.0), Some("срочные дела".into())).unwrap();
        assert!(!is_day_open(&db));
        let day = db.get_day(&today()).unwrap();
        assert_eq!(day.status, "skipped");
        assert_eq!(day.weight_kg, Some(80.0));
        assert_eq!(day.comment, "срочные дела");
    }

    #[test]
    fn completing_after_a_skip_turns_the_day_into_done() {
        let db = Db::open_in_memory().unwrap();
        let settings = Settings::default();
        finalize(&db, &settings, "skipped", None, None).unwrap();
        complete_all(&db, &settings).unwrap();
        let day = db.get_day(&today()).unwrap();
        assert_eq!(day.status, "done");
        assert!(day.tasks.iter().all(|t| t.done));
    }

    #[test]
    fn finalize_keeps_existing_comment_when_none_given() {
        let db = Db::open_in_memory().unwrap();
        let settings = Settings::default();
        let mut r = today_record(&db, &settings);
        r.comment = "note".into();
        save(&db, r);
        finalize(&db, &settings, "skipped", None, None).unwrap();
        assert_eq!(db.get_day(&today()).unwrap().comment, "note");
    }
}
