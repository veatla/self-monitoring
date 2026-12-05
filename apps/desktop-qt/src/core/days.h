#pragma once

#include "db.h"
#include "settings.h"

// Day-level rules: when exercises are shown and how a day gets its status.
namespace cm::days {

DayRecord buildRecord(const QString &date, const std::optional<DayRecord> &existing,
                      const Settings &settings);
// Today's record, with the task list aligned to the current settings.
DayRecord todayRecord(const Db &db, const Settings &settings);

bool allDone(const DayRecord &record);
// Exercises are shown or reminded about only while the day is still open.
bool isDayOpen(const Db &db);

// An empty string gives no weight. False and `error` if it is not a weight of 20-400 kg.
bool parseWeight(const QString &text, std::optional<double> &weight, QString *error = nullptr);

DayRecord save(Db &db, DayRecord record);
DayRecord setTaskDone(Db &db, const Settings &settings, const QString &id, bool done);

// The functions returning an optional give nothing and fill `error` on bad input.

// Adds an exercise to today only (for example abs on top of the usual set).
std::optional<DayRecord> addExtraTask(Db &db, const Settings &settings, const QString &title,
                                      int count, QString *error = nullptr);
DayRecord removeExtraTask(Db &db, const Settings &settings, const QString &id);

// `status` is `done` (requires every task done) or `skipped`.
std::optional<DayRecord> finalize(Db &db, const Settings &settings, const QString &status,
                                  std::optional<double> weightKg,
                                  const std::optional<QString> &comment,
                                  QString *error = nullptr);

} // namespace cm::days
