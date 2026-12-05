#include "settings_page.h"

#include <QCheckBox>
#include <QComboBox>
#include <QFormLayout>
#include <QGroupBox>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QPointer>
#include <QPushButton>
#include <QRegularExpression>
#include <QScrollArea>
#include <QSpinBox>
#include <QTimeEdit>
#include <QUuid>
#include <QVBoxLayout>

namespace {

QLabel *note(const QString &text) {
    auto *label = new QLabel(text);
    label->setObjectName("muted");
    label->setWordWrap(true);
    return label;
}

QSpinBox *spin(int min, int max) {
    auto *box = new QSpinBox;
    box->setRange(min, max);
    box->setMaximumWidth(140);
    return box;
}

QVBoxLayout *group(QVBoxLayout *page, const QString &title) {
    auto *box = new QGroupBox(title);
    page->addWidget(box);
    return new QVBoxLayout(box);
}

void clear(QLayout *layout) {
    while (QLayoutItem *item = layout->takeAt(0)) {
        delete item->widget();
        delete item;
    }
}

template <typename T> QList<T *> rows(const QVBoxLayout *layout) {
    QList<T *> result;
    for (int i = 0; i < layout->count(); ++i)
        if (auto *row = dynamic_cast<T *>(layout->itemAt(i)->widget()))
            result << row;
    return result;
}

// Detached at once so the row is no longer read, destroyed after its click handler.
void removeRow(QWidget *row) {
    row->hide();
    row->parentWidget()->layout()->removeWidget(row);
    row->setParent(nullptr);
    row->deleteLater();
}

class TaskRow : public QWidget {
public:
    explicit TaskRow(const cm::Task &task) : id_(task.id) {
        title_ = new QLineEdit(task.title);
        title_->setObjectName("taskTitle");
        title_->setPlaceholderText("Название");
        count_ = spin(1, 10000);
        count_->setValue(task.count);
        auto *remove = new QPushButton("Удалить");
        remove->setObjectName("removeTask");
        auto *layout = new QHBoxLayout(this);
        layout->setContentsMargins(0, 0, 0, 0);
        layout->addWidget(title_, 1);
        layout->addWidget(count_);
        layout->addWidget(remove);
        connect(remove, &QPushButton::clicked, this, [this] { removed = true; hide(); });
    }

    bool removed = false;
    cm::Task value() const { return {id_, title_->text(), count_->value()}; }

private:
    QString id_;
    QLineEdit *title_;
    QSpinBox *count_;
};

class GameRow : public QWidget {
public:
    explicit GameRow(const cm::Game &game) : exe_(game.exe) {
        auto *name = new QLabel(game.exe);
        name->setTextFormat(Qt::PlainText);
        kind_ = new QComboBox;
        kind_->addItem("Требует концентрации (всё после игры)");
        kind_->addItem("Без постоянного внимания (отдых как обычно)");
        key_ = new QLineEdit;
        key_->setMaximumWidth(80);
        auto *remove = new QPushButton("Удалить");
        auto *layout = new QHBoxLayout(this);
        layout->setContentsMargins(0, 0, 0, 0);
        layout->addWidget(name, 1);
        layout->addWidget(kind_);
        layout->addWidget(new QLabel("Пауза"));
        layout->addWidget(key_);
        layout->addWidget(remove);
        setValue(game);
        connect(remove, &QPushButton::clicked, this, [this] { removed = true; hide(); });
    }

    bool removed = false;
    const QString &exe() const { return exe_; }

    void setValue(const cm::Game &game) {
        removed = false;
        show();
        kind_->setCurrentIndex(game.kind == cm::GameKind::Casual ? 1 : 0);
        key_->setText(game.pauseKey);
    }

    cm::Game value() const {
        const auto kind = kind_->currentIndex() == 1 ? cm::GameKind::Casual : cm::GameKind::Focus;
        return {exe_, kind, key_->text().trimmed()};
    }

private:
    QString exe_;
    QComboBox *kind_;
    QLineEdit *key_;
};

} // namespace

