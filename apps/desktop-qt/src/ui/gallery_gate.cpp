#include "gallery_gate.h"

#include "gallery_page.h"

#include <QLabel>
#include <QLineEdit>
#include <QRegularExpressionValidator>
#include <QStackedWidget>
#include <QVBoxLayout>

using cm::media::GalleryLock;

GalleryGate::GalleryGate(GalleryLock &lock, GalleryPage *gallery, QWidget *parent)
    : QWidget(parent), lock_(lock), gallery_(gallery) {
    auto *screen = new QWidget;
    title_ = new QLabel;
    title_->setObjectName("heading");
    title_->setAlignment(Qt::AlignCenter);
    pin_ = new QLineEdit;
    pin_->setObjectName("pin");
    pin_->setEchoMode(QLineEdit::Password);
    pin_->setMaxLength(cm::media::kPinLength);
    pin_->setValidator(new QRegularExpressionValidator(QRegularExpression("[0-9]*"), pin_));
    pin_->setAlignment(Qt::AlignCenter);
    pin_->setFixedWidth(160);
    error_ = new QLabel;
    error_->setObjectName("error");
    error_->setAlignment(Qt::AlignCenter);
    forgot_ = new QLabel("Забыли PIN-код? Выйдите из аккаунта и войдите снова.");
    forgot_->setObjectName("muted");
    forgot_->setAlignment(Qt::AlignCenter);
    forgot_->setWordWrap(true);

    auto *layout = new QVBoxLayout(screen);
    layout->setSpacing(12);
    layout->addStretch();
    layout->addWidget(title_);
    layout->addWidget(pin_, 0, Qt::AlignHCenter);
    layout->addWidget(error_);
    layout->addWidget(forgot_);
    layout->addStretch();

    stack_ = new QStackedWidget;
    stack_->addWidget(screen);
    stack_->addWidget(gallery);
    auto *outer = new QVBoxLayout(this);
    outer->setContentsMargins(0, 0, 0, 0);
    outer->addWidget(stack_);

    connect(pin_, &QLineEdit::textEdited, this, [this](const QString &text) {
        error_->clear();
        if (text.size() == cm::media::kPinLength)
            submit(text);
    });
    reset();
}

void GalleryGate::lock() {
    gallery_->closeViewer();
    stack_->setCurrentIndex(0);
    reset();
}

void GalleryGate::showEvent(QShowEvent *event) {
    QWidget::showEvent(event);
    if (stack_->currentIndex() == 0) {
        // The PIN may have been cleared by a logout since the last time.
        reset();
        pin_->setFocus();
    }
}

void GalleryGate::reset() {
    first_.clear();
    pin_->clear();
    error_->clear();
    const bool hasPin = lock_.hasPin();
    title_->setText(hasPin ? "Введите PIN-код" : "Придумайте PIN-код для галереи");
    forgot_->setVisible(hasPin);
}

void GalleryGate::submit(const QString &pin) {
    pin_->clear();
    if (lock_.hasPin()) {
        switch (lock_.check(pin)) {
        case GalleryLock::Result::Ok:
            stack_->setCurrentWidget(gallery_);
            break;
        case GalleryLock::Result::Wrong:
            error_->setText("Неверный PIN-код");
            break;
        case GalleryLock::Result::Wait:
            error_->setText(
                QString("Слишком много попыток. Подождите %1 с").arg(lock_.waitSecs()));
            break;
        }
    } else if (first_.isEmpty()) {
        first_ = pin;
        title_->setText("Повторите PIN-код");
    } else if (pin != first_) {
        reset();
        error_->setText("PIN-коды не совпали, попробуйте ещё раз");
    } else if (lock_.setPin(pin)) {
        first_.clear();
        stack_->setCurrentWidget(gallery_);
    } else {
        reset();
        error_->setText("Не удалось сохранить PIN-код");
    }
}
