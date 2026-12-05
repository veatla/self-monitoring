#pragma once

#include <QJsonObject>
#include <QList>
#include <QPair>
#include <QString>
#include <QStringList>

namespace cm::health {

// Label and value of every metric that arrived, so a missing sensor leaves no empty rows.
QList<QPair<QString, QString>> rows(const QJsonObject &health);
// One line per workout.
QStringList workouts(const QJsonObject &health);

} // namespace cm::health
