#include "controller.h"
#include "game_watch.h"
#include "hotkeys.h"
#include "ui/calendar_page.h"
#include "ui/gallery_gate.h"
#include "ui/gallery_page.h"
#include "ui/main_window.h"
#include "ui/settings_page.h"
#include "ui/theme.h"
#include "update/auto_update.h"
#include "win/autostart.h"
#include "win/session.h"
#include "win/single_instance.h"

#include <QApplication>
#include <QMenu>
#include <QMessageBox>
#include <QStandardPaths>
#include <QStyle>
#include <QSystemTrayIcon>

#include <algorithm>

int main(int argc, char *argv[]) {
    // A second copy would fight the first one for the hotkeys and the overlays.
    if (!win::claimSingleInstance())
        return 0;
    QApplication app(argc, argv);
    app.setApplicationName("control-myself");
    app.setApplicationVersion(CM_VERSION);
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
    QAction *open = menu.addAction("Открыть");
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
    controller.applyHotkeys = [&] {
        hotkeys.clear();
        const cm::Settings &settings = controller.settings();
        QStringList refused;
        if (!hotkeys.add(settings.toggleHotkey, [toggle] { toggle->toggle(); }))
            refused << settings.toggleHotkey;
        if (!hotkeys.add(settings.emergencyHotkey, [&] { controller.emergencyClose(); }))
            refused << settings.emergencyHotkey;
        return refused;
    };
    const QStringList refused = controller.applyHotkeys();
    if (!refused.isEmpty())
        tray.showMessage("control-myself", "Не удалось занять хоткеи: " + refused.join(", "),
                         QSystemTrayIcon::Warning);

    auto *calendar = new CalendarPage(*db, controller.settings(), [&] { controller.onDayEdited(); });
    auto *settingsPage = new SettingsPage({
        .save =
            [&](const cm::Settings &edited, bool launch) {
                win::autostart::setEnabled(launch);
                return controller.saveSettings(edited);
            },
        .previewRest = [&] { controller.showRest(); },
        .syncNow = [&](auto done) { controller.syncNow(done); },
        .logout = [&] { controller.logout(); },
    });
    auto *gallery = new GalleryPage(
        controller.mediaApi(), controller.uploader(),
        QStandardPaths::writableLocation(QStandardPaths::CacheLocation) + "/thumbs");
    cm::media::GalleryLock galleryLock(dataDir + "/gallery_lock.json");
    auto *galleryGate = new GalleryGate(galleryLock, gallery);
    MainWindow window(calendar, galleryGate, settingsPage, [&] { controller.showLogin(); });

    const auto loadAccount = [&] {
        settingsPage->load(controller.settings(), win::autostart::isEnabled());
        window.setLoggedIn(controller.loggedIn());
    };
    loadAccount();
    controller.accountChanged = [&] {
        // Logging out is how a forgotten PIN is reset.
        if (!controller.loggedIn()) {
            galleryLock.clear();
            galleryGate->lock();
        }
        loadAccount();
        gallery->reset();
    };
    controller.mediaChanged = [gallery] { gallery->mediaChanged(); };
    controller.daysChanged = [calendar] { calendar->reload(); };
    controller.gameAdded = [settingsPage](const cm::Game &game) { settingsPage->putGame(game); };
    controller.eyesBreakChanged = [toggle, settingsPage](bool enabled) {
        toggle->setChecked(enabled);
        settingsPage->setEyesBreak(enabled);
    };
    const auto openWindow = [&] {
        calendar->reload();
        window.open();
    };
    QObject::connect(open, &QAction::triggered, &window, openWindow);
    QObject::connect(&tray, &QSystemTrayIcon::activated, &window,
                     [openWindow](QSystemTrayIcon::ActivationReason reason) {
                         if (reason == QSystemTrayIcon::Trigger
                             || reason == QSystemTrayIcon::DoubleClick)
                             openWindow();
                     });

    win::autostart::refresh();
    controller.startSync();
    win::SessionWatcher session([&] { controller.requestExercisesIfDue(); });
    GameWatch watch(controller);
    // A restart for an update must not interrupt anything.
    controller.releaseAnnounced = cm::update::start(&app, [&controller] {
        const QWidgetList widgets = QApplication::topLevelWidgets();
        const bool onScreen = std::any_of(widgets.cbegin(), widgets.cend(),
                                          [](const QWidget *w) { return w->isVisible(); });
        const auto &uploads = controller.uploader().uploads();
        const bool uploading = std::any_of(uploads.cbegin(), uploads.cend(),
                                           [](const auto &u) { return u.error.isEmpty(); });
        return !onScreen && !uploading && !controller.gameRunning();
    });

    return app.exec();
}
