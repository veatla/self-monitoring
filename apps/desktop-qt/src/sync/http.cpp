#include "http.h"

#include <QNetworkReply>

namespace cm::sync {

QString describe(QNetworkReply *reply) {
    const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
    switch (status) {
    case 0:
        return "Нет связи с сервером: " + reply->errorString();
    case 401:
        return "Неверный логин, пароль или токен";
    case 403:
        return "Регистрация на сервере отключена";
    case 404:
        return "Файл не найден на сервере";
    case 409:
        return "Такой пользователь уже существует";
    case 429: {
        bool ok = false;
        const qint64 secs = reply->rawHeader("retry-after").toLongLong(&ok);
        if (ok)
            return QString("Слишком много неудачных попыток входа, подождите %1 мин.")
                .arg((secs + 59) / 60);
        return "Слишком много неудачных попыток входа, попробуйте позже";
    }
    case 502:
        return "Хранилище медиа не удалило файл, попробуйте ещё раз";
    case 503:
        return "На сервере не настроено хранилище медиа (B2)";
    default:
        return QString("Сервер ответил кодом %1").arg(status);
    }
}

} // namespace cm::sync
