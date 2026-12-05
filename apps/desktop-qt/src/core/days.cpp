#include "days.h"

#include <algorithm>

namespace cm::days {
namespace {

std::optional<DayRecord> fail(QString *error, const QString &message) {
    if (error)
        *error = message;
    return std::nullopt;
}

} // namespace

DayRecord buildRecord(const QString &date, const std::optional<DayRecord> &existing,
                      const Settings &settings) {
    DayRecord record = existing.value_or(DayRecord{});
    if (!existing)
        record.date = date;
    // Past and completed days keep the tasks they were done with, so changing
    // the settings does not rewrite history.
    if (existing && (date != today() || record.status == "done"))
        return record;

    QList<DayTask> tasks;
    for (const Task &t : settings.tasks) {
        const bool done = std::any_of(record.tasks.cbegin(), record.tasks.cend(),
                                      [&](const DayTask &d) {
                                          return d.id == t.id && !d.extra && d.done;
                                      });
        tasks.append({t.id, t.title, t.count, done, false});
    }
    // Exercises added for this day only survive the realignment.
    for (const DayTask &t : std::as_const(record.tasks))
        if (t.extra)
            tasks.append(t);
    record.tasks = tasks;
    return record;
}

DayRecord todayRecord(const Db &db, const Settings &settings) {
    const QString date = today();
    return buildRecord(date, db.day(date), settings);
}

bool allDone(const DayRecord &record) {
    return !record.tasks.isEmpty()
        && std::all_of(record.tasks.cbegin(), record.tasks.cend(),
                       [](const DayTask &t) { return t.done; });
}

bool isDayOpen(const Db &db) {
    const auto record = db.day(today());
    return !record || (record->status != "done" && record->status != "skipped");
}

bool parseWeight(const QString &text, std::optional<double> &weight, QString *error) {
    weight.reset();
    const QString raw = text.trimmed().replace(',', '.');
    if (raw.isEmpty())
        return true;
    bool ok = false;
    const double value = raw.toDouble(&ok);
    if (!ok) {
        fail(error, "Вес должен быть числом");
        return false;
    }
    if (!(value >= 20.0 && value <= 400.0)) {
        fail(error, "Вес должен быть от 20 до 400 кг");
        return false;
    }
    weight = value;
    return true;
}

DayRecord save(Db &db, DayRecord record) {
    record.updatedAt = nowMs();
    db.upsertDay(record);
    return record;
}

DayRecord setTaskDone(Db &db, const Settings &settings, const QString &id, bool done) {
    DayRecord record = todayRecord(db, settings);
    for (DayTask &t : record.tasks)
        if (t.id == id)
            t.done = done;
    return save(db, record);
}

std::optional<DayRecord> addExtraTask(Db &db, const Settings &settings, const QString &title,
                                      int count, QString *error) {
    const QString name = title.trimmed();
    if (name.isEmpty())
        return fail(error, "Введите название упражнения");
    if (count <= 0)
        return fail(error, "Количество должно быть больше нуля");
    DayRecord record = todayRecord(db, settings);
    record.tasks.append({QString("extra-%1").arg(nowMs()), name, count, false, true});
    return save(db, record);
}

DayRecord removeExtraTask(Db &db, const Settings &settings, const QString &id) {
    DayRecord record = todayRecord(db, settings);
    record.tasks.removeIf([&](const DayTask &t) { return t.extra && t.id == id; });
    return save(db, record);
}

std::optional<DayRecord> finalize(Db &db, const Settings &settings, const QString &status,
                                  std::optional<double> weightKg,
                                  const std::optional<QString> &comment, QString *error) {
    DayRecord record = todayRecord(db, settings);
    if (status == "done" && !allDone(record))
        return fail(error, "Не все упражнения отмечены");
    record.status = status;
    if (weightKg)
        record.weightKg = weightKg;
    if (comment)
        record.comment = *comment;
    return save(db, record);
}

std::optional<DayRecord> saveNotes(Db &db, const Settings &settings, const QString &date,
                                   const QString &weight, const QString &comment,
                                   QString *error) {
    std::optional<double> parsed;
    if (!parseWeight(weight, parsed, error))
        return std::nullopt;
    DayRecord record = buildRecord(date, db.day(date), settings);
    record.weightKg = parsed;
    record.comment = comment;
    return save(db, record);
}

DayRecord setStatus(Db &db, const Settings &settings, const QString &date, const QString &status) {
    DayRecord record = buildRecord(date, db.day(date), settings);
    record.status = status;
    return save(db, record);
}

} // namespace cm::days
