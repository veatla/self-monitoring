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

## Тесты

```
cargo test
```
