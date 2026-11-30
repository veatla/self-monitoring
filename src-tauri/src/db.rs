//! Local SQLite storage: one row per calendar day plus steps from the phone.
//! Rows are synced as whole documents with last-write-wins by `updated_at`.

use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize};
use std::path::Path;
use std::sync::Mutex;

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct DayTask {
    pub id: String,
    pub title: String,
    pub count: u32,
    pub done: bool,
    /// Added for this day only; not part of the exercises in settings.
    #[serde(default)]
    pub extra: bool,
}

/// `status` is `pending`, `done` or `skipped`.
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct DayRecord {
    pub date: String,
    pub status: String,
    pub weight_kg: Option<f64>,
    pub comment: String,
    pub tasks: Vec<DayTask>,
    pub updated_at: i64,
    /// Filled from the `steps` table, never written through `upsert_day`.
    #[serde(default)]
    pub steps: Option<i64>,
    /// Filled from the `health` table (Health Connect metrics), never written through `upsert_day`.
    #[serde(default)]
    pub health: Option<serde_json::Value>,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct StepsRecord {
    pub date: String,
    pub steps: i64,
    pub updated_at: i64,
}

/// Daily health metrics as one JSON object (keys such as `hr_avg`, `spo2_avg`,
/// `sleep_min`, `workouts`), so new metrics need no schema change.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct HealthRecord {
    pub date: String,
    pub data: serde_json::Value,
    pub updated_at: i64,
}

pub struct Db {
    conn: Mutex<Connection>,
}

pub fn now_ms() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

pub fn today() -> String {
    chrono::Local::now().format("%Y-%m-%d").to_string()
}

impl Db {
    pub fn open(path: &Path) -> rusqlite::Result<Self> {
        if let Some(dir) = path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        Self::from_conn(Connection::open(path)?)
    }

    #[cfg(test)]
    pub fn open_in_memory() -> rusqlite::Result<Self> {
        Self::from_conn(Connection::open_in_memory()?)
    }

    fn from_conn(conn: Connection) -> rusqlite::Result<Self> {
        // The phone's background workers and the app open the same file.
        conn.busy_timeout(std::time::Duration::from_secs(5))?;
        conn.execute_batch(
            "CREATE TABLE IF NOT EXISTS days (
                date TEXT PRIMARY KEY,
                status TEXT NOT NULL,
                weight_kg REAL,
                comment TEXT NOT NULL DEFAULT '',
                tasks TEXT NOT NULL DEFAULT '[]',
                updated_at INTEGER NOT NULL,
                dirty INTEGER NOT NULL DEFAULT 1
            );
            CREATE TABLE IF NOT EXISTS steps (
                date TEXT PRIMARY KEY,
                steps INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                dirty INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS health (
                date TEXT PRIMARY KEY,
                data TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                dirty INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );",
        )?;
        // Databases created before steps could be pushed lack the `dirty` column.
        let has_dirty = conn
            .prepare("SELECT 1 FROM pragma_table_info('steps') WHERE name = 'dirty'")?
            .exists([])?;
        if !has_dirty {
            conn.execute("ALTER TABLE steps ADD COLUMN dirty INTEGER NOT NULL DEFAULT 0", [])?;
        }
        Ok(Self { conn: Mutex::new(conn) })
    }

    fn row_to_day(row: &rusqlite::Row) -> rusqlite::Result<DayRecord> {
        let tasks_json: String = row.get(4)?;
        Ok(DayRecord {
            date: row.get(0)?,
            status: row.get(1)?,
            weight_kg: row.get(2)?,
            comment: row.get(3)?,
            tasks: serde_json::from_str(&tasks_json).unwrap_or_default(),
            updated_at: row.get(5)?,
            steps: row.get(6)?,
            health: row.get::<_, Option<String>>(7)?.and_then(|s| serde_json::from_str(&s).ok()),
        })
    }

    const DAY_SELECT: &'static str = "SELECT d.date, d.status, d.weight_kg, d.comment, d.tasks, d.updated_at, s.steps, h.data
         FROM days d LEFT JOIN steps s ON s.date = d.date LEFT JOIN health h ON h.date = d.date";

    pub fn get_day(&self, date: &str) -> Option<DayRecord> {
        let conn = self.conn.lock().unwrap();
        conn.query_row(
            &format!("{} WHERE d.date = ?1", Self::DAY_SELECT),
            params![date],
            Self::row_to_day,
        )
        .optional()
        .ok()
        .flatten()
    }

