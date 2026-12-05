#include "health.h"

#include <QDateTime>
#include <QHash>
#include <QJsonArray>

namespace cm::health {
namespace {

QString number(const QJsonValue &v, int digits = 0) {
    return QString::number(v.toDouble(), 'f', digits);
}

QString hoursMinutes(const QJsonValue &v) {
    const int minutes = qRound(v.toDouble());
    return QString("%1 ч %2 мин").arg(minutes / 60).arg(minutes % 60, 2, 10, QChar('0'));
}

QString clockTime(const QJsonValue &ms) {
    return QDateTime::fromMSecsSinceEpoch(ms.toInteger()).toString("HH:mm");
}

// Health Connect workout names.
const QHash<QString, QString> &workoutNames() {
    static const QHash<QString, QString> names{
        {"walking", "Ходьба"},
        {"running", "Бег"},
        {"running_treadmill", "Бег на дорожке"},
        {"biking", "Велосипед"},
        {"biking_stationary", "Велотренажёр"},
        {"hiking", "Поход"},
        {"swimming_pool", "Плавание в бассейне"},
        {"swimming_open_water", "Плавание на открытой воде"},
        {"yoga", "Йога"},
        {"strength_training", "Силовая тренировка"},
        {"high_intensity_interval_training", "Интервальная тренировка"},
        {"elliptical", "Эллипс"},
        {"rowing_machine", "Гребной тренажёр"},
        {"stair_climbing", "Подъём по лестнице"},
        {"pilates", "Пилатес"},
        {"dancing", "Танцы"},
    };
    return names;
}

} // namespace

QList<QPair<QString, QString>> rows(const QJsonObject &h) {
    QList<QPair<QString, QString>> out;
    const auto has = [&](const char *key) { return h[QLatin1String(key)].isDouble(); };
    if (has("hr_avg")) {
        QString value = number(h["hr_avg"]) + " уд/мин";
        if (has("hr_min") && has("hr_max"))
            value += QString(" (%1–%2)").arg(number(h["hr_min"]), number(h["hr_max"]));
        out.append({"Пульс, средний", value});
    }
    if (has("spo2_avg"))
        out.append({"Кислород в крови, средний", number(h["spo2_avg"], 1) + " %"});
    if (has("bp_sys_avg") && has("bp_dia_avg"))
        out.append({"Давление, среднее", QString("%1/%2 мм рт. ст.")
                                             .arg(number(h["bp_sys_avg"]), number(h["bp_dia_avg"]))});
    if (has("weight_kg"))
        out.append({"Вес (устройство)", number(h["weight_kg"], 1) + " кг"});
    if (has("sleep_min")) {
        QString value = hoursMinutes(h["sleep_min"]);
        const QString wake = h["sleep_end"].toString();
        if (!wake.isEmpty())
            value += ", проснулись в " + wake;
        QStringList parts;
        if (has("sleep_deep_min"))
            parts << "глубокий " + hoursMinutes(h["sleep_deep_min"]);
        if (has("sleep_rem_min"))
            parts << "REM " + hoursMinutes(h["sleep_rem_min"]);
        if (!parts.isEmpty())
            value += " (" + parts.join(", ") + ")";
        out.append({"Сон", value});
    }
    if (has("calories_active"))
        out.append({"Активные калории", number(h["calories_active"]) + " ккал"});
    if (has("calories_total"))
        out.append({"Калории всего", number(h["calories_total"]) + " ккал"});
    if (has("active_min"))
        out.append({"Время активности", hoursMinutes(h["active_min"])});
    return out;
}

QStringList workouts(const QJsonObject &health) {
    QStringList lines;
    for (const QJsonValue &v : health["workouts"].toArray()) {
        const QJsonObject w = v.toObject();
        QString title = w["title"].toString();
        if (title.isEmpty())
            title = workoutNames().value(w["type"].toString(), "Тренировка");
        const qint64 minutes = qRound64((w["end"].toInteger() - w["start"].toInteger()) / 60000.0);
        lines << QString("%1: %2–%3, %4 мин")
                     .arg(title, clockTime(w["start"]), clockTime(w["end"]))
                     .arg(minutes);
    }
    return lines;
}

} // namespace cm::health
