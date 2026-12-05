#pragma once

#include "media_api.h"

#include <QPointer>
#include <QStringList>

#include <memory>

class QNetworkReply;

namespace cm::media {

// Uploads files to B2 through presigned URLs, one at a time. The queue lives with
// the app, so it goes on while the window is closed.
class Uploader : public QObject {
public:
    struct Upload {
        int id = 0;
        QString path;
        double progress = 0; // 0..1
        QString error;       // set after a failure, until retried
    };

    explicit Uploader(Api &api);

    // Notifications for the gallery screen.
    std::function<void()> listChanged;
    std::function<void(int id)> progressed;
    std::function<void()> uploaded;

    const QList<Upload> &uploads() const { return uploads_; }
    void add(const QStringList &paths);
    void cancel(int id);
    void cancelAll();
    void retry(int id);

    // Pauses before retrying a file after a storage error.
    QList<int> retryDelaysMs{1000, 3000, 7000};

    // MIME type by extension; empty if the file is neither a photo nor a video.
    static QString contentType(const QString &path);

private:
    struct Job {
        int id = 0;
        QString path;
        QString contentType;
        QByteArray thumb;
        UploadTarget target;
        QPointer<QNetworkReply> reply;
        bool cancelled = false;
    };
    using JobPtr = std::shared_ptr<Job>;

    void startNext();
    void begin(const JobPtr &job);
    void init(const JobPtr &job);
    void putFile(const JobPtr &job, int attempt);
    void putThumb(const JobPtr &job, int attempt);
    void complete(const JobPtr &job);
    // Handles a finished PUT: next step, another attempt or failure.
    void watch(const JobPtr &job, QNetworkReply *reply, int attempt,
               std::function<void()> succeeded, std::function<void(int)> again);
    void fail(const JobPtr &job, const QString &error);
    void abortCurrent();
    void setProgress(const JobPtr &job, double progress);
    Upload *find(int id);
    void notify();

    Api &api_;
    QList<Upload> uploads_; // newest first
    JobPtr current_;
    int counter_ = 0;
    QNetworkAccessManager network_;
};

} // namespace cm::media
