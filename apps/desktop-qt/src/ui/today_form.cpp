#include "today_form.h"

#include <QCheckBox>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QPlainTextEdit>
#include <QPushButton>
#include <QSpinBox>
#include <QVBoxLayout>

TodayForm::TodayForm(cm::Db &db, const cm::Settings &settings, Events events, QWidget *parent)
    : QWidget(parent), db_(db), settings_(settings), events_(std::move(events)) {
    setObjectName("today");
    setFixedWidth(560);
    auto *layout = new QVBoxLayout(this);
    layout->setSpacing(12);

    summary_ = new QLabel;
    summary_->setObjectName("muted");
    tasks_ = new QVBoxLayout;

    extraTitle_ = new QLineEdit;
    extraTitle_->setObjectName("extraTitle");
    extraTitle_->setPlaceholderText("Ещё упражнение на сегодня");
    extraCount_ = new QSpinBox;
    extraCount_->setRange(1, 10000);
    extraCount_->setValue(10);
    extraCount_->setAccessibleName("Количество");
    auto *add = new QPushButton("Добавить");
    add->setObjectName("add");
    add->setAutoDefault(false);
    auto *extra = new QHBoxLayout;
    extra->addWidget(extraTitle_, 1);
    extra->addWidget(extraCount_);
    extra->addWidget(add);

    weight_ = new QLineEdit;
    weight_->setObjectName("weight");
    weight_->setPlaceholderText("80.5");
    weight_->setMaximumWidth(160);
    comment_ = new QPlainTextEdit;
    comment_->setPlaceholderText("Что делал дополнительно");
    comment_->setFixedHeight(90);

    error_ = new QLabel;
    error_->setObjectName("error");
    error_->setWordWrap(true);
    error_->hide();

    done_ = new QPushButton("Готово");
    done_->setObjectName("done");
    auto *skip = new QPushButton("Пропустить на этот раз");
    skip->setObjectName("skip");
    auto *actions = new QHBoxLayout;
    actions->addWidget(done_);
    actions->addWidget(skip);
    actions->addStretch();

    auto *hint = new QLabel("Если пропустить и ничего не сделать, день будет отмечен как пропущенный.");
    hint->setObjectName("muted");
    hint->setWordWrap(true);

    layout->addWidget(summary_);
    layout->addLayout(tasks_);
    layout->addLayout(extra);
    layout->addWidget(new QLabel("Вес, кг (необязательно)"));
    layout->addWidget(weight_);
    layout->addWidget(new QLabel("Комментарий (необязательно)"));
    layout->addWidget(comment_);
    layout->addWidget(error_);
    layout->addLayout(actions);
    layout->addWidget(hint);

    connect(add, &QPushButton::clicked, this, [this] { addExtra(); });
    connect(extraTitle_, &QLineEdit::returnPressed, this, [this] { addExtra(); });
    connect(done_, &QPushButton::clicked, this, [this] { submit("done"); });
    connect(skip, &QPushButton::clicked, this, [this] { submit("skipped"); });

    reload();
}

void TodayForm::reload() {
    const cm::DayRecord day = cm::days::todayRecord(db_, settings_);
    const QString weight = day.weightKg ? QString::number(*day.weightKg) : QString();
    if (weight_->text() == shownWeight_)
        weight_->setText(weight);
    if (comment_->toPlainText() == shownComment_)
        comment_->setPlainText(day.comment);
    shownWeight_ = weight;
    shownComment_ = day.comment;
    showDay(day);
}

void TodayForm::showDay(const cm::DayRecord &day) {
    while (QLayoutItem *item = tasks_->takeAt(0)) {
        // The widget being rebuilt may be the one that emitted the current signal.
        item->widget()->hide();
        item->widget()->deleteLater();
        delete item;
    }
    int remaining = 0;
    for (const cm::DayTask &task : day.tasks) {
        remaining += task.done ? 0 : 1;
        auto *row = new QWidget;
        auto *line = new QHBoxLayout(row);
        line->setContentsMargins(0, 0, 0, 0);
        auto *box = new QCheckBox(QString("%1: %2").arg(task.title).arg(task.count));
        box->setObjectName("task");
        box->setChecked(task.done);
        line->addWidget(box, 1);
        const QString id = task.id;
        connect(box, &QCheckBox::toggled, this, [this, id](bool checked) {
            showDay(cm::days::setTaskDone(db_, settings_, id, checked));
            notifyChanged();
        });
        if (task.extra) {
            auto *remove = new QPushButton("Убрать");
            remove->setObjectName("remove");
            line->addWidget(remove);
            connect(remove, &QPushButton::clicked, this, [this, id] {
                showDay(cm::days::removeExtraTask(db_, settings_, id));
                notifyChanged();
            });
        }
        tasks_->addWidget(row);
    }
    if (day.status == "done")
        summary_->setText("Сегодня уже выполнено");
    else if (day.status == "skipped")
        summary_->setText("Сегодня пропущено");
    else
        summary_->setText(QString("Осталось: %1").arg(remaining));
    done_->setEnabled(cm::days::allDone(day));
}

void TodayForm::addExtra() {
    error_->hide();
    QString error;
    const auto day = cm::days::addExtraTask(db_, settings_, extraTitle_->text(),
                                            extraCount_->value(), &error);
    if (!day) {
        error_->setText(error);
        error_->show();
        return;
    }
    extraTitle_->clear();
    showDay(*day);
    notifyChanged();
}

void TodayForm::submit(const QString &status) {
    error_->hide();
    QString error;
    std::optional<double> weight;
    if (cm::days::parseWeight(weight_->text(), weight, &error)
        && cm::days::finalize(db_, settings_, status, weight, comment_->toPlainText(), &error)) {
        if (events_.finished)
            events_.finished();
        return;
    }
    error_->setText(error);
    error_->show();
}

void TodayForm::notifyChanged() {
    if (events_.changed)
        events_.changed();
}
