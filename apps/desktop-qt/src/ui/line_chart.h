#pragma once

#include <QList>
#include <QString>
#include <QWidget>

// A small line chart with the value shown on hover.
class LineChart : public QWidget {
public:
    struct Point {
        QString date; // YYYY-MM-DD
        double value = 0;
    };

    LineChart(QString title, QString unit, QWidget *parent = nullptr);
    void setPoints(QList<Point> points);

protected:
    void paintEvent(QPaintEvent *event) override;
    void mouseMoveEvent(QMouseEvent *event) override;

private:
    QRectF plot() const;
    QList<QPointF> positions() const;

    QString title_;
    QString unit_;
    QList<Point> points_;
};
