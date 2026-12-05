#include "tile_grid.h"

#include "thumbs.h"

#include <QHelpEvent>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QToolTip>

#include <algorithm>

namespace ui {
namespace {

constexpr int kGap = 4;

// The middle square of the picture.
QRect centerSquare(const QPixmap &pixmap) {
    const int side = std::min(pixmap.width(), pixmap.height());
    return {(pixmap.width() - side) / 2, (pixmap.height() - side) / 2, side, side};
}

} // namespace

TileGrid::TileGrid(Thumbs &thumbs, int minSide, QWidget *parent)
    : QWidget(parent), thumbs_(thumbs), minSide_(minSide) {
    setCursor(Qt::PointingHandCursor);
    fitHeight();
}

void TileGrid::setTiles(QList<Tile> tiles) {
    tiles_ = std::move(tiles);
    fitHeight();
    update();
}

int TileGrid::columns() const {
    return std::max(1, (width() + kGap) / (minSide_ + kGap));
}

int TileGrid::side() const {
    return std::max(1, (width() - kGap * (columns() - 1)) / columns());
}

QRect TileGrid::tileRect(int index) const {
    const int step = side() + kGap;
    return {index % columns() * step, index / columns() * step, side(), side()};
}

int TileGrid::indexAt(const QPoint &point) const {
    for (int i = 0; i < tiles_.size(); ++i)
        if (tileRect(i).contains(point))
            return i;
    return -1;
}

void TileGrid::fitHeight() {
    const int rows = static_cast<int>((tiles_.size() + columns() - 1) / columns());
    setFixedHeight(std::max(0, rows * (side() + kGap) - kGap));
}

void TileGrid::resizeEvent(QResizeEvent *event) {
    if (event->size().width() != event->oldSize().width())
        fitHeight();
}

void TileGrid::paintEvent(QPaintEvent *event) {
    QPainter painter(this);
    painter.setRenderHints(QPainter::Antialiasing | QPainter::SmoothPixmapTransform);
    for (int i = 0; i < tiles_.size(); ++i) {
        const QRect rect = tileRect(i);
        if (!event->region().intersects(rect))
            continue;
        const Tile &tile = tiles_[i];
        QPainterPath shape;
        shape.addRoundedRect(rect, 6, 6);
        painter.save();
        painter.setClipPath(shape);
        painter.fillRect(rect, QColor("#18181b"));
        const QPixmap pixmap = thumbs_.get(tile.thumbUrl);
        if (!pixmap.isNull()) {
            painter.drawPixmap(rect, pixmap, centerSquare(pixmap));
        } else {
            painter.setPen(QColor("#71717b"));
            painter.drawText(rect, Qt::AlignCenter, tile.video ? "Видео" : "Фото");
        }
        if (tile.video) {
            const QRectF badge(rect.right() - 28, rect.bottom() - 28, 22, 22);
            painter.setPen(Qt::NoPen);
            painter.setBrush(QColor(0, 0, 0, 160));
            painter.drawEllipse(badge);
            const QPointF c = badge.center();
            painter.setBrush(Qt::white);
            painter.drawPolygon(QPolygonF{c + QPointF(-3, -5), c + QPointF(6, 0),
                                          c + QPointF(-3, 5)});
        }
        if (!tile.title.isEmpty()) {
            const QRect band(rect.left(), rect.bottom() - 43, rect.width(), 44);
            painter.fillRect(band, QColor(0, 0, 0, 170));
            painter.setPen(Qt::white);
            const QRect text = band.adjusted(8, 4, -8, -4);
            QFont font = painter.font();
            font.setBold(true);
            painter.setFont(font);
            painter.drawText(text, Qt::AlignTop | Qt::AlignLeft,
                             painter.fontMetrics().elidedText(tile.title, Qt::ElideRight,
                                                              text.width()));
            font.setBold(false);
            painter.setFont(font);
            painter.drawText(text, Qt::AlignBottom | Qt::AlignLeft, tile.subtitle);
        }
        painter.restore();
    }
}

void TileGrid::mouseReleaseEvent(QMouseEvent *event) {
    const int index = indexAt(event->position().toPoint());
    if (event->button() == Qt::LeftButton && index >= 0 && clicked)
        clicked(index);
}

bool TileGrid::event(QEvent *event) {
    if (event->type() == QEvent::ToolTip) {
        auto *help = static_cast<QHelpEvent *>(event);
        const int index = indexAt(help->pos());
        if (index >= 0)
            QToolTip::showText(help->globalPos(), tiles_[index].toolTip, this);
        else
            QToolTip::hideText();
        return true;
    }
    return QWidget::event(event);
}

} // namespace ui