    /// Days in `[from, to]` inclusive. Days that only have steps are included too.
    pub fn days_range(&self, from: &str, to: &str) -> Vec<DayRecord> {
        let conn = self.conn.lock().unwrap();
        let mut days: Vec<DayRecord> = conn
            .prepare(&format!("{} WHERE d.date BETWEEN ?1 AND ?2 ORDER BY d.date", Self::DAY_SELECT))
            .and_then(|mut st| st.query_map(params![from, to], Self::row_to_day)?.collect())
            .unwrap_or_default();

        let orphans: Vec<(String, Option<i64>, Option<String>)> = conn
            .prepare(
                "SELECT u.date, s.steps, h.data
                 FROM (SELECT date FROM steps UNION SELECT date FROM health) u
                 LEFT JOIN steps s ON s.date = u.date
                 LEFT JOIN health h ON h.date = u.date
                 WHERE u.date BETWEEN ?1 AND ?2 AND u.date NOT IN (SELECT date FROM days)",
            )
            .and_then(|mut st| {
                st.query_map(params![from, to], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?.collect()
            })
            .unwrap_or_default();
        for (date, steps, health) in orphans {
            days.push(DayRecord {
                date,
                status: "pending".into(),
                weight_kg: None,
                comment: String::new(),
                tasks: vec![],
                updated_at: 0,
                steps,
                health: health.and_then(|s| serde_json::from_str(&s).ok()),
            });
        }
        days.sort_by(|a, b| a.date.cmp(&b.date));
        days
    }

    /// Inserts or replaces a local change and marks it for the next sync.
    pub fn upsert_day(&self, day: &DayRecord) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "INSERT INTO days (date, status, weight_kg, comment, tasks, updated_at, dirty)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, 1)
             ON CONFLICT(date) DO UPDATE SET status = ?2, weight_kg = ?3, comment = ?4,
                tasks = ?5, updated_at = ?6, dirty = 1",
            params![
                day.date,
                day.status,
                day.weight_kg,
                day.comment,
                serde_json::to_string(&day.tasks).unwrap_or_else(|_| "[]".into()),
                day.updated_at
            ],
        );
    }

    pub fn dirty_days(&self) -> Vec<DayRecord> {
        let conn = self.conn.lock().unwrap();
        conn.prepare(&format!("{} WHERE d.dirty = 1", Self::DAY_SELECT))
            .and_then(|mut st| st.query_map([], Self::row_to_day)?.collect())
            .unwrap_or_default()
    }

    /// Clears the dirty flag only if the row was not edited after it was pushed.
    pub fn mark_clean(&self, date: &str, updated_at: i64) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "UPDATE days SET dirty = 0 WHERE date = ?1 AND updated_at = ?2",
            params![date, updated_at],
        );
    }

    /// Applies a document received from the server if it is newer than ours.
    pub fn apply_remote_day(&self, day: &DayRecord) {
        let conn = self.conn.lock().unwrap();
        let local: Option<i64> = conn
            .query_row("SELECT updated_at FROM days WHERE date = ?1", params![day.date], |r| r.get(0))
            .optional()
            .ok()
            .flatten();
        if local.is_some_and(|l| l >= day.updated_at) {
            return;
        }
        let _ = conn.execute(
            "INSERT INTO days (date, status, weight_kg, comment, tasks, updated_at, dirty)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0)
             ON CONFLICT(date) DO UPDATE SET status = ?2, weight_kg = ?3, comment = ?4,
                tasks = ?5, updated_at = ?6, dirty = 0",
            params![
                day.date,
                day.status,
                day.weight_kg,
                day.comment,
                serde_json::to_string(&day.tasks).unwrap_or_else(|_| "[]".into()),
                day.updated_at
            ],
        );
    }

    pub fn apply_remote_steps(&self, rec: &StepsRecord) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "INSERT INTO steps (date, steps, updated_at, dirty) VALUES (?1, ?2, ?3, 0)
             ON CONFLICT(date) DO UPDATE SET steps = ?2, updated_at = ?3, dirty = 0
             WHERE excluded.updated_at > steps.updated_at",
            params![rec.date, rec.steps, rec.updated_at],
        );
    }

    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    /// Records a step count measured on this device and marks it for the next sync.
    /// Unchanged values are ignored so repeated reads do not cause sync traffic.
    pub fn save_local_steps(&self, date: &str, steps: i64) -> bool {
        let conn = self.conn.lock().unwrap();
        let current: Option<i64> = conn
            .query_row("SELECT steps FROM steps WHERE date = ?1", params![date], |r| r.get(0))
            .optional()
            .ok()
            .flatten();
        if current == Some(steps) {
            return false;
        }
        conn.execute(
            "INSERT INTO steps (date, steps, updated_at, dirty) VALUES (?1, ?2, ?3, 1)
             ON CONFLICT(date) DO UPDATE SET steps = ?2, updated_at = ?3, dirty = 1",
            params![date, steps, now_ms()],
        )
        .is_ok()
    }

    pub fn dirty_steps(&self) -> Vec<StepsRecord> {
        let conn = self.conn.lock().unwrap();
        conn.prepare("SELECT date, steps, updated_at FROM steps WHERE dirty = 1")
            .and_then(|mut st| {
                st.query_map([], |r| {
                    Ok(StepsRecord { date: r.get(0)?, steps: r.get(1)?, updated_at: r.get(2)? })
                })?
                .collect()
            })
            .unwrap_or_default()
    }

    pub fn mark_steps_clean(&self, date: &str, updated_at: i64) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "UPDATE steps SET dirty = 0 WHERE date = ?1 AND updated_at = ?2",
            params![date, updated_at],
        );
    }

    pub fn apply_remote_health(&self, rec: &HealthRecord) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "INSERT INTO health (date, data, updated_at, dirty) VALUES (?1, ?2, ?3, 0)
             ON CONFLICT(date) DO UPDATE SET data = ?2, updated_at = ?3, dirty = 0
             WHERE excluded.updated_at > health.updated_at",
            params![rec.date, rec.data.to_string(), rec.updated_at],
        );
    }

    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    /// Records metrics read on this device and marks them for the next sync.
    /// Unchanged values are ignored so repeated reads do not cause sync traffic.
    pub fn save_local_health(&self, date: &str, data: &serde_json::Value) -> bool {
        let conn = self.conn.lock().unwrap();
        let current: Option<String> = conn
            .query_row("SELECT data FROM health WHERE date = ?1", params![date], |r| r.get(0))
            .optional()
            .ok()
            .flatten();
        // New keys overlay the stored ones. A background read cannot see some metrics
        // (workouts need the app on screen) and must not erase what an earlier read found.
        let current: Option<serde_json::Value> =
            current.and_then(|s| serde_json::from_str(&s).ok());
        let mut merged = current.clone().unwrap_or_else(|| serde_json::json!({}));
        if let (Some(m), Some(new)) = (merged.as_object_mut(), data.as_object()) {
            for (k, v) in new {
                m.insert(k.clone(), v.clone());
            }
        }
        if current.as_ref() == Some(&merged) {
            return false;
        }
        conn.execute(
            "INSERT INTO health (date, data, updated_at, dirty) VALUES (?1, ?2, ?3, 1)
             ON CONFLICT(date) DO UPDATE SET data = ?2, updated_at = ?3, dirty = 1",
            params![date, merged.to_string(), now_ms()],
        )
        .is_ok()
    }

    pub fn dirty_health(&self) -> Vec<HealthRecord> {
        let conn = self.conn.lock().unwrap();
        conn.prepare("SELECT date, data, updated_at FROM health WHERE dirty = 1")
            .and_then(|mut st| {
                st.query_map([], |r| {
                    let data: String = r.get(1)?;
                    Ok(HealthRecord {
                        date: r.get(0)?,
                        data: serde_json::from_str(&data).unwrap_or(serde_json::Value::Null),
                        updated_at: r.get(2)?,
                    })
                })?
                .collect()
            })
            .unwrap_or_default()
    }

    pub fn mark_health_clean(&self, date: &str, updated_at: i64) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "UPDATE health SET dirty = 0 WHERE date = ?1 AND updated_at = ?2",
            params![date, updated_at],
        );
    }

    pub fn get_meta(&self, key: &str) -> Option<String> {
        let conn = self.conn.lock().unwrap();
        conn.query_row("SELECT value FROM meta WHERE key = ?1", params![key], |r| r.get(0))
            .optional()
            .ok()
            .flatten()
    }

    pub fn set_meta(&self, key: &str, value: &str) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "INSERT INTO meta (key, value) VALUES (?1, ?2)
             ON CONFLICT(key) DO UPDATE SET value = ?2",
            params![key, value],
        );
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn day(date: &str, status: &str, updated_at: i64) -> DayRecord {
        DayRecord {
            date: date.into(),
            status: status.into(),
            weight_kg: Some(80.5),
            comment: "c".into(),
            tasks: vec![DayTask { id: "a".into(), title: "A".into(), count: 3, done: true, extra: false }],
            updated_at,
            steps: None,
            health: None,
        }
    }

    #[test]
    fn local_health_is_dirty_until_pushed_and_unchanged_values_are_ignored() {
        let db = Db::open_in_memory().unwrap();
        let a = serde_json::json!({"hr_avg": 70, "sleep_min": 420});
        assert!(db.save_local_health("2026-01-01", &a));
        let dirty = db.dirty_health();
        assert_eq!(dirty.len(), 1);
        assert_eq!(dirty[0].data["hr_avg"], 70);
        db.mark_health_clean("2026-01-01", dirty[0].updated_at);
        assert!(db.dirty_health().is_empty());
        assert!(!db.save_local_health("2026-01-01", &serde_json::json!({"sleep_min": 420, "hr_avg": 70})));
        assert!(db.dirty_health().is_empty());
        assert!(db.save_local_health("2026-01-01", &serde_json::json!({"hr_avg": 72})));
        let dirty = db.dirty_health();
        assert_eq!(dirty[0].data["hr_avg"], 72);
        // A read that lacks some metrics keeps the ones found earlier.
        assert_eq!(dirty[0].data["sleep_min"], 420);
    }

    #[test]
    fn range_includes_health_only_days_and_attaches_health_to_days() {
        let db = Db::open_in_memory().unwrap();
        db.upsert_day(&day("2026-01-02", "done", 10));
        db.apply_remote_health(&HealthRecord {
            date: "2026-01-02".into(),
            data: serde_json::json!({"spo2_avg": 97.0}),
            updated_at: 1,
        });
        db.apply_remote_health(&HealthRecord {
            date: "2026-01-03".into(),
            data: serde_json::json!({"hr_avg": 65}),
            updated_at: 1,
        });
        let days = db.days_range("2026-01-01", "2026-01-31");
        assert_eq!(days.len(), 2);
        assert_eq!(days[0].health.as_ref().unwrap()["spo2_avg"], 97.0);
        assert_eq!(days[1].status, "pending");
        assert_eq!(days[1].health.as_ref().unwrap()["hr_avg"], 65);
    }

    #[test]
    fn upsert_and_read_back() {
        let db = Db::open_in_memory().unwrap();
        db.upsert_day(&day("2026-01-01", "done", 10));
        let got = db.get_day("2026-01-01").unwrap();
        assert_eq!(got.status, "done");
        assert_eq!(got.weight_kg, Some(80.5));
        assert_eq!(got.tasks.len(), 1);
        assert_eq!(db.dirty_days().len(), 1);
    }

    #[test]
    fn mark_clean_skips_rows_edited_after_push() {
        let db = Db::open_in_memory().unwrap();
        db.upsert_day(&day("2026-01-01", "done", 10));
        db.upsert_day(&day("2026-01-01", "skipped", 20));
        db.mark_clean("2026-01-01", 10);
        assert_eq!(db.dirty_days().len(), 1);
        db.mark_clean("2026-01-01", 20);
        assert!(db.dirty_days().is_empty());
    }

    #[test]
    fn remote_day_only_wins_when_newer() {
        let db = Db::open_in_memory().unwrap();
        db.upsert_day(&day("2026-01-01", "done", 100));
        db.apply_remote_day(&day("2026-01-01", "skipped", 50));
        assert_eq!(db.get_day("2026-01-01").unwrap().status, "done");
        db.apply_remote_day(&day("2026-01-01", "skipped", 200));
        let got = db.get_day("2026-01-01").unwrap();
        assert_eq!(got.status, "skipped");
        assert!(db.dirty_days().is_empty());
    }

    #[test]
    fn local_steps_are_dirty_until_pushed_and_unchanged_values_are_ignored() {
        let db = Db::open_in_memory().unwrap();
        db.save_local_steps("2026-01-01", 1000);
        let dirty = db.dirty_steps();
        assert_eq!(dirty.len(), 1);
        assert_eq!(dirty[0].steps, 1000);
        db.mark_steps_clean("2026-01-01", dirty[0].updated_at);
        assert!(db.dirty_steps().is_empty());
        db.save_local_steps("2026-01-01", 1000);
        assert!(db.dirty_steps().is_empty());
        db.save_local_steps("2026-01-01", 1500);
        assert_eq!(db.dirty_steps()[0].steps, 1500);
    }

    #[test]
    fn range_includes_step_only_days() {
        let db = Db::open_in_memory().unwrap();
        db.upsert_day(&day("2026-01-02", "done", 10));
        db.apply_remote_steps(&StepsRecord { date: "2026-01-02".into(), steps: 5000, updated_at: 1 });
        db.apply_remote_steps(&StepsRecord { date: "2026-01-03".into(), steps: 7000, updated_at: 1 });
        let days = db.days_range("2026-01-01", "2026-01-31");
        assert_eq!(days.len(), 2);
        assert_eq!(days[0].steps, Some(5000));
        assert_eq!(days[1].status, "pending");
        assert_eq!(days[1].steps, Some(7000));
    }
}
