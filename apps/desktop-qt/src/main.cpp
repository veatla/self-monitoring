#include "controller.h"
#include "game_watch.h"
#include "hotkeys.h"
#include "ui/theme.h"
#include "win/autostart.h"
#include "win/session.h"

#include <QApplication>
#include <QMenu>
#include <QMessageBox>
#include <QStyle>
#include <QSystemTrayIcon>

int main(int argc, char *argv[]) {
    QApplication app(argc, argv);
    app.setApplicationName("control-myself");
    app.setQuitOnLastWindowClosed(false);
    ui::applyTheme(app);

    // The Tauri app's config dir, so existing data is picked up.
    const QString dataDir = qEnvironmentVariable("APPDATA") + "/com.dadada.self-monitoring";
    const QString settingsPath = dataDir + "/settings.json";
    QString dbError;
    const auto db = cm::Db::open(dataDir + "/control-myself.db", &dbError);
    if (!db) {
        QMessageBox::critical(nullptr, "control-myself", "Не удалось открыть базу: " + dbError);
        return 1;
    }

    Controller controller(*db, cm::Settings::load(settingsPath), settingsPath);

    QMenu menu;
    QAction *toggle = menu.addAction("Отдых для глаз");
    toggle->setCheckable(true);
    toggle->setChecked(controller.settings().eyesBreakEnabled);
    QAction *exercises = menu.addAction("Показать упражнения");
    QAction *rest = menu.addAction("Показать отдых");
    QAction *autostart = menu.addAction("Запускать при входе");
    autostart->setCheckable(true);
    QAction *emergency = menu.addAction("Аварийно закрыть оверлей");
    menu.addSeparator();
    QAction *syncNow = menu.addAction("Синхронизировать");
    QAction *account = menu.addAction("Войти…");
    menu.addSeparator();
    QAction *quit = menu.addAction("Выход");

    controller.eyesBreakChanged = [toggle](bool enabled) { toggle->setChecked(enabled); };
    QObject::connect(toggle, &QAction::toggled, &controller,
                     [&](bool enabled) { controller.setEyesBreak(enabled); });
    QObject::connect(exercises, &QAction::triggered, &controller,
                     [&] { controller.showExercises(); });
    QObject::connect(rest, &QAction::triggered, &controller, [&] { controller.showRest(); });
    QObject::connect(&menu, &QMenu::aboutToShow, autostart,
                     [autostart] { autostart->setChecked(win::autostart::isEnabled()); });
    QObject::connect(autostart, &QAction::triggered, autostart,
                     [](bool enabled) { win::autostart::setEnabled(enabled); });
    QObject::connect(emergency, &QAction::triggered, &controller,
                     [&] { controller.emergencyClose(); });
    QObject::connect(&menu, &QMenu::aboutToShow, account, [&, account, syncNow] {
        account->setText(controller.loggedIn()
                             ? QString("Выйти из аккаунта %1").arg(controller.settings().syncUsername)
                             : QString("Войти…"));
        syncNow->setEnabled(controller.loggedIn());
    });
    QObject::connect(account, &QAction::triggered, &controller, [&] {
        if (controller.loggedIn())
            controller.logout();
        else
            controller.showLogin();
    });
    QObject::connect(quit, &QAction::triggered, &app, [&] {
        controller.emergencyClose();
        app.quit();
    });

    QSystemTrayIcon tray(app.style()->standardIcon(QStyle::SP_ComputerIcon));
    tray.setToolTip("control-myself");
    tray.setContextMenu(&menu);
    tray.show();
    QObject::connect(syncNow, &QAction::triggered, &controller, [&] {
        controller.syncNow([&tray](const QString &error) {
            tray.showMessage("control-myself", error.isEmpty() ? "Синхронизировано" : error,
                             error.isEmpty() ? QSystemTrayIcon::Information
                                             : QSystemTrayIcon::Warning);
        });
    });

    Hotkeys hotkeys;
    const cm::Settings &settings = controller.settings();
    QStringList failed;
    if (!hotkeys.add(settings.toggleHotkey, [toggle] { toggle->toggle(); }))
        failed << settings.toggleHotkey;
    if (!hotkeys.add(settings.emergencyHotkey, [&] { controller.emergencyClose(); }))
        failed << settings.emergencyHotkey;
    if (!failed.isEmpty())
        tray.showMessage("control-myself", "Не удалось занять хоткеи: " + failed.join(", "),
                         QSystemTrayIcon::Warning);

    win::autostart::refresh();
    controller.startSync();
    win::SessionWatcher session([&] { controller.requestExercisesIfDue(); });
    GameWatch watch(controller);

    return app.exec();
}
