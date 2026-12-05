#include "calendar_page.h"

#include "core/health.h"
#include "line_chart.h"

#include <QCalendarWidget>
#include <QGroupBox>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QPainter>
#include <QPlainTextEdit>
#include <QProgressBar>
#include <QPushButton>
#include <QScrollArea>
#include <QTextCharFormat>
#include <QVBoxLayout>

#include <algorithm>

namespace {

const QColor kDone("#007a55"), kSkipped("#bb4d00"), kPending("#27272a");

QString statusLabel(const QString &status) {
    if (status == "done")
        return "Выполнено";
    if (status == "skipped")
        return "Пропущено";
    return "Не выполнено";
}

QLabel *legend(const QColor &color, const QString &text) {
    return new QLabel(QString("<span style='color:%1'>■</span> %2").arg(color.name(), text));
}

} // namespace

class DayCalendar : public QCalendarWidget {
public:
    explicit DayCalendar(const QHash<QString, cm::DayRecord> &records) : records_(records) {
        setLocale(QLocale(QLocale::Russian));
        setFirstDayOfWeek(Qt::Monday);
        setVerticalHeaderFormat(QCalendarWidget::NoVerticalHeader);
        setMinimumHeight(300);
        // Weekends look like any other day.
        const QTextCharFormat plain = weekdayTextFormat(Qt::Monday);
        setWeekdayTextFormat(Qt::Saturday, plain);
        setWeekdayTextFormat(Qt::Sunday, plain);
    }

    void refresh() { updateCells(); }

protected:
    void paintCell(QPainter *painter, const QRect &rect, QDate date) const override {
        const bool inMonth = date.month() == monthShown();
        const QRectF cell = QRectF(rect).adjusted(2, 2, -2, -2);
        painter->save();
        painter->setRenderHint(QPainter::Antialiasing);
        painter->fillRect(rect, QColor("#18181b"));
        const auto record = records_.constFind(date.toString(Qt::ISODate));
        if (inMonth && record != records_.cend()) {
            painter->setPen(Qt::NoPen);
            painter->setBrush(record->status == "done"      ? kDone
                              : record->status == "skipped" ? kSkipped
                                                            : kPending);
            painter->drawRoundedRect(cell, 6, 6);
        }
        if (date == selectedDate()) {
            painter->setPen(QPen(QColor("#fafafa"), 2));
            painter->setBrush(Qt::NoBrush);
            painter->drawRoundedRect(cell, 6, 6);
        }
        QFont font = painter->font();
        font.setBold(date == QDate::currentDate());
        font.setUnderline(date == QDate::currentDate());
        painter->setFont(font);
        painter->setPen(inMonth ? QColor("#fafafa") : QColor("#52525c"));
        painter->drawText(rect, Qt::AlignCenter, QString::number(date.day()));
        painter->restore();
    }

private:
    const QHash<QString, cm::DayRecord> &records_;
};

CalendarPage::CalendarPage(cm::Db &db, const cm::Settings &settings, std::function<void()> changed,
                           QWidget *parent)
    : QWidget(parent), db_(db), settings_(settings), changed_(std::move(changed)) {
    auto *calendarBox = new QGroupBox("Календарь");
    calendar_ = new DayCalendar(records_);
    auto *todayButton = new QPushButton("Сегодня");
    auto *legendRow = new QHBoxLayout;
    legendRow->addWidget(legend(kDone, "выполнено"));
    legendRow->addWidget(legend(kSkipped, "пропущено"));
    legendRow->addWidget(legend(QColor("#52525c"), "не выполнено"));
    legendRow->addStretch();
    legendRow->addWidget(todayButton);
    auto *calendarLayout = new QVBoxLayout(calendarBox);
    calendarLayout->addWidget(calendar_);
    calendarLayout->addLayout(legendRow);
    calendarLayout->addStretch();

    auto *dayBox = new QGroupBox("День");
    title_ = new QLabel;
    title_->setObjectName("heading");
    status_ = new QLabel;
    status_->setObjectName("muted");
    stepsText_ = new QLabel;
    steps_ = new QProgressBar;
    steps_->setTextVisible(false);
    steps_->setFixedHeight(8);
    health_ = new QLabel;
    health_->setWordWrap(true);
    tasks_ = new QLabel;
    tasks_->setWordWrap(true);
    tasks_->setTextFormat(Qt::PlainText);
    auto *marks = new QHBoxLayout;
    const auto markButton = [&](const QString &text, const QString &status) {
        auto *button = new QPushButton(text);
        button->setObjectName(status);
        connect(button, &QPushButton::clicked, this, [this, status] { mark(status); });
        marks->addWidget(button);
    };
    markButton("Выполнено", "done");
    markButton("Пропущено", "skipped");
    markButton("Сбросить", "pending");
    marks->addStretch();
    weight_ = new QLineEdit;
    weight_->setObjectName("weight");
    weight_->setMaximumWidth(140);
    comment_ = new QPlainTextEdit;
    comment_->setFixedHeight(90);
    auto *save = new QPushButton("Сохранить");
    save->setObjectName("save");
    message_ = new QLabel;
    message_->setObjectName("muted");
    message_->setWordWrap(true);
    auto *saveRow = new QHBoxLayout;
    saveRow->addWidget(save);
    saveRow->addWidget(message_, 1);

    auto *dayLayout = new QVBoxLayout(dayBox);
    for (QWidget *w : std::initializer_list<QWidget *>{title_, status_, stepsText_, steps_,
                                                       health_, tasks_})
        dayLayout->addWidget(w);
    dayLayout->addLayout(marks);
    dayLayout->addWidget(new QLabel("Вес, кг"));
    dayLayout->addWidget(weight_);
    dayLayout->addWidget(new QLabel("Комментарий"));
    dayLayout->addWidget(comment_);
    dayLayout->addLayout(saveRow);
    dayLayout->addStretch();

    chart_ = new LineChart("Вес, кг", "кг");

    auto *columns = new QHBoxLayout;
    columns->addWidget(calendarBox, 1);
    columns->addWidget(dayBox, 1);
    auto *content = new QWidget;
    auto *contentLayout = new QVBoxLayout(content);
    contentLayout->addLayout(columns);
    contentLayout->addWidget(chart_);

    auto *scroll = new QScrollArea;
    scroll->setWidgetResizable(true);
    scroll->setFrameShape(QFrame::NoFrame);
    scroll->setWidget(content);
    auto *layout = new QVBoxLayout(this);
    layout->setContentsMargins(0, 0, 0, 0);
    layout->addWidget(scroll);

    connect(calendar_, &QCalendarWidget::selectionChanged, this, [this] {
        message_->clear();
        showSelected(false);
    });
    connect(calendar_, &QCalendarWidget::currentPageChanged, this, [this] { load(); });
    connect(todayButton, &QPushButton::clicked, this, [this] { select(QDate::currentDate()); });
    connect(save, &QPushButton::clicked, this, [this] { saveNotes(); });

    load();
    showSelected(false);
}

