//! JNI entry points used by the Android background code (notification buttons,
//! the end-of-day report worker, Health Connect steps). They reuse the same
//! Rust logic as the app, working directly on the shared data directory.

use crate::db::Db;
use crate::settings::Settings;
use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, jstring};
use std::path::Path;

fn open(dir: &str) -> Result<(Db, Settings), String> {
    let db = Db::open(&Path::new(dir).join("control-myself.db")).map_err(|e| e.to_string())?;
    let settings = Settings::load(&Path::new(dir).join("settings.json"));
    Ok((db, settings))
}

fn read(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|s| s.into()).unwrap_or_default()
}

fn out(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

/// `action` is "done" or "skip". Returns an empty string on success.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_applyAction(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
    action: JString,
) -> jstring {
    let (dir, action) = (read(&mut env, &dir), read(&mut env, &action));
    let result = open(&dir).and_then(|(db, settings)| match action.as_str() {
        "done" => crate::days::complete_all(&db, &settings).map(|_| ()),
        "skip" => crate::days::finalize(&db, &settings, "skipped", None, None).map(|_| ()),
        other => Err(format!("unknown action {other}")),
    });
    out(&mut env, &result.err().unwrap_or_default())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_saveSteps(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
    date: JString,
    steps: jlong,
) {
    let (dir, date) = (read(&mut env, &dir), read(&mut env, &date));
    if let Ok((db, _)) = open(&dir) {
        db.save_local_steps(&date, steps);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_isDayOpen(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
) -> jboolean {
    let dir = read(&mut env, &dir);
    // On error assume the day is open: a redundant reminder beats a silent miss.
    open(&dir).map(|(db, _)| crate::days::is_day_open(&db)).unwrap_or(true) as jboolean
}

/// Text for the reminder notification, e.g. "Приседания: 15, Отжимания: 10".
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_pendingSummary(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
) -> jstring {
    let dir = read(&mut env, &dir);
    let text = open(&dir)
        .map(|(db, settings)| {
            crate::days::today_record(&db, &settings)
                .tasks
                .iter()
                .filter(|t| !t.done)
                .map(|t| format!("{}: {}", t.title, t.count))
                .collect::<Vec<_>>()
                .join(", ")
        })
        .unwrap_or_default();
    out(&mut env, &text)
}

/// "" when the report went out, "NOT_CONFIGURED" when there is no server, else the error.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_runSync(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
) -> jstring {
    let dir = read(&mut env, &dir);
    let text = match open(&dir).and_then(|(db, settings)| crate::sync::run(&db, &settings)) {
        Ok(true) => String::new(),
        Ok(false) => "NOT_CONFIGURED".to_string(),
        Err(e) => e,
    };
    out(&mut env, &text)
}

/// "notification", "ringtone", "alarm" or "silent".
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_reminderSound(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
) -> jstring {
    let dir = read(&mut env, &dir);
    let s = Settings::load(&Path::new(&dir).join("settings.json"));
    out(&mut env, &s.reminder_sound)
}

/// "10:00,18:00;22:00": reminder times, then the report time.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_dadada_self_1monitoring_NativeBridge_schedule(
    mut env: JNIEnv,
    _class: JClass,
    dir: JString,
) -> jstring {
    let dir = read(&mut env, &dir);
    let s = Settings::load(&Path::new(&dir).join("settings.json"));
    out(&mut env, &format!("{};{}", s.reminder_times.join(","), s.report_time))
}
