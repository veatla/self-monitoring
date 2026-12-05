#include "ui/dialogs.h"
#include "ui/login_dialog.h"
#include "ui/theme.h"
#include "ui/today_form.h"

#include <QApplication>
#include <QCheckBox>
#include <QLineEdit>
#include <QPushButton>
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
    }
};

QTEST_MAIN(UiTest)
#include "ui_test.moc"
