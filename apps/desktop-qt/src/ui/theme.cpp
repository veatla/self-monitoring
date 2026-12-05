#include "theme.h"

#include <QApplication>
#include <QPalette>

namespace ui {

void applyTheme(QApplication &app) {
    app.setStyle("Fusion");

    const QColor background("#09090b"), card("#18181b"), text("#fafafa"), muted("#9f9fa9");
    const QColor accent("#193cb8");
    QPalette p;
    p.setColor(QPalette::Window, background);
    p.setColor(QPalette::WindowText, text);
    p.setColor(QPalette::Base, card);
    p.setColor(QPalette::AlternateBase, card);
    p.setColor(QPalette::Text, text);
    p.setColor(QPalette::PlaceholderText, muted);
    p.setColor(QPalette::Button, QColor("#27272a"));
    p.setColor(QPalette::ButtonText, text);
    p.setColor(QPalette::Highlight, accent);
    p.setColor(QPalette::HighlightedText, text);
    p.setColor(QPalette::ToolTipBase, card);
    p.setColor(QPalette::ToolTipText, text);
    p.setColor(QPalette::Disabled, QPalette::ButtonText, QColor("#52525c"));
    app.setPalette(p);

    app.setStyleSheet(R"(
QWidget#overlay { background: #09090b; }
QWidget#overlay QLabel, QWidget#overlay QPushButton, QWidget#overlay QLineEdit,
QWidget#overlay QPlainTextEdit, QWidget#overlay QSpinBox, QWidget#overlay QComboBox {
    font-size: 16px;
}
QWidget#overlay QCheckBox { font-size: 28px; spacing: 14px; }
QWidget#overlay QCheckBox::indicator {
    width: 24px; height: 24px; border: 2px solid #71717b; border-radius: 6px; background: #18181b;
}
QWidget#overlay QCheckBox::indicator:checked { border-color: #8ea2ff; background: #2b5cff; }
QWidget#overlay QCheckBox:checked { color: #9f9fa9; }
QWidget#overlay QPushButton { padding: 8px 16px; }
QWidget#overlay QPushButton#done:enabled { background: #193cb8; }
QWidget#overlay QLineEdit, QWidget#overlay QSpinBox, QWidget#overlay QComboBox { padding: 6px; }
QWidget#overlay QLabel#title { font-size: 48px; font-weight: 700; }
QWidget#overlay QLabel#timer { font-size: 160px; font-weight: 700; }
QLabel#muted { color: #9f9fa9; }
QLabel#error { color: #ff6467; }
QPushButton:checked { background: #193cb8; }
QLabel#heading { font-size: 18px; font-weight: 600; }
QProgressBar { border: none; border-radius: 4px; background: #27272a; }
QProgressBar::chunk { border-radius: 4px; background: #2b7fff; }
QWidget#hint { background: #18181b; border: 2px solid #193cb8; }
QWidget#hint QLabel { border: none; font-size: 16px; }
)");
}

} // namespace ui
