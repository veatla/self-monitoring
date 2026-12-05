#pragma once

#include <QList>
#include <QWidget>

#include <functional>

namespace ui {

class Thumbs;

// Square tiles filling the width. Only what is on screen is painted, so previews
// are downloaded as the user scrolls to them.
class TileGrid : public QWidget {
public:
    struct Tile {
        QString thumbUrl;
        bool video = false;
        QString title;    // albums only
        QString subtitle; // albums only
        QString toolTip;
    };

    TileGrid(Thumbs &thumbs, int minSide, QWidget *parent = nullptr);

    std::function<void(int index)> clicked;

    void setTiles(QList<Tile> tiles);
    qsizetype count() const { return tiles_.size(); }
    QRect tileRect(int index) const;

protected:
    void paintEvent(QPaintEvent *event) override;
    void resizeEvent(QResizeEvent *event) override;
    void mouseReleaseEvent(QMouseEvent *event) override;
    bool event(QEvent *event) override;

private:
    int columns() const;
    int side() const;
    int indexAt(const QPoint &point) const;
    void fitHeight();

    Thumbs &thumbs_;
    int minSide_;
    QList<Tile> tiles_;
};

} // namespace ui
