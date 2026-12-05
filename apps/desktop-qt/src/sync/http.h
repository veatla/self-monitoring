#pragma once

#include <QString>

class QNetworkReply;

namespace cm::sync {

// A message for the user about a failed request to the sync server.
QString describe(QNetworkReply *reply);

} // namespace cm::sync
