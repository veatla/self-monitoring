#include "core/days.h"

#include <QJsonArray>
#include <QSqlQuery>
#include <QTemporaryDir>
#include <QTest>

using namespace cm;

namespace {

DayRecord makeDay(const QString &date, const QString &status, qint64 updatedAt) {
    DayRecord d;
    d.date = date;
    d.status = status;
    d.weightKg = 80.5;
    d.comment = "c";
    d.tasks = {{"a", "A", 3, true, false}};
    d.updatedAt = updatedAt;
    return d;
}

DayRecord withSquatsDone(const QString &date) {
    DayRecord d;
    d.date = date;
    d.tasks = {{"squats", "old", 1, true, false}};
    d.updatedAt = 1;
    return d;
}

} // namespace

class CoreTest : public QObject {
    Q_OBJECT

private slots:
    void upsertAndReadBack() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        QVERIFY(db->upsertDay(makeDay("2026-01-01", "done", 10)));
        const auto got = db->day("2026-01-01");
        QVERIFY(got);
        QCOMPARE(got->status, "done");
        QCOMPARE(*got->weightKg, 80.5);
        QCOMPARE(got->tasks.size(), 1);
        QCOMPARE(db->dirtyDays().size(), 1);
    }

    void emptyCommentAndWeightAreStored() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        DayRecord d;
        d.date = "2026-01-01";
        QVERIFY(db->upsertDay(d));
        QVERIFY(!db->day("2026-01-01")->weightKg);
        QVERIFY(!db->day("2026-01-01")->steps);
    }

    void markCleanSkipsRowsEditedAfterPush() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        db->upsertDay(makeDay("2026-01-01", "done", 10));
        db->upsertDay(makeDay("2026-01-01", "skipped", 20));
        db->markClean("2026-01-01", 10);
        QCOMPARE(db->dirtyDays().size(), 1);
        db->markClean("2026-01-01", 20);
        QVERIFY(db->dirtyDays().isEmpty());
    }

    void remoteDayOnlyWinsWhenNewer() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        db->upsertDay(makeDay("2026-01-01", "done", 100));
        db->applyRemoteDay(makeDay("2026-01-01", "skipped", 50));
        QCOMPARE(db->day("2026-01-01")->status, "done");
        db->applyRemoteDay(makeDay("2026-01-01", "skipped", 200));
        QCOMPARE(db->day("2026-01-01")->status, "skipped");
        QVERIFY(db->dirtyDays().isEmpty());
    }

    void rangeIncludesStepAndHealthOnlyDays() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        db->upsertDay(makeDay("2026-01-02", "done", 10));
        db->applyRemoteSteps({"2026-01-02", 5000, 1});
        db->applyRemoteSteps({"2026-01-03", 7000, 1});
        db->applyRemoteHealth({"2026-01-04", QJsonObject{{"hr_avg", 65}}, 1});
        const auto days = db->daysRange("2026-01-01", "2026-01-31");
        QCOMPARE(days.size(), 3);
        QCOMPARE(*days[0].steps, 5000);
        QCOMPARE(days[1].status, "pending");
        QCOMPARE(*days[1].steps, 7000);
        QCOMPARE((*days[2].health)["hr_avg"].toInt(), 65);
    }

    void olderStepsAreIgnoredAndMetaOverwrites() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        db->applyRemoteSteps({"2026-01-01", 100, 5});
        db->applyRemoteSteps({"2026-01-01", 1, 4});
        QCOMPARE(*db->daysRange("2026-01-01", "2026-01-01")[0].steps, 100);
        db->setMeta("cursor", "1");
        db->setMeta("cursor", "2");
        QCOMPARE(*db->meta("cursor"), "2");
    }

    void oldStepsTableGetsDirtyColumn() {
        QTemporaryDir dir;
        const QString path = dir.filePath("old.db");
        {
            QSqlDatabase raw = QSqlDatabase::addDatabase("QSQLITE", "raw");
            raw.setDatabaseName(path);
            QVERIFY(raw.open());
            QSqlQuery q(raw);
            QVERIFY(q.exec("CREATE TABLE steps (date TEXT PRIMARY KEY, steps INTEGER NOT NULL, "
                           "updated_at INTEGER NOT NULL)"));
        }
        QSqlDatabase::removeDatabase("raw");
        auto db = Db::open(path);
        QVERIFY(db);
        db->applyRemoteSteps({"2026-01-01", 100, 5});
        QVERIFY(db->dirtySteps().isEmpty());
        QCOMPARE(db->daysRange("2026-01-01", "2026-01-01").size(), 1);
    }

    void extraTaskSurvivesRealignment() {
        const Settings settings;
        DayRecord record = days::buildRecord(today(), std::nullopt, settings);
        const auto usual = record.tasks.size();
        record.tasks.append({"extra-1", "Пресс", 20, true, true});
        const DayRecord again = days::buildRecord(today(), record, settings);
        QCOMPARE(again.tasks.size(), usual + 1);
        QVERIFY(again.tasks.last().extra && again.tasks.last().done);
    }

    void pastAndDoneDaysKeepTheirTasks() {
        const Settings settings;
        QCOMPARE(days::buildRecord("2026-01-01", withSquatsDone("2026-01-01"), settings)
                     .tasks[0].title, "old");
        DayRecord done = withSquatsDone(today());
        done.status = "done";
        QCOMPARE(days::buildRecord(today(), done, settings).tasks[0].title, "old");
    }

    void buildRecordKeepsDoneFlagsById() {
        const DayRecord r = days::buildRecord(today(), withSquatsDone(today()), Settings{});
        QCOMPARE(r.tasks.size(), 2);
        QVERIFY(r.tasks[0].done && r.tasks[0].title == "Приседания");
        QVERIFY(!r.tasks[1].done);
        QVERIFY(!days::allDone(r));
    }

    void skipClosesTheDayAndDoneRequiresAllTasks() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        const Settings settings;
        QVERIFY(days::isDayOpen(*db));
        QString error;
        QVERIFY(!days::finalize(*db, settings, "done", std::nullopt, std::nullopt, &error));
        QVERIFY(!error.isEmpty());
        QVERIFY(days::finalize(*db, settings, "skipped", 80.0, QString("срочные дела")));
        QVERIFY(!days::isDayOpen(*db));
        QCOMPARE(*db->day(today())->weightKg, 80.0);
        QCOMPARE(db->day(today())->comment, "срочные дела");
        // No new comment or weight keeps the old ones.
        QVERIFY(days::finalize(*db, settings, "skipped", std::nullopt, std::nullopt));
        QCOMPARE(db->day(today())->comment, "срочные дела");
        QCOMPARE(*db->day(today())->weightKg, 80.0);
    }

    void extraTaskCanBeAddedAndRemoved() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        const Settings settings;
        QVERIFY(!days::addExtraTask(*db, settings, "  ", 5));
        QVERIFY(!days::addExtraTask(*db, settings, "Пресс", 0));
        const auto added = days::addExtraTask(*db, settings, " Пресс ", 20);
        QVERIFY(added);
        QCOMPARE(added->tasks.last().title, "Пресс");
        const DayRecord removed = days::removeExtraTask(*db, settings, added->tasks.last().id);
        QCOMPARE(removed.tasks.size(), settings.tasks.size());
    }

    void settingsRoundTripKeepsUnknownKeysAndForcesServer() {
        QTemporaryDir dir;
        const QString path = dir.filePath("settings.json");
        const Settings loaded = Settings::fromJson(QJsonObject{
            {"future_key", 7},
            {"server_url", "http://old"},
            {"break_duration_sec", 42},
            {"games", QJsonArray{QJsonObject{{"exe", "Minecraft.exe"},
                                             {"kind", "casual"},
                                             {"pause_key", "Escape"}}}},
        });
        QVERIFY(loaded.save(path));
        const Settings s = Settings::load(path);
        QCOMPARE(s.serverUrl, kServerUrl);
        QCOMPARE(s.breakDurationSec, 42);
        QCOMPARE(s.breakIntervalMin, 20);
        QCOMPARE(s.tasks.size(), 2);
        QCOMPARE(s.toJson()["future_key"].toInt(), 7);
        QVERIFY(s.findGame("minecraft.EXE"));
        QVERIFY(s.findGame("minecraft.exe")->kind == GameKind::Casual);
        QVERIFY(s.isUserExcluded("guest"));
    }

    void exerciseTime() {
        Settings s;
        s.exerciseTime = "09:30";
        QVERIFY(!s.exerciseTimeReached(QTime(9, 29)));
        QVERIFY(s.exerciseTimeReached(QTime(9, 30)));
        s.exerciseTime = "мусор";
        QVERIFY(!s.exerciseTimeReached(QTime(21, 59)));
        QVERIFY(s.exerciseTimeReached(QTime(22, 0)));
    }
};

QTEST_GUILESS_MAIN(CoreTest)
#include "core_test.moc"
