#include "core/health.h"
#include "ui/calendar_page.h"
#include "ui/dialogs.h"
#include "ui/gallery_gate.h"
#include "ui/gallery_page.h"
#include "ui/tile_grid.h"
#include "ui/settings_page.h"
#include "ui/login_dialog.h"
#include "ui/rest_view.h"
#include "ui/theme.h"
#include "ui/today_form.h"

#include <QApplication>
#include <QCheckBox>
#include <QJsonArray>
#include <QLabel>
#include <QPlainTextEdit>
#include <QLineEdit>
#include <QPushButton>
#include <QTemporaryDir>
#include <QTest>
#include <QVBoxLayout>

using namespace cm;

class UiTest : public QObject {
    Q_OBJECT

private slots:
    void doneNeedsEveryTaskAndFinishesTheDay() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        const Settings settings;
        int finished = 0;
        TodayForm form(*db, settings, {.changed = {}, .finished = [&] { ++finished; }});
        auto *done = form.findChild<QPushButton *>("done");
        QVERIFY(!done->isEnabled());
        // The rows are rebuilt after each click, so look them up again.
        for (int i = 0; i < settings.tasks.size(); ++i) {
            QList<QCheckBox *> open;
            for (QCheckBox *box : form.findChildren<QCheckBox *>("task"))
                if (!box->isChecked())
                    open << box;
            QVERIFY(!open.isEmpty());
            open.first()->click();
            QCoreApplication::sendPostedEvents(nullptr, QEvent::DeferredDelete);
        }
        QVERIFY(done->isEnabled());
        form.findChild<QLineEdit *>("weight")->setText("80,5");
        done->click();
        QCOMPARE(finished, 1);
        QCOMPARE(db->day(today())->status, "done");
        QCOMPARE(*db->day(today())->weightKg, 80.5);
    }

    void badWeightKeepsTheDayOpen() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        const Settings settings;
        int finished = 0;
        TodayForm form(*db, settings, {.changed = {}, .finished = [&] { ++finished; }});
        form.findChild<QLineEdit *>("weight")->setText("5");
        form.findChild<QPushButton *>("skip")->click();
        QCOMPARE(finished, 0);
        QVERIFY(days::isDayOpen(*db));
    }

    void reloadKeepsTypedText() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        const Settings settings;
        TodayForm form(*db, settings, {});
        auto *weight = form.findChild<QLineEdit *>("weight");
        weight->setText("81");
        form.reload();
        QCOMPARE(weight->text(), "81");
    }

    void restScreenControlsTheMusic() {
        QList<win::MediaKey> pressed;
        RestView view(false, {}, [&](win::MediaKey key) { pressed << key; });
        for (const char *name : {"previous", "playPause", "next"})
            view.findChild<QPushButton *>(name)->click();
        QVERIFY(pressed
                == (QList{win::MediaKey::Previous, win::MediaKey::PlayPause, win::MediaKey::Next}));
    }

    void gamePromptReportsTheAnswer() {
        std::optional<ui::GameAnswer> answer;
        QWidget *prompt = ui::gamePrompt("game.exe", [&](const ui::GameAnswer &a) { answer = a; });
        prompt->findChildren<QPushButton *>().last()->click();
        QVERIFY(answer && !answer->kind);
    }

    void loginShowsTheErrorAndAllowsAnotherTry() {
        QStringList results{"Неверный логин, пароль или токен"};
        int attempts = 0;
        QWidget *dialog = ui::loginDialog("me", [&](const ui::Credentials &c, auto done) {
            ++attempts;
            QCOMPARE(c.username, "me");
            done(results.value(0));
        });
        auto *login = dialog->findChild<QPushButton *>("login");
        login->click();
        QVERIFY(login->isEnabled());
        login->click();
        QCOMPARE(attempts, 2);
        delete dialog;
    }

    void calendarEditsTheSelectedDay() {
        auto db = Db::open(":memory:");
        QVERIFY(db);
        const Settings settings;
        int changed = 0;
        CalendarPage page(*db, settings, [&] { ++changed; });
        page.select(QDate(2026, 1, 15));
        auto *weight = page.findChild<QLineEdit *>("weight");
        weight->setText("81,5");
        page.findChild<QPushButton *>("save")->click();
        QCOMPARE(*db->day("2026-01-15")->weightKg, 81.5);
        page.findChild<QPushButton *>("skipped")->click();
        QCOMPARE(db->day("2026-01-15")->status, "skipped");
        // A change from elsewhere does not overwrite what is being typed.
        weight->setText("90");
        QVERIFY(days::saveNotes(*db, settings, "2026-01-15", "70", "с телефона"));
        page.reload();
        QCOMPARE(weight->text(), "90");
        QCOMPARE(page.findChild<QPlainTextEdit *>()->toPlainText(), "с телефона");
        QCOMPARE(changed, 2);
    }

    void settingsFormReadsBackEdits() {
        Settings settings;
        settings.syncToken = "t";
        settings.games = {{"a.exe", GameKind::Casual, "P"}};
        std::optional<Settings> saved;
        SettingsPage page({.save =
                               [&](const Settings &s, bool) {
                                   saved = s;
                                   return QString();
                               },
                           .previewRest = {},
                           .syncNow = {},
                           .logout = {}});
        page.load(settings, false);
        page.findChild<QPushButton *>("removeTask")->click();
        page.findChild<QPushButton *>("addTask")->click();
        page.findChildren<QLineEdit *>("taskTitle").last()->setText("Пресс");
        auto *name = page.findChild<QLineEdit *>("newGame");
        name->setText("dota2");
        emit name->returnPressed();
        name->setText("A.exe");
        emit name->returnPressed();
        page.putGame({"b.exe", GameKind::Focus, "Esc"});
        page.setEyesBreak(false);
        page.findChild<QPushButton *>("save")->click();
        QVERIFY(saved);
        QCOMPARE(saved->tasks.size(), 2);
        QCOMPARE(saved->tasks.last().title, "Пресс");
        QCOMPARE(saved->games.size(), 3);
        QCOMPARE(saved->games[1].exe, "dota2.exe");
        QVERIFY(saved->games[0].kind == GameKind::Casual);
        QVERIFY(!saved->eyesBreakEnabled);
        QCOMPARE(saved->syncToken, "t");
    }

    void healthShowsOnlyWhatArrived() {
        QVERIFY(health::rows({}).isEmpty());
        const auto rows = health::rows({{"sleep_min", 425}, {"spo2_avg", 97}});
        QCOMPARE(rows.size(), 2);
        QCOMPARE(rows[0].second, "97.0 %");
        QCOMPARE(rows[1].second, "7 ч 05 мин");
        const QJsonObject run{{"type", "running"}, {"start", 0}, {"end", 1800000}};
        const QStringList lines = health::workouts({{"workouts", QJsonArray{run}}});
        QVERIFY(lines[0].startsWith("Бег: ") && lines[0].endsWith("30 мин"));
    }

    void galleryWithoutAccountShowsWhy() {
        media::Api api("http://127.0.0.1:1", [] { return QString(); });
        media::Uploader uploader(api);
        GalleryPage page(api, uploader, {});
        page.show();
        bool explained = false;
        for (QLabel *label : page.findChildren<QLabel *>("error"))
            explained |= label->text() == "Войдите на сервер синхронизации";
        QVERIFY(explained);
        // A failed upload offers a retry and removal.
        uploader.add({"missing.jpg"});
        QTRY_VERIFY(page.findChild<QPushButton *>("retry"));
        page.findChild<QPushButton *>("cancel")->click();
        QVERIFY(uploader.uploads().isEmpty());
    }

    void galleryAsksForThePin() {
        QTemporaryDir dir;
        media::GalleryLock lock(dir.filePath("lock.json"));
        media::Api api("http://127.0.0.1:1", [] { return QString(); });
        media::Uploader uploader(api);
        auto *page = new GalleryPage(api, uploader, {});
        GalleryGate gate(lock, page);
        gate.resize(600, 400);
        gate.show();
        auto *pin = gate.findChild<QLineEdit *>("pin");
        const auto enter = [pin](const char *digits) { QTest::keyClicks(pin, digits); };

        enter("1234");
        enter("1111"); // does not match
        QVERIFY(!lock.hasPin());
        enter("1234");
        enter("1234");
        QVERIFY(lock.hasPin());
        QVERIFY(page->isVisible());

        gate.lock();
        QVERIFY(!page->isVisible());
        const QString screenshot = qEnvironmentVariable("CM_SCREENSHOT");
        if (!screenshot.isEmpty())
            gate.grab().save(screenshot + ".lock.png");
        enter("0000");
        QVERIFY(!page->isVisible());
        enter("1234");
        QVERIFY(page->isVisible());
    }

    void wrongPinsHaveToWait() {
        QTemporaryDir dir;
        qint64 now = 1'000'000;
        media::GalleryLock lock(dir.filePath("lock.json"), [&] { return now; });
        using Result = media::GalleryLock::Result;
        QVERIFY(lock.setPin("1234"));
        for (int i = 0; i < 4; ++i)
            QVERIFY(lock.check("0000") == Result::Wrong);
        QVERIFY(lock.check("0000") == Result::Wait);
        QVERIFY(lock.check("1234") == Result::Wait);
        QCOMPARE(lock.waitSecs(), 30);
        now += 30'000;
        QVERIFY(lock.check("1234") == Result::Ok);
        QVERIFY(lock.check("0000") == Result::Wrong);
        lock.clear();
        QVERIFY(!lock.hasPin());
    }

    void tilesFillTheWidthAndReportClicks() {
        ui::Thumbs thumbs({});
        ui::TileGrid grid(thumbs, 110);
        grid.resize(500, 10);
        grid.setTiles({{{}, false, {}, {}, {}}, {{}, true, {}, {}, {}}, {{}, false, {}, {}, {}},
                       {{}, false, {}, {}, {}}, {{}, false, {}, {}, {}}});
        grid.show();
        QVERIFY(QTest::qWaitForWindowExposed(&grid));
        // Four columns of 122 px fit, so the fifth tile starts a second row.
        QVERIFY(grid.tileRect(4).top() > grid.tileRect(3).bottom());
        QCOMPARE(grid.height(), grid.tileRect(4).bottom() + 1);
        int clicked = -1;
        grid.clicked = [&](int i) { clicked = i; };
        QTest::mouseClick(&grid, Qt::LeftButton, {}, grid.tileRect(1).center());
        QCOMPARE(clicked, 1);
    }

    void screenshotMainScreens() {
        const QString path = qEnvironmentVariable("CM_SCREENSHOT");
        if (path.isEmpty())
            QSKIP("CM_SCREENSHOT is not set");
        ui::applyTheme(*qApp);
        auto db = Db::open(":memory:");
        const Settings settings;
        const QDate now = QDate::currentDate();
        for (int i = 0; i < 12; ++i) {
            const QString date = now.addDays(-i).toString(Qt::ISODate);
            QVERIFY(days::saveNotes(*db, settings, date, QString::number(80 + i % 4 * 0.4), {}));
            days::setStatus(*db, settings, date,
                            i % 3 == 1 ? "skipped" : i % 5 == 4 ? "pending" : "done");
        }
        db->applyRemoteSteps({now.toString(Qt::ISODate), 6400, 1});
        db->applyRemoteHealth(
            {now.toString(Qt::ISODate),
             QJsonObject{{"hr_avg", 68}, {"hr_min", 52}, {"hr_max", 131}, {"sleep_min", 425}}, 1});
        CalendarPage calendar(*db, settings, {});
        calendar.setAttribute(Qt::WA_StyledBackground);
        calendar.resize(900, 760);
        QVERIFY(calendar.grab().save(path + ".calendar.png"));
        SettingsPage page({});
        Settings shown = settings;
        shown.games = {{"Minecraft.exe", GameKind::Casual, "Esc"}};
        page.load(shown, true);
        page.resize(900, 1250);
        QVERIFY(page.grab().save(path + ".settings.png"));
    }

    // Saves a picture of the exercises screen when CM_SCREENSHOT is set.
    void screenshot() {
        const QString path = qEnvironmentVariable("CM_SCREENSHOT");
        if (path.isEmpty())
            QSKIP("CM_SCREENSHOT is not set");
        ui::applyTheme(*qApp);
        auto db = Db::open(":memory:");
        const Settings settings;
        days::addExtraTask(*db, settings, "Пресс", 20);
        days::setTaskDone(*db, settings, "squats", true);
        QWidget page;
        page.setObjectName("overlay");
        page.setAttribute(Qt::WA_StyledBackground);
        auto *layout = new QVBoxLayout(&page);
        layout->addWidget(new TodayForm(*db, settings, {}), 0, Qt::AlignCenter);
        page.resize(800, 720);
        QVERIFY(page.grab().save(path));

        QWidget rest;
        rest.setObjectName("overlay");
        rest.setAttribute(Qt::WA_StyledBackground);
        auto *restLayout = new QVBoxLayout(&rest);
        restLayout->addWidget(new RestView(false, {}, {}), 0, Qt::AlignCenter);
        rest.resize(800, 720);
        QVERIFY(rest.grab().save(path + ".rest.png"));
    }
};

QTEST_MAIN(UiTest)
#include "ui_test.moc"
