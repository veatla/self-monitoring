#pragma once

#include "media/gallery_lock.h"

#include <QWidget>

class GalleryPage;
class QLabel;
class QLineEdit;
class QStackedWidget;

// Shows the gallery only after the PIN; asks to create the PIN the first time.
class GalleryGate : public QWidget {
public:
    GalleryGate(cm::media::GalleryLock &lock, GalleryPage *gallery, QWidget *parent = nullptr);

    // Back to the PIN screen; also closes the viewer window.
    void lock();

protected:
    void showEvent(QShowEvent *event) override;

private:
    void submit(const QString &pin);
    void reset();

    cm::media::GalleryLock &lock_;
    GalleryPage *gallery_;
    QString first_; // the new PIN until it is repeated
    QStackedWidget *stack_;
    QLabel *title_;
    QLineEdit *pin_;
    QLabel *error_;
    QLabel *forgot_;
};