SettingsPage::SettingsPage(Events events, QWidget *parent)
    : QWidget(parent), events_(std::move(events)) {
    auto *content = new QWidget;
    auto *page = new QVBoxLayout(content);
    page->setSpacing(12);

    auto *exercises = group(page, "Упражнения");
    tasks_ = new QVBoxLayout;
    auto *addTask = new QPushButton("Добавить упражнение");
    addTask->setObjectName("addTask");
    exercises->addLayout(tasks_);
    exercises->addWidget(addTask, 0, Qt::AlignLeft);

    auto *steps = new QFormLayout;
    stepsGoal_ = spin(0, 1'000'000);
    stepsGoal_->setSingleStep(500);
    steps->addRow("Цель на день, шагов", stepsGoal_);
    group(page, "Шаги")->addLayout(steps);

    auto *time = group(page, "Время упражнений");
    auto *timeForm = new QFormLayout;
    exerciseTime_ = new QTimeEdit;
    exerciseTime_->setDisplayFormat("HH:mm");
    exerciseTime_->setMaximumWidth(140);
    timeForm->addRow("Показывать окно с тренировкой в", exerciseTime_);
    time->addLayout(timeForm);
    time->addWidget(note("Окно появляется в это время (если не запущена игра, тогда после неё). "
                         "Если компьютер включили позже, окно покажется при запуске или "
                         "разблокировке. День выполнен или пропущен - не показывается."));

    auto *rest = group(page, "Отдых для глаз");
    eyesBreak_ = new QCheckBox("Включён");
    auto *restForm = new QFormLayout;
    interval_ = spin(1, 1440);
    duration_ = spin(5, 3600);
    grace_ = spin(0, 1440);
    restForm->addRow("Интервал, минут", interval_);
    restForm->addRow("Длительность, секунд", duration_);
    restForm->addRow("Пауза после закрытия игры, минут", grace_);
    auto *preview = new QPushButton("Показать экран отдыха сейчас");
    rest->addWidget(eyesBreak_);
    rest->addLayout(restForm);
    rest->addWidget(note("Таймер идёт всегда. Пока запущена игра «Требует концентрации» (или любое "
                         "fullscreen-приложение), тренировка и отдых не показываются, а появляются "
                         "через эту паузу после её закрытия. Если игру перезапустить раньше, отсчёт "
                         "начнётся заново."));
    rest->addWidget(preview, 0, Qt::AlignLeft);

    auto *games = group(page, "Игры");
    games_ = new QVBoxLayout;
    newGame_ = new QLineEdit;
    newGame_->setObjectName("newGame");
    newGame_->setPlaceholderText("dota2.exe");
    newGame_->setMaximumWidth(220);
    auto *addGame = new QPushButton("Добавить игру");
    gameError_ = new QLabel;
    gameError_->setObjectName("error");
    auto *addRow = new QHBoxLayout;
    addRow->addWidget(newGame_);
    addRow->addWidget(addGame);
    addRow->addWidget(gameError_, 1);
    games->addLayout(games_);
    games->addLayout(addRow);
    games->addWidget(note("Клавиша паузы перед отдыхом и «после игры» работают для игр из этого "
                          "списка. Имя файла видно в диспетчере задач (вкладка «Подробности»). "
                          "После добавления нажмите «Сохранить»."));

    auto *hotkeys = new QFormLayout;
    toggleHotkey_ = new QLineEdit;
    emergencyHotkey_ = new QLineEdit;
    hotkeys->addRow("Вкл/выкл отдых", toggleHotkey_);
    hotkeys->addRow("Аварийно закрыть оверлей", emergencyHotkey_);
    group(page, "Хоткеи")->addLayout(hotkeys);

    auto *system = group(page, "Система");
    autostart_ = new QCheckBox("Запускать при входе в Windows");
    excludedUsers_ = new QLineEdit;
    system->addWidget(autostart_);
    system->addWidget(new QLabel("Пользователи без упражнений (через запятую)"));
    system->addWidget(excludedUsers_);

    auto *saveButton = new QPushButton("Сохранить");
    saveButton->setObjectName("save");
    status_ = new QLabel;
    status_->setObjectName("muted");
    status_->setWordWrap(true);
    auto *saveRow = new QHBoxLayout;
    saveRow->addWidget(saveButton);
    saveRow->addWidget(status_, 1);
    page->addLayout(saveRow);

    auto *sync = group(page, "Синхронизация");
    account_ = new QLabel;
    account_->setTextFormat(Qt::PlainText);
    auto *syncButton = new QPushButton("Синхронизировать");
    auto *logout = new QPushButton("Выйти");
    auto *syncRow = new QHBoxLayout;
    syncRow->addWidget(syncButton);
    syncRow->addWidget(logout);
    syncRow->addStretch();
    syncStatus_ = note({});
    sync->addWidget(account_);
    sync->addLayout(syncRow);
    sync->addWidget(syncStatus_);
    page->addStretch();

    auto *scroll = new QScrollArea;
    scroll->setWidgetResizable(true);
    scroll->setFrameShape(QFrame::NoFrame);
    scroll->setWidget(content);
    auto *layout = new QVBoxLayout(this);
    layout->setContentsMargins(0, 0, 0, 0);
    layout->addWidget(scroll);

    connect(addTask, &QPushButton::clicked, this, [this] {
        addTaskRow({QUuid::createUuid().toString(QUuid::WithoutBraces), {}, 10});
    });
    connect(addGame, &QPushButton::clicked, this, [this] { addGameByName(); });
    connect(newGame_, &QLineEdit::returnPressed, this, [this] { addGameByName(); });
    connect(preview, &QPushButton::clicked, this, [this] {
        if (events_.previewRest)
            events_.previewRest();
    });
    connect(saveButton, &QPushButton::clicked, this, [this] { save(); });
    connect(syncButton, &QPushButton::clicked, this, [this] {
        if (!events_.syncNow)
            return;
        syncStatus_->setText("Синхронизация...");
        QPointer<QLabel> label(syncStatus_);
        events_.syncNow([label](const QString &error) {
            if (label)
                label->setText(error.isEmpty() ? QString("Синхронизировано") : error);
        });
    });
    connect(logout, &QPushButton::clicked, this, [this] {
        if (events_.logout)
            events_.logout();
    });
}

