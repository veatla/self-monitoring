# control-myself-server

Сервер синхронизации (axum + SQLite). Хранит дни тренировок, вес, комментарии и шаги, многопользовательский.

## Запуск

```
cargo run --release
```

Переменные окружения:

- `BIND` - адрес, по умолчанию `127.0.0.1:8787`
- `DATABASE_PATH` - файл SQLite, по умолчанию `control-myself-server.db`
- `ALLOW_REGISTRATION` - регистрация по умолчанию закрыта; `true` открывает её, чтобы создать аккаунт (после этого переменную убрать и перезапустить сервер)
- Галерея (Backblaze B2, S3 API). Без этих переменных эндпоинты `/api/media/*` отвечают 503:
  - `B2_ENDPOINT` - например `https://s3.us-west-004.backblazeb2.com`
  - `B2_BUCKET`, `B2_KEY_ID`, `B2_APP_KEY`
  - `B2_REGION` - необязательно, по умолчанию берётся из endpoint (`us-west-004`)

Сервер говорит только по HTTP. Пароли и токены идут открытым текстом, поэтому ставьте его за reverse proxy с HTTPS (nginx, Caddy).

## Деплой

`.github/workflows/build.yml`: push в `main` и PR - тесты и сборка; тег `v*` - GitHub release (APK и установщик Windows) и деплой сервера: на VPS запускается `deploy-server.sh` (`git pull`, `cargo build --release`, перезапуск сервиса).

На VPS один раз: сделать `git pull` в `/root/Documents/self-monitoring` и добавить публичный ключ CI в `/root/.ssh/authorized_keys`:

```
restrict,command="bash /root/Documents/self-monitoring/deploy-server.sh" ssh-ed25519 AAAA... github-actions
```

Секреты репозитория:

- `VPS_HOST`, `VPS_USER` - адрес и пользователь (`root`)
- `VPS_SSH_KEY` - приватный ключ CI
- `VPS_KNOWN_HOSTS` - вывод `ssh-keyscan <VPS_HOST>`
- `KEYSTORE_BASE64` - ключ подписи Android в base64
- `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` - значения из `keystore.properties`

Перед тегом нужно поднять `versionCode` и `versionName` в `apps/android/app/build.gradle.kts`; `versionName` должен совпадать с тегом без `v`. Версию Windows-приложения CI берёт из тега. Приложения обновляются из этих релизов.

## API

Все тела JSON. Для `/api/sync` и `/api/logout` нужен заголовок `Authorization: Bearer <token>`.

- `POST /api/register` `{username, password}` -> `{token}`. Логин 3-32 символа, пароль от 8. 409 - логин занят, 403 - регистрация закрыта.
- `POST /api/login` `{username, password}` -> `{token}`. 401 - неверные данные. После 5 неудачных попыток подряд для логина вход блокируется на 30 секунд, каждая следующая ошибка удваивает блокировку (до часа): 429 с заголовком `Retry-After` (секунды), даже если пароль верный. Успешный вход сбрасывает счётчик. Уже выданные токены продолжают работать.
- `POST /api/logout` -> 204. Отзывает токен из заголовка; остальные токены пользователя продолжают работать. Токены бессрочные, в базе лежат только их SHA-256. Отозвать все: `DELETE FROM tokens` в базе сервера.
- `POST /api/sync` `{cursor, days: [Day], steps: [Steps], health: [Health]}` -> `{cursor, days, steps, health}`.
  Сервер сохраняет присланные документы, если их `updated_at` новее сохранённых, и возвращает всё, что изменилось после `cursor`. Новый `cursor` клиент сохраняет для следующего запроса (первый раз 0).

- `GET /api/ws` (WebSocket, заголовок `Authorization: Bearer <token>`) - уведомления об изменениях в реальном времени. Сервер шлёт текстовые сообщения `days` (кто-то записал дни или шаги через `/api/sync`), `media` (файл добавлен или удалён) и `all` (клиент отстал и пропустил сообщения); данные клиент забирает обычными запросами. Ещё приходит `release:<версия>` - последний релиз приложений, при подключении и когда появился новый (сервер спрашивает GitHub раз в 10 минут). Каждые 25 секунд сервер шлёт ping. За reverse proxy нужна передача заголовков `Upgrade`/`Connection` и таймаут чтения больше 25 секунд.

Документы:

- `Day`: `{date: "YYYY-MM-DD", status: "pending"|"done"|"skipped", weight_kg: number|null, comment: string, tasks: [...], updated_at: ms}`
- `Steps`: `{date: "YYYY-MM-DD", steps: number, updated_at: ms}`
- `Health`: `{date: "YYYY-MM-DD", data: {...метрики дня...}, updated_at: ms}`, `data` - JSON-объект до 64 КБ (например `hr_avg`, `spo2_avg`, `sleep_min`, `workouts`)

Мобильное приложение отправляет шаги тем же `/api/sync` в массиве `steps` (одна запись на дату, `updated_at` в миллисекундах).

## Галерея

Файлы лежат в приватном бакете B2. Сервер хранит только индекс (таблица `media`) и выдаёт presigned URL на 1 час, байты через него не идут, ключи B2 не покидают сервер. Все запросы с `Authorization: Bearer <token>`.

- `POST /api/media/init` `{kind: "photo"|"video", content_type, size, taken_at: ms, thumb: bool}` -> `{id, upload_url, thumb_upload_url}`. Клиент делает `PUT` файла на `upload_url`. `thumb: true` и `thumb_upload_url` нужны только для видео (сервер не умеет их декодировать, превью-кадр делает клиент).
- `POST /api/media/complete` `{id}` -> 204. После этого файл появляется в списке, а сервер в фоне делает превью. 404 - чужой или неизвестный `id`.
- `POST /api/media/list` `{before?: {taken_at, n}, limit?: 1-100, day?: "YYYY-MM-DD", tz_offset_min?}` -> `{items: [{id, kind, content_type, size, taken_at, url, thumb_url}], next_before}`. Порядок по времени съёмки, новые первыми; `next_before` передать в `before` для следующей страницы. `day` ограничивает одним днём (альбомом), границы дня считаются по `tz_offset_min` (минуты к востоку от UTC).
- `POST /api/media/albums` `{before?: "YYYY-MM-DD", limit?, tz_offset_min?}` -> `{albums: [{day, count, cover_thumb_url}], next_before}`. Один альбом на каждый день.
- `GET /api/media/thumb/{id}?sig=...` - превью JPEG до 400 px без заголовка авторизации (подпись `sig` в URL, который отдаёт `list`). URL для файла всегда один и тот же, ответ с `Cache-Control: private, max-age=31536000, immutable`, поэтому веб-вью приложения хранит превью на устройстве и скачивает каждое один раз. Превью фото делает сервер (JPEG, PNG, WebP, GIF, с учётом EXIF-поворота; HEIC не поддерживается) и хранит в SQLite; у старых файлов оно создаётся при первом запросе. Одновременно генерируются не больше двух превью.
- `POST /api/media/delete` `{id}` -> 204. Сначала удаляет объекты в B2 (при ошибке 502, запись остаётся), затем запись.

Браузерный `PUT` из приложения требует CORS на бакете: origin `http://tauri.localhost`, `https://tauri.localhost`, `tauri://localhost`, методы `PUT`, `GET`, `HEAD`, любые заголовки. Файлы, для которых `complete` не вызван (оборвалась загрузка), остаются в бакете без записи в списке; их убирает lifecycle-правило бакета.

## Тесты

```
cargo test
```
