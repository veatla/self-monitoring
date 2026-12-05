#include "snooze_bar.h"

#include <QComboBox>
#include <QHBoxLayout>
#include <QPushButton>

namespace {

QString label(int minutes) {
    if (minutes < 60)
        return QString("%1 мин").arg(minutes);
    if (minutes % 60 == 0)
        return QString("%1 ч").arg(minutes / 60);
    return QString("%1 ч %2 мин").arg(minutes / 60).arg(minutes % 60);
}

} // namespace

SnoozeBar::SnoozeBar(bool gameRunning, Snooze snooze, QWidget *parent) : QWidget(parent) {
    auto *layout = new QHBoxLayout(this);
    layout->setContentsMargins(0, 0, 0, 0);
    if (gameRunning) {
        auto *later = new QPushButton("Напомнить потом");
        connect(later, &QPushButton::clicked, this, [snooze] { snooze(std::nullopt); });
        layout->addWidget(later);
    } else {
        auto *options = new QComboBox;
        options->setAccessibleName("Через сколько напомнить");
        for (int m : {5, 10, 15, 20, 30, 45, 60, 75, 90})
            options->addItem(label(m), m);
        options->setCurrentIndex(options->findData(15));
        auto *button = new QPushButton("Напомнить через");
        connect(button, &QPushButton::clicked, this,
                [snooze, options] { snooze(options->currentData().toInt()); });
        layout->addWidget(button);
        layout->addWidget(options);
    }
    layout->addStretch();
}
