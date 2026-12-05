#include "uploader.h"

#include "video_thumb.h"

#include <QDateTime>
#include <QFile>
#include <QFileInfo>
#include <QHash>
#include <QNetworkReply>
#include <QTimer>

#include <algorithm>

namespace cm::media {
namespace {

// Without any traffic for this long a PUT is considered dead.
constexpr int kStallMs = 60'000;

QNetworkRequest putRequest(const QString &url, const QString &contentType) {
    // The URL is signed: it must not be re-encoded.
    QNetworkRequest request{QUrl::fromEncoded(url.toUtf8())};
    request.setHeader(QNetworkRequest::ContentTypeHeader, contentType);
    request.setTransferTimeout(kStallMs);
    return request;
}

} // namespace

QString Uploader::contentType(const QString &path) {
    static const QHash<QString, QString> types{
        {"jpg", "image/jpeg"},        {"jpeg", "image/jpeg"},  {"png", "image/png"},
        {"webp", "image/webp"},       {"heic", "image/heic"},  {"heif", "image/heif"},
        {"gif", "image/gif"},         {"mp4", "video/mp4"},    {"mov", "video/quicktime"},
        {"webm", "video/webm"},       {"3gp", "video/3gpp"},   {"mkv", "video/x-matroska"},
    };
    return types.value(QFileInfo(path).suffix().toLower());
}

Uploader::Uploader(Api &api) : api_(api) {}

void Uploader::add(const QStringList &paths) {
    for (const QString &path : paths)
        uploads_.prepend({++counter_, path, 0, {}});
    notify();
    startNext();
}

void Uploader::cancel(int id) {
    if (current_ && current_->id == id)
        abortCurrent();
    uploads_.removeIf([id](const Upload &u) { return u.id == id; });
    notify();
    startNext();
}

void Uploader::cancelAll() {
    abortCurrent();
    uploads_.clear();
    notify();
}

void Uploader::retry(int id) {
    if (Upload *upload = find(id)) {
        upload->error.clear();
        upload->progress = 0;
        notify();
        startNext();
    }
}

void Uploader::abortCurrent() {
    if (!current_)
        return;
    const JobPtr job = std::exchange(current_, nullptr);
    job->cancelled = true;
    if (job->reply)
        job->reply->abort();
}

Uploader::Upload *Uploader::find(int id) {
    for (Upload &u : uploads_)
        if (u.id == id)
            return &u;
    return nullptr;
}

void Uploader::notify() {
    if (listChanged)
        listChanged();
}

// In the order the files were added: the list is newest first, so from the end.
void Uploader::startNext() {
    if (current_)
        return;
    for (auto it = uploads_.crbegin(); it != uploads_.crend(); ++it) {
        if (!it->error.isEmpty())
            continue;
        current_ = std::make_shared<Job>();
        current_->id = it->id;
        current_->path = it->path;
        begin(current_);
        return;
    }
}

void Uploader::begin(const JobPtr &job) {
    job->contentType = contentType(job->path);
    const QFileInfo file(job->path);
    if (job->contentType.isEmpty()) {
        fail(job, "Неподдерживаемый тип файла: " + file.fileName());
        return;
    }
    if (!file.isFile()) {
        fail(job, "Файл не найден: " + file.fileName());
        return;
    }
    // The server makes photo previews itself; it cannot decode video, so those come from here.
    if (job->contentType.startsWith("video/")) {
        makeVideoThumb(job->path, this, [this, job](const QByteArray &jpeg) {
            if (job->cancelled)
                return;
            job->thumb = jpeg;
            init(job);
        });
        return;
    }
    // Later, so that a failure does not recurse into the next file.
    QTimer::singleShot(0, this, [this, job] {
        if (!job->cancelled)
            init(job);
    });
}

void Uploader::init(const JobPtr &job) {
    const QFileInfo file(job->path);
    NewMedia media;
    media.video = job->contentType.startsWith("video/");
    media.contentType = job->contentType;
    media.size = file.size();
    media.takenAt = file.lastModified().toMSecsSinceEpoch();
    media.thumb = !job->thumb.isEmpty();
    api_.init(media, [this, job](const UploadTarget &target, const QString &error) {
        if (job->cancelled)
            return;
        if (!error.isEmpty()) {
            fail(job, error);
            return;
        }
        job->target = target;
        putFile(job, 0);
    });
}

void Uploader::putFile(const JobPtr &job, int attempt) {
    auto *file = new QFile(job->path);
    if (!file->open(QIODevice::ReadOnly)) {
        delete file;
        fail(job, "Не удалось прочитать файл");
        return;
    }
    setProgress(job, 0);
    QNetworkReply *reply = network_.put(putRequest(job->target.uploadUrl, job->contentType), file);
    file->setParent(reply);
    connect(reply, &QNetworkReply::uploadProgress, this, [this, job](qint64 sent, qint64 total) {
        if (!job->cancelled && total > 0)
            setProgress(job, std::min(0.99, double(sent) / total));
    });
    watch(
        job, reply, attempt,
        [this, job] {
            if (!job->thumb.isEmpty() && !job->target.thumbUploadUrl.isEmpty())
                putThumb(job, 0);
            else
                complete(job);
        },
        [this, job](int next) { putFile(job, next); });
}

void Uploader::putThumb(const JobPtr &job, int attempt) {
    QNetworkReply *reply =
        network_.put(putRequest(job->target.thumbUploadUrl, "image/jpeg"), job->thumb);
    watch(
        job, reply, attempt, [this, job] { complete(job); },
        [this, job](int next) { putThumb(job, next); });
}

// B2 sometimes answers 500/503 and asks clients to retry, so server errors and
// network failures are retried with a short backoff. 4xx errors are not.
void Uploader::watch(const JobPtr &job, QNetworkReply *reply, int attempt,
                     std::function<void()> succeeded, std::function<void(int)> again) {
    job->reply = reply;
    connect(reply, &QNetworkReply::finished, this,
            [this, job, reply, attempt, succeeded, again] {
                reply->deleteLater();
                if (job->cancelled)
                    return;
                const int status =
                    reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
                if (reply->error() == QNetworkReply::NoError) {
                    succeeded();
                    return;
                }
                if ((status == 0 || status >= 500) && attempt < retryDelaysMs.size()) {
                    setProgress(job, 0);
                    QTimer::singleShot(retryDelaysMs[attempt], this, [job, attempt, again] {
                        if (!job->cancelled)
                            again(attempt + 1);
                    });
                    return;
                }
                fail(job, status == 0 ? "Не удалось отправить файл в хранилище: "
                                            + reply->errorString()
                                      : QString("Хранилище ответило кодом %1").arg(status));
            });
}

void Uploader::complete(const JobPtr &job) {
    api_.complete(job->target.id, [this, job](const QString &error) {
        if (job->cancelled)
            return;
        if (!error.isEmpty()) {
            fail(job, error);
            return;
        }
        current_.reset();
        uploads_.removeIf([&](const Upload &u) { return u.id == job->id; });
        notify();
        if (uploaded)
            uploaded();
        startNext();
    });
}

void Uploader::fail(const JobPtr &job, const QString &error) {
    if (Upload *upload = find(job->id))
        upload->error = error;
    current_.reset();
    notify();
    startNext();
}

void Uploader::setProgress(const JobPtr &job, double progress) {
    if (Upload *upload = find(job->id)) {
        upload->progress = progress;
        if (progressed)
            progressed(job->id);
    }
}

} // namespace cm::media
