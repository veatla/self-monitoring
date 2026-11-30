# AGENTS.md

control-myself: десктопное приложение (Windows), которое заставляет делать упражнения после входа/разблокировки и напоминает об отдыхе для глаз во время игр.

## Стек

- Tauri v2 (Rust, edition 2024), SvelteKit 2 + Svelte 5 (runes), adapter-static в режиме SPA, bun.
- UI: Tailwind v4 (`@tailwindcss/vite`) + shadcn-svelte (стиль mira, компоненты в `src/lib/components/ui`, добавлять через `bun x shadcn-svelte@latest add <имя>`), иконки `@lucide/svelte`. Тема только тёмная (`class="dark"` в `app.html`), цвета в `src/app.css`, подключён в `+layout.svelte`. Фон под системными панелями Android (`MainActivity.kt`) должен совпадать с `--background`.
- Телефон отложен. Весь desktop-код под `#[cfg(desktop)]`, на mobile собирается только пустой билдер.

## Команды

- `bun install`
- `bun run tauri dev` - запуск
- `bun run check` - svelte-check
- `cargo check --manifest-path src-tauri/Cargo.toml`, `cargo test --manifest-path src-tauri/Cargo.toml`
- `cargo test --manifest-path server/Cargo.toml` - тесты сервера
- Android: нужны JDK 17+ (например, JBR из Android Studio) в `JAVA_HOME`, `ANDROID_HOME`, `NDK_HOME`. `bun run tauri android dev`; сборка APK: `bun run tauri android build --debug --target aarch64 --apk`; тесты Kotlin: `gradlew testDebugUnitTest` в `src-tauri/gen/android`.

## Структура