void SettingsPage::load(const cm::Settings &s, bool autostart) {
    base_ = s;
    clear(tasks_);
    for (const cm::Task &task : s.tasks)
        addTaskRow(task);
    clear(games_);
    for (const cm::Game &game : s.games)
        addGameRow(game);
    stepsGoal_->setValue(s.stepsGoal);
    const QTime time = QTime::fromString(s.exerciseTime.trimmed(), "H:mm");
    exerciseTime_->setTime(time.isValid() ? time : QTime(22, 0));
    eyesBreak_->setChecked(s.eyesBreakEnabled);
    interval_->setValue(s.breakIntervalMin);
    duration_->setValue(s.breakDurationSec);
    grace_->setValue(s.gameGraceMin);
    toggleHotkey_->setText(s.toggleHotkey);
    emergencyHotkey_->setText(s.emergencyHotkey);
    autostart_->setChecked(autostart);
    excludedUsers_->setText(s.excludedUsers.join(", "));
    account_->setText("Вы вошли как " + s.syncUsername);
    status_->clear();
    syncStatus_->clear();
    gameError_->clear();
    newGame_->clear();
}

void SettingsPage::setEyesBreak(bool enabled) {
    eyesBreak_->setChecked(enabled);
}

void SettingsPage::putGame(const cm::Game &game) {
    for (GameRow *row : rows<GameRow>(games_)) {
        if (row->exe().compare(game.exe, Qt::CaseInsensitive) == 0) {
            row->setValue(game);
            return;
        }
    }
    addGameRow(game);
}

cm::Settings SettingsPage::edited() const {
    cm::Settings s = base_;
    s.tasks.clear();
    for (const TaskRow *row : rows<TaskRow>(tasks_))
        if (!row->removed)
            s.tasks.append(row->value());
    s.games.clear();
    for (const GameRow *row : rows<GameRow>(games_))
        if (!row->removed)
            s.games.append(row->value());
    s.stepsGoal = stepsGoal_->value();
    s.exerciseTime = exerciseTime_->time().toString("HH:mm");
    s.eyesBreakEnabled = eyesBreak_->isChecked();
    s.breakIntervalMin = interval_->value();
    s.breakDurationSec = duration_->value();
    s.gameGraceMin = grace_->value();
    s.toggleHotkey = toggleHotkey_->text().trimmed();
    s.emergencyHotkey = emergencyHotkey_->text().trimmed();
    s.excludedUsers.clear();
    for (const QString &user : excludedUsers_->text().split(',', Qt::SkipEmptyParts))
        if (!user.trimmed().isEmpty())
            s.excludedUsers << user.trimmed();
    return s;
}

void SettingsPage::addTaskRow(const cm::Task &task) {
    tasks_->addWidget(new TaskRow(task));
}

void SettingsPage::addGameRow(const cm::Game &game) {
    games_->addWidget(new GameRow(game));
}

// By executable name, e.g. `dota2` or `dota2.exe`.
void SettingsPage::addGameByName() {
    QString exe = newGame_->text().trimmed();
    if (exe.isEmpty())
        return;
    static const QRegularExpression extension("\\.[A-Za-z0-9]+$");
    if (!extension.match(exe).hasMatch())
        exe += ".exe";
    for (const GameRow *row : rows<GameRow>(games_)) {
        if (!row->removed && row->exe().compare(exe, Qt::CaseInsensitive) == 0) {
            gameError_->setText(exe + " уже в списке");
            return;
        }
    }
    putGame({exe, cm::GameKind::Focus, "Esc"});
    newGame_->clear();
    gameError_->clear();
}

void SettingsPage::save() {
    if (!events_.save)
        return;
    base_ = edited();
    const QString error = events_.save(base_, autostart_->isChecked());
    status_->setText(error.isEmpty() ? QString("Сохранено") : error);
}
