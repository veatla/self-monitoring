#include "db.h"

#include <QDate>
#include <QDateTime>
#include <QDir>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QSqlError>
#include <QSqlQuery>
#include <QUuid>
#include <QVariant>

#include <algorithm>

namespace cm {
namespace {

const QString kDaySelect = QStringLiteral(
    "SELECT d.date, d.status, d.weight_kg, d.comment, d.tasks, d.updated_at, s.steps, h.data "
    "FROM days d LEFT JOIN steps s ON s.date = d.date LEFT JOIN health h ON h.date = d.date");

QSqlQuery run(const QSqlDatabase &db, const QString &sql, const QVariantList &values = {}) {
    QSqlQuery query(db);
    bool ok = query.prepare(sql);
    for (const QVariant &v : values)
        query.addBindValue(v);
    ok = ok && query.exec();
    if (!ok)
        qWarning("sqlite: %s", qUtf8Printable(query.lastError().text()));
    return query;
}

// A null QString would be bound as SQL NULL.
QString notNull(const QString &s) {
    return s.isNull() ? QString("") : s;
}

QString tasksToJson(const QList<DayTask> &tasks) {
    QJsonArray array;
    for (const DayTask &t : tasks)
        array.append(QJsonObject{{"id", t.id},
                                 {"title", t.title},
                                 {"count", t.count},
                                 {"done", t.done},
                                 {"extra", t.extra}});
    return QString::fromUtf8(QJsonDocument(array).toJson(QJsonDocument::Compact));
}

QList<DayTask> tasksFromJson(const QString &json) {
    QList<DayTask> tasks;
    for (const QJsonValue &v : QJsonDocument::fromJson(json.toUtf8()).array()) {
        const QJsonObject t = v.toObject();
        tasks.append({t["id"].toString(), t["title"].toString(), t["count"].toInt(),
                      t["done"].toBool(), t["extra"].toBool()});
    }
    return tasks;
}

QString healthToJson(const QJsonObject &data) {
    return QString::fromUtf8(QJsonDocument(data).toJson(QJsonDocument::Compact));
}

std::optional<qint64> optionalInt(const QVariant &v) {
    if (v.isNull())
        return std::nullopt;
    return v.toLongLong();
}

std::optional<QJsonObject> optionalObject(const QVariant &v) {
    if (v.isNull())
        return std::nullopt;
    const QJsonDocument doc = QJsonDocument::fromJson(v.toString().toUtf8());
    if (!doc.isObject())
        return std::nullopt;
    return doc.object();
}

DayRecord rowToDay(const QSqlQuery &q) {
    DayRecord d;
    d.date = q.value(0).toString();
    d.status = q.value(1).toString();
    if (!q.value(2).isNull())
        d.weightKg = q.value(2).toDouble();
    d.comment = q.value(3).toString();
    d.tasks = tasksFromJson(q.value(4).toString());
    d.updatedAt = q.value(5).toLongLong();
    d.steps = optionalInt(q.value(6));
    d.health = optionalObject(q.value(7));
    return d;
}

bool writeDay(const QSqlDatabase &db, const DayRecord &d, bool dirty) {
    const QSqlQuery q = run(
        db,
        "INSERT INTO days (date, status, weight_kg, comment, tasks, updated_at, dirty) "
        "VALUES (?, ?, ?, ?, ?, ?, ?) "
        "ON CONFLICT(date) DO UPDATE SET status = excluded.status, weight_kg = excluded.weight_kg, "
        "comment = excluded.comment, tasks = excluded.tasks, updated_at = excluded.updated_at, "
        "dirty = excluded.dirty",
        {d.date, d.status, d.weightKg ? QVariant(*d.weightKg) : QVariant(), notNull(d.comment),
         tasksToJson(d.tasks), d.updatedAt, dirty ? 1 : 0});
    return q.isActive();
}

} // namespace

qint64 nowMs() {
    return QDateTime::currentMSecsSinceEpoch();
}

QString today() {
    return QDate::currentDate().toString(Qt::ISODate);
}

Db::Db(QString connectionName) : connectionName_(std::move(connectionName)) {}

Db::~Db() {
    QSqlDatabase::removeDatabase(connectionName_);
}

QSqlDatabase Db::database() const {
    return QSqlDatabase::database(connectionName_);
}

std::unique_ptr<Db> Db::open(const QString &path, QString *error) {
    if (path != ":memory:")
        QDir().mkpath(QFileInfo(path).absolutePath());
    std::unique_ptr<Db> result(new Db(QUuid::createUuid().toString()));
    {
        QSqlDatabase db = QSqlDatabase::addDatabase("QSQLITE", result->connectionName_);
        db.setDatabaseName(path);
        db.setConnectOptions("QSQLITE_BUSY_TIMEOUT=5000");
        if (!db.open()) {
            if (error)
                *error = db.lastError().text();
            return nullptr;
        }
    }
    if (!result->createSchema(error))
        return nullptr;
    return result;
}

bool Db::createSchema(QString *error) {
    const char *statements[] = {
        "CREATE TABLE IF NOT EXISTS days ("
        "date TEXT PRIMARY KEY, status TEXT NOT NULL, weight_kg REAL, "
        "comment TEXT NOT NULL DEFAULT '', tasks TEXT NOT NULL DEFAULT '[]', "
        "updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS steps ("
        "date TEXT PRIMARY KEY, steps INTEGER NOT NULL, updated_at INTEGER NOT NULL, "
        "dirty INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS health ("
        "date TEXT PRIMARY KEY, data TEXT NOT NULL, updated_at INTEGER NOT NULL, "
        "dirty INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
    };
    QSqlQuery query(database());
    for (const char *sql : statements) {
        if (!query.exec(sql)) {
            if (error)
                *error = query.lastError().text();
            return false;
        }
    }
    // Databases created before steps could be pushed lack the `dirty` column.
    if (!query.exec("SELECT 1 FROM pragma_table_info('steps') WHERE name = 'dirty'")
        || (!query.next()
            && !query.exec("ALTER TABLE steps ADD COLUMN dirty INTEGER NOT NULL DEFAULT 0"))) {
        if (error)
            *error = query.lastError().text();
        return false;
    }
    return true;
}

std::optional<DayRecord> Db::day(const QString &date) const {
    QSqlQuery q = run(database(), kDaySelect + " WHERE d.date = ?", {date});
    if (!q.next())
        return std::nullopt;
    return rowToDay(q);
}

QList<DayRecord> Db::daysRange(const QString &from, const QString &to) const {
    QList<DayRecord> days;
    QSqlQuery q = run(database(), kDaySelect + " WHERE d.date BETWEEN ? AND ?", {from, to});
    while (q.next())
        days.append(rowToDay(q));

    QSqlQuery orphans = run(
        database(),
        "SELECT u.date, s.steps, h.data "
        "FROM (SELECT date FROM steps UNION SELECT date FROM health) u "
        "LEFT JOIN steps s ON s.date = u.date LEFT JOIN health h ON h.date = u.date "
        "WHERE u.date BETWEEN ? AND ? AND u.date NOT IN (SELECT date FROM days)",
        {from, to});
    while (orphans.next()) {
        DayRecord d;
        d.date = orphans.value(0).toString();
        d.steps = optionalInt(orphans.value(1));
        d.health = optionalObject(orphans.value(2));
        days.append(d);
    }
    std::sort(days.begin(), days.end(),
              [](const DayRecord &a, const DayRecord &b) { return a.date < b.date; });
    return days;
}

bool Db::upsertDay(const DayRecord &day) {
    return writeDay(database(), day, true);
}

QList<DayRecord> Db::dirtyDays() const {
    QList<DayRecord> days;
    QSqlQuery q = run(database(), kDaySelect + " WHERE d.dirty = 1");
    while (q.next())
        days.append(rowToDay(q));
    return days;
}

void Db::markClean(const QString &date, qint64 updatedAt) {
    run(database(), "UPDATE days SET dirty = 0 WHERE date = ? AND updated_at = ?",
        {date, updatedAt});
}

void Db::applyRemoteDay(const DayRecord &day) {
    QSqlQuery q = run(database(), "SELECT updated_at FROM days WHERE date = ?", {day.date});
    if (q.next() && q.value(0).toLongLong() >= day.updatedAt)
        return;
    q.finish();
    writeDay(database(), day, false);
}

void Db::applyRemoteSteps(const StepsRecord &r) {
    run(database(),
        "INSERT INTO steps (date, steps, updated_at, dirty) VALUES (?, ?, ?, 0) "
        "ON CONFLICT(date) DO UPDATE SET steps = excluded.steps, "
        "updated_at = excluded.updated_at, dirty = 0 WHERE excluded.updated_at > steps.updated_at",
        {r.date, r.steps, r.updatedAt});
}

QList<StepsRecord> Db::dirtySteps() const {
    QList<StepsRecord> records;
    QSqlQuery q = run(database(), "SELECT date, steps, updated_at FROM steps WHERE dirty = 1");
    while (q.next())
        records.append({q.value(0).toString(), q.value(1).toLongLong(), q.value(2).toLongLong()});
    return records;
}

void Db::markStepsClean(const QString &date, qint64 updatedAt) {
    run(database(), "UPDATE steps SET dirty = 0 WHERE date = ? AND updated_at = ?",
        {date, updatedAt});
}

void Db::applyRemoteHealth(const HealthRecord &r) {
    run(database(),
        "INSERT INTO health (date, data, updated_at, dirty) VALUES (?, ?, ?, 0) "
        "ON CONFLICT(date) DO UPDATE SET data = excluded.data, "
        "updated_at = excluded.updated_at, dirty = 0 WHERE excluded.updated_at > health.updated_at",
        {r.date, healthToJson(r.data), r.updatedAt});
}

QList<HealthRecord> Db::dirtyHealth() const {
    QList<HealthRecord> records;
    QSqlQuery q = run(database(), "SELECT date, data, updated_at FROM health WHERE dirty = 1");
    while (q.next())
        records.append({q.value(0).toString(),
                        QJsonDocument::fromJson(q.value(1).toString().toUtf8()).object(),
                        q.value(2).toLongLong()});
    return records;
}

void Db::markHealthClean(const QString &date, qint64 updatedAt) {
    run(database(), "UPDATE health SET dirty = 0 WHERE date = ? AND updated_at = ?",
        {date, updatedAt});
}

std::optional<QString> Db::meta(const QString &key) const {
    QSqlQuery q = run(database(), "SELECT value FROM meta WHERE key = ?", {key});
    if (!q.next())
        return std::nullopt;
    return q.value(0).toString();
}

void Db::setMeta(const QString &key, const QString &value) {
    run(database(),
        "INSERT INTO meta (key, value) VALUES (?, ?) "
        "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        {key, notNull(value)});
}

} // namespace cm