- `src-tauri/src/settings.rs` - модель настроек, хранение в `settings.json` (app config dir). Адрес сервера синхронизации зашит в `SERVER_URL` и при загрузке перезаписывает сохранённый.
- `state.rs` - `AppState`, `toggle_eyes_break`.
- `overlay.rs` - окна-перекрытия на каждый монитор, подсказка паузы, диалог игры.
- `autostart.rs` - автозапуск при входе (реестр Run через `auto-launch`, путь в кавычках; при старте релиза запись обновляется на текущий exe, debug её не трогает).
- `session.rs` - события входа/разблокировки Windows (WTS). Упражнения показываются только после `exercise_time` из настроек (по умолчанию 22:00): `game_watch` раз в сутки при наступлении времени (и при старте, если оно уже прошло) вызывает `session::trigger_exercises`. Перед показом оверлея (и при старте приложения) делается синхронизация `sync::refresh_before_show` (до 6 с, офлайн - по локальным данным), чтобы день, завершённый на телефоне, не показывал упражнения.
- `game_watch.rs` - опрос раз в 2 с: foreground-окно, запущенные процессы игр (Toolhelp), простой пользователя (`GetLastInputInfo`); передаёт это в `scheduler::Planner`, показывает диалог «это игра?» после закрытия неизвестного fullscreen-приложения.
- `scheduler.rs` - чистая логика (с тестами), когда показывать тренировку и отдых. Таймер отдыха идёт всегда, пока пользователь активен (простой больше 5 минут его ставит на паузу). Пока запущена игра типа `Focus` или неизвестное fullscreen-приложение, оверлеи не показываются; они появляются через `game_grace_min` (5 минут) после закрытия, перезапуск игры за это время сбрасывает отсчёт. Игры типа `Casual` не блокируют: отдых показывается как обычно (с подсказкой клавиши паузы, если игра в фокусе). «Напомнить через N минут» / «Напомнить потом» (после игры) - команда `snooze_reminder`, кнопки в `src/lib/Snooze.svelte` на оверлеях тренировки и отдыха. Отложенные напоминания лежат в `AppState.reminders`, показывает их только `game_watch`, сессия лишь ставит запрос (`Reminders::request`). Меню «Показать упражнения» в трее показывает тренировку сразу, минуя эту логику.
- `keyhook.rs` - `WH_KEYBOARD_LL`, только наблюдает за клавишей паузы игры.
- `tray.rs`, `shortcuts.rs` - трей и глобальные хоткеи.
- `db.rs` - SQLite (`control-myself.db` в app config dir): таблицы `days` (один документ на дату), `steps`, `meta`.
- `days.rs` - правила дня (в т.ч. `add_extra_task`: упражнение только на сегодня, `extra: true` в `DayTask`, переживает пересборку списка по настройкам): показывать ли упражнения (не показываем, если день `done` или `skipped`), статусы, итог дня.
- `sync.rs` - клиент синхронизации (push грязных дней, pull по `cursor`), фон раз в 5 минут и после правок.
- `realtime.rs` - WebSocket к `/api/ws` сервера: по сообщению `days`/`all` запускает `sync::run_once` (событие `synced`), по `media`/`all` шлёт событие `media-changed`; при подключении сразу синхронизируется, при обрыве переподключается с задержкой 2-60 с. Запускается из `sync::start`.
- `media.rs` - команды галереи (`media_init/complete/list/delete`), ходят только на сервер синхронизации; байты файлов уходят из webview напрямую в B2 по presigned URL (`src/lib/media.ts`, превью делается в JS). Экран: `src/routes/media` (лента по дням, альбомы по дням, бесконечная прокрутка через IntersectionObserver). Превью фото делает сервер, URL превью стабильный и кэшируется веб-вью (`immutable`), не менять формат URL без нужды.
- `commands.rs` - команды для фронтенда; обёртки в `src/lib/api.ts`.
- `src/routes/`: `calendar` (главная; сетка на shadcn `Calendar` с выпадающими месяцем и годом, кнопкой «Сегодня» и цветом дня по статусу; шаги выбранного дня с целью `steps_goal` из настроек), `settings`, `overlay/exercises`, `overlay/rest`, `overlay/pause-hint`, `game-prompt`. График: `src/lib/Chart.svelte`.
- Android (`src-tauri/gen/android/app/src/main/java/com/dadada/self_monitoring/`): вместо захвата экрана уведомления. `Scheduler` (AlarmManager) ставит напоминания (по умолчанию 10:00 и 18:00) и отчёт (22:00); `AlarmReceiver` показывает уведомление с кнопками «Сделал»/«Пропустить» (`ActionReceiver`), а в время отчёта запускает `ReportWorker` (WorkManager): шаги из Health Connect (`StepsReader`), `sync`, при ошибке уведомление «Не удалось отправить» и повторы раз в 30 минут (до 8 попыток). `BootReceiver` переставляет будильники после перезагрузки.
- Метрики здоровья (пульс, SpO2, давление, вес, сон, калории, тренировки) читает `HealthReader` из Health Connect за 7 дней (откуда их пишет Mi Fitness, нужно включить синхронизацию с Health Connect в самом Mi Fitness). Каждый тип читается, только если выдано его разрешение. Один JSON-объект на дату (`saveHealth` → таблица `health`, `HealthRecord`, поле `health` в `DayRecord`), синхронизируется как `steps`; новые метрики добавляются без смены схемы, тип `Health` в `src/lib/api.ts`, экран `src/lib/HealthSummary.svelte`. Стресса в Health Connect нет, его не читаем.
- Логика дня, БД и синхронизация на телефоне те же, что на десктопе, они вызываются из Kotlin через JNI: `src-tauri/src/android_bridge.rs` ↔ `NativeBridge.kt`. Имена JNI-функций привязаны к пакету `com.dadada.self_monitoring` и классу `NativeBridge`, при переименовании править оба файла.
- Общий каталог данных (БД и `settings.json`): Kotlin задаёт `CONTROL_MYSELF_DIR` до старта Rust (`MainActivity.onCreate`), Rust читает его в `data_dir` (`lib.rs`). Фоновый код и приложение открывают один и тот же файл SQLite.
- Платформенные настройки: `tauri.android.conf.json` (стартовый экран `/today`), `capabilities/desktop.json` (плагины только для десктопа). На мобильном нет игр, хоткеев, автозагрузки.
- `server/` - отдельный crate с сервером синхронизации (axum + SQLite), см. `server/README.md`. Сервер хранит ключи Backblaze B2 (`B2_*`, см. README), индекс медиа и подписывает URL (`server/src/s3.rs`, SigV4 без SDK); на бакете нужен CORS для `tauri.localhost`. Типы `Day`/`Steps` дублируются с клиентом, при изменении схемы править оба места.

## Статусы дней

- `done` - все упражнения отмечены и нажато «Готово».
- `skipped` - нажато «Пропустить на этот раз»; в этот день оверлей больше не показывается автоматически. Если потом выполнить задачи через трей «Показать упражнения», статус станет `done`.
- `pending` - запись есть, но день не завершён.
- Конфликты при синхронизации: побеждает документ с большим `updated_at`.

## Правила

- Новый плагин: добавить его права в `src-tauri/capabilities/default.json`; окна перекрытий перечислены там же по label.
- Окна создавать и закрывать на главном потоке (`run_on_main_thread` из фоновых потоков).
- Оверлеи упражнений и отдыха нельзя закрыть, пока флаг в `AppState` активен; аварийный выход - хоткей и пункт трея.
