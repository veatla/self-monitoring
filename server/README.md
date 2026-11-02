# control-myself-server

Сервер синхронизации (axum + SQLite). Хранит дни тренировок, вес, комментарии и шаги, многопользовательский.

## Запуск

```
cargo run --release
```

Переменные окружения:

- `BIND` - адрес, по умолчанию `127.0.0.1:8787`
- `DATABASE_PATH` - файл SQLite, по умолчанию `control-myself-server.db`
- `ALLOW_REGISTRATION` - `false` закрывает регистрацию после создания своего аккаунта
- Галерея (Backblaze B2, S3 API). Без этих переменных эндпоинты `/api/media/*` отвечают 503:
  - `B2_ENDPOINT` - например `https://s3.us-west-004.backblazeb2.com`
  - `B2_BUCKET`, `B2_KEY_ID`, `B2_APP_KEY`
  - `B2_REGION` - необязательно, по умолчанию берётся из endpoint (`us-west-004`)

Сервер говорит только по HTTP. Пароли и токены идут открытым текстом, поэтому ставьте его за reverse proxy с HTTPS (nginx, Caddy).

## API

Все тела JSON. Для `/api/sync` нужен заголовок `Authorization: Bearer <token>`.

- `POST /api/register` `{username, password}` -> `{token}`. Логин 3-32 символа, пароль от 8. 409 - логин занят, 403 - регистрация закрыта.
- `POST /api/login` `{username, password}` -> `{token}`. 401 - неверные данные.
- `POST /api/sync` `{cursor, days: [Day], steps: [Steps]}` -> `{cursor, days, steps}`.
  Сервер сохраняет присланные документы, если их `updated_at` новее сохранённых, и возвращает всё, что изменилось после `cursor`. Новый `cursor` клиент сохраняет для следующего запроса (первый раз 0).

Документы:

- `Day`: `{date: "YYYY-MM-DD", status: "pending"|"done"|"skipped", weight_kg: number|null, comment: string, tasks: [...], updated_at: ms}`
- `Steps`: `{date: "YYYY-MM-DD", steps: number, updated_at: ms}`

Мобильное приложение отправляет шаги тем же `/api/sync` в массиве `steps` (одна запись на дату, `updated_at` в миллисекундах).

## Галерея

Файлы лежат в приватном бакете B2. Сервер хранит только индекс (таблица `media`) и выдаёт presigned URL на 1 час, байты через него не идут, ключи B2 не покидают сервер. Все запросы с `Authorization: Bearer <token>`.

- `POST /api/media/init` `{kind: "photo"|"video", content_type, size, taken_at: ms, thumb: bool}` -> `{id, upload_url, thumb_upload_url}`. Клиент делает `PUT` файла на `upload_url` (и JPEG-превью на `thumb_upload_url`).
- `POST /api/media/complete` `{id}` -> 204. После этого файл появляется в списке. 404 - чужой или неизвестный `id`.
- `POST /api/media/list` `{before?: n, limit?: 1-100}` -> `{items: [{id, kind, content_type, size, taken_at, url, thumb_url}], next_before}`. Новые первыми; `next_before` передать в `before` для следующей страницы.
- `POST /api/media/delete` `{id}` -> 204. Сначала удаляет объекты в B2 (при ошибке 502, запись остаётся), затем запись.

Браузерный `PUT` из приложения требует CORS на бакете: origin `http://tauri.localhost`, `https://tauri.localhost`, `tauri://localhost`, методы `PUT`, `GET`, `HEAD`, любые заголовки. Файлы, для которых `complete` не вызван (оборвалась загрузка), остаются в бакете без записи в списке; их убирает lifecycle-правило бакета.

## Тесты

```
cargo test
```