void CalendarPage::select(const QDate &date) {
    calendar_->setSelectedDate(date);
    calendar_->setCurrentPage(date.year(), date.month());
}

void CalendarPage::reload() {
    load();
    showSelected(true);
}

void CalendarPage::load() {
    const QDate month(calendar_->yearShown(), calendar_->monthShown(), 1);
    // A wide range so the chart has history; the grid only reads the shown month.
    // The selected day is included even when another month is on screen.
    const QDate selected = calendar_->selectedDate();
    const QDate from = std::min(month.addMonths(-3), selected);
    const QDate to = std::max(month.addMonths(1).addDays(-1), selected);
    records_.clear();
    QList<LineChart::Point> weights;
    for (const cm::DayRecord &d :
         db_.daysRange(from.toString(Qt::ISODate), to.toString(Qt::ISODate))) {
        records_.insert(d.date, d);
        if (d.weightKg)
            weights.append({d.date, *d.weightKg});
    }
    if (weights.size() > 90)
        weights.remove(0, weights.size() - 90);
    chart_->setPoints(weights);
    calendar_->refresh();
}

void CalendarPage::showSelected(bool keepEdits) {
    const QDate date = calendar_->selectedDate();
    const QString key = date.toString(Qt::ISODate);
    const auto found = records_.constFind(key);
    const bool exists = found != records_.cend();
    const cm::DayRecord record = exists ? *found : cm::DayRecord{};

    title_->setText(key);
    status_->setText(exists ? statusLabel(record.status) : "Нет записи");

    const int goal = settings_.stepsGoal;
    QString steps = record.steps ? QString::number(*record.steps) : "нет данных";
    if (goal > 0)
        steps += QString(" / %1").arg(goal);
    stepsText_->setText("Шаги: " + steps);
    steps_->setRange(0, std::max(goal, 1));
    steps_->setValue(goal > 0 ? static_cast<int>(std::min<qint64>(record.steps.value_or(0), goal)) : 0);

    const QJsonObject health = record.health.value_or(QJsonObject{});
    QString html = "Здоровье";
    const auto rows = cm::health::rows(health);
    const QStringList workouts = cm::health::workouts(health);
    for (const auto &[label, value] : rows)
        html += QString("<br><span style='color:#9f9fa9'>%1:</span> %2")
                    .arg(label.toHtmlEscaped(), value.toHtmlEscaped());
    for (const QString &line : workouts)
        html += "<br>" + line.toHtmlEscaped();
    if (rows.isEmpty() && workouts.isEmpty())
        html += "<br><span style='color:#9f9fa9'>нет данных</span>";
    health_->setText(html);

    QStringList tasks;
    for (const cm::DayTask &t : record.tasks)
        tasks << QString("%1 %2: %3").arg(t.done ? "✓" : "○", t.title).arg(t.count);
    tasks_->setText(tasks.join('\n'));
    tasks_->setVisible(!tasks.isEmpty());

    const QString weight = record.weightKg ? QString::number(*record.weightKg) : QString();
    if (!keepEdits || weight_->text() == shownWeight_)
        weight_->setText(weight);
    if (!keepEdits || comment_->toPlainText() == shownComment_)
        comment_->setPlainText(record.comment);
    shownWeight_ = weight;
    shownComment_ = record.comment;
}

void CalendarPage::saveNotes() {
    QString error;
    const QString date = calendar_->selectedDate().toString(Qt::ISODate);
    if (!cm::days::saveNotes(db_, settings_, date, weight_->text(), comment_->toPlainText(), &error)) {
        message_->setText(error);
        return;
    }
    load();
    showSelected(false);
    message_->setText("Сохранено");
    if (changed_)
        changed_();
}

void CalendarPage::mark(const QString &status) {
    cm::days::setStatus(db_, settings_, calendar_->selectedDate().toString(Qt::ISODate), status);
    message_->clear();
    reload();
    if (changed_)
        changed_();
}
