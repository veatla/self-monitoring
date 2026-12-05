#pragma once

#include <QJsonObject>
#include <QList>
#include <QSqlDatabase>
#include <QString>

#include <memory>
#include <optional>

// Local SQLite storage: one row per calendar day plus steps and health from the phone.
// Rows are synced as whole documents with last-write-wins by `updatedAt`.
namespace cm {

struct DayTask {
    QString id;
    QString title;
    int count = 0;
    bool done = false;
    bool extra = false; // added for this day only
};

struct DayRecord {
    QString date;
    QString status = "pending"; // `pending`, `done` or `skipped`
    std::optional<double> weightKg;
    QString comment;
    QList<DayTask> tasks;
    qint64 updatedAt = 0;
    // From the `steps` and `health` tables, never written through `upsertDay`.
    std::optional<qint64> steps;
    std::optional<QJsonObject> health;
};

struct StepsRecord {
    QString date;
    qint64 steps = 0;
    qint64 updatedAt = 0;
};

// Daily health metrics as one JSON object, so new metrics need no schema change.
struct HealthRecord {
    QString date;
    QJsonObject data;
    qint64 updatedAt = 0;
};

qint64 nowMs();
QString today();

// Must be used from the thread that opened it.
class Db {
public:
    // Creates the file and the schema if needed. `:memory:` works too.
    static std::unique_ptr<Db> open(const QString &path, QString *error = nullptr);
    ~Db();
    Db(const Db &) = delete;
    Db &operator=(const Db &) = delete;

    std::optional<DayRecord> day(const QString &date) const;
    // Days in `[from, to]` inclusive, including days that only have steps or health.
    QList<DayRecord> daysRange(const QString &from, const QString &to) const;

    // Inserts or replaces a local change and marks it for the next sync.
    bool upsertDay(const DayRecord &day);
    QList<DayRecord> dirtyDays() const;
    // Clears the dirty flag only if the row was not edited after it was pushed.
    void markClean(const QString &date, qint64 updatedAt);
    // Applies a document received from the server if it is newer than ours.
    void applyRemoteDay(const DayRecord &day);

    void applyRemoteSteps(const StepsRecord &record);
    QList<StepsRecord> dirtySteps() const;
    void markStepsClean(const QString &date, qint64 updatedAt);

    void applyRemoteHealth(const HealthRecord &record);
    QList<HealthRecord> dirtyHealth() const;
    void markHealthClean(const QString &date, qint64 updatedAt);

    std::optional<QString> meta(const QString &key) const;
    void setMeta(const QString &key, const QString &value);

private:
    explicit Db(QString connectionName);
    bool createSchema(QString *error);
    QSqlDatabase database() const;

    QString connectionName_;
};

} // namespace cm
