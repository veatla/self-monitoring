#include "line_chart.h"

#include <QMouseEvent>
#include <QPainter>
#include <QToolTip>

#include <algorithm>
#include <cmath>

namespace {

QString format(double v) {
    return v == std::floor(v) ? QString::number(v, 'f', 0) : QString::number(v, 'f', 1);
}

// The value range with some air above and below.
std::pair<double, double> range(const QList<LineChart::Point> &points) {
    const auto [low, high] = std::minmax_element(
        points.cbegin(), points.cend(),
        [](const LineChart::Point &a, const LineChart::Point &b) { return a.value < b.value; });
    double min = low->value, max = high->value;
    if (min == max) {
        min -= 1;
        max += 1;
    }
    const double pad = (max - min) * 0.1;
    return {min - pad, max + pad};
}

} // namespace

LineChart::LineChart(QString title, QString unit, QWidget *parent)
    : QWidget(parent), title_(std::move(title)), unit_(std::move(unit)) {
    setMinimumHeight(200);
    setMouseTracking(true);
}

void LineChart::setPoints(QList<Point> points) {
    points_ = std::move(points);
    update();
}

QRectF LineChart::plot() const {
    return QRectF(rect()).adjusted(48, 32, -12, -24);
}

QList<QPointF> LineChart::positions() const {
    QList<QPointF> result;
    if (points_.isEmpty())
        return result;
    const QRectF area = plot();
    const auto [min, max] = range(points_);
    for (qsizetype i = 0; i < points_.size(); ++i) {
        const double x = points_.size() == 1
            ? area.center().x()
            : area.left() + i * area.width() / (points_.size() - 1);
        result << QPointF(x, area.top() + (max - points_[i].value) / (max - min) * area.height());
    }
    return result;
}

void LineChart::paintEvent(QPaintEvent *) {
    QPainter painter(this);
    painter.setRenderHint(QPainter::Antialiasing);
    const QColor muted("#9f9fa9"), line("#2b7fff");
    painter.setPen(muted);
    painter.drawText(QRectF(0, 0, width(), 24), Qt::AlignLeft | Qt::AlignVCenter, title_);
    if (points_.isEmpty()) {
        painter.drawText(rect(), Qt::AlignCenter, "Нет данных");
        return;
    }
    const QRectF area = plot();
    const auto [min, max] = range(points_);
    painter.setPen(QColor("#3f3f46"));
    painter.drawLine(area.bottomLeft(), area.bottomRight());
    painter.setPen(muted);
    painter.drawText(QRectF(0, area.top() - 8, area.left() - 6, 16), Qt::AlignRight, format(max));
    painter.drawText(QRectF(0, area.bottom() - 12, area.left() - 6, 16), Qt::AlignRight, format(min));
    const QRectF labels(area.left(), area.bottom() + 4, area.width(), 18);
    painter.drawText(labels, Qt::AlignLeft, points_.first().date.mid(5));
    painter.drawText(labels, Qt::AlignRight, points_.last().date.mid(5));

    const QList<QPointF> at = positions();
    painter.setPen(QPen(line, 2));
    painter.drawPolyline(at.constData(), static_cast<int>(at.size()));
    painter.setPen(Qt::NoPen);
    painter.setBrush(line);
    for (const QPointF &p : at)
        painter.drawEllipse(p, 3, 3);
}

void LineChart::mouseMoveEvent(QMouseEvent *event) {
    const QList<QPointF> at = positions();
    for (qsizetype i = 0; i < at.size(); ++i) {
        if (QLineF(at[i], event->position()).length() <= 6) {
            QToolTip::showText(event->globalPosition().toPoint(),
                               QString("%1: %2 %3").arg(points_[i].date, format(points_[i].value), unit_),
                               this);
            return;
        }
    }
    QToolTip::hideText();
}
