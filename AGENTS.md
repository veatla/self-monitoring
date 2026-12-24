# AGENTS.md

control-myself: приложения для Windows и Android, которые заставляют делать упражнения и напоминают об отдыхе для глаз.

## Структура монорепо

- `apps/desktop/` - приложение для Windows (Tauri v2 + SvelteKit).
- `apps/desktop-qt/` - новое приложение для Windows на Qt Widgets (C++), идёт перенос с `apps/desktop/`.
- `apps/android/` - нативное приложение для Android (Kotlin + Jetpack Compose).
- `server/` - отдельный crate с сервером синхронизации (axum + SQLite), см. `server/README.md`. Сервер хранит ключи Backblaze B2 (`B2_*`), индекс медиа и подписывает URL (`server/src/s3.rs`, SigV4 без SDK).

Типы `Day`/`Steps`/`Health` и правила дня есть в трёх местах: `server/`, `apps/desktop/src-tauri/src/{db,days}.rs` и `apps/android/.../data/{Models,Days,Db}.kt`. При изменении схемы или правил править все.

## Стек

- Desktop: Tauri v2 (Rust, edition 2024), SvelteKit 2 + Svelte 5 (runes), adapter-static в режиме SPA, bun (workspace в корне).
- Desktop UI: Tailwind v4 (`@tailwindcss/vite`) + shadcn-svelte (стиль mira, компоненты в `apps/desktop/src/lib/components/ui`, добавлять из `apps/desktop` через `bun x shadcn-svelte@latest add <имя>`), иконки `@lucide/svelte`. Тема только тёмная (`class="dark"` в `app.html`), цвета в `src/app.css`.
- Android: Kotlin, Compose (Material 3), SQLite без Room, `org.json`, OkHttp, Coil, Media3, WorkManager, Health Connect. Тема только тёмная (`ui/Theme.kt`: тёмно-зелёный фон, лаймовый акцент); `Background` совпадает с `app_background` в `res/values/colors.xml`. Дизайн у Android свой и не повторяет веб-интерфейс десктопа; общие компоненты (`ScreenTitle`, `Panel`, `Field`, `Stepper`, `ProgressRing`) в `ui/Theme.kt` и `ui/Components.kt`.

## Команды

- `bun install` (в корне)
- `bun run desktop dev` - запуск десктопа, `bun run desktop build` - сборка
- `bun run check` - svelte-check
- `cargo check --manifest-path apps/desktop/src-tauri/Cargo.toml`, `cargo test --manifest-path apps/desktop/src-tauri/Cargo.toml`
- `cargo test --manifest-path server/Cargo.toml` - тесты сервера
- Android (из `apps/android`, нужны JDK 17+ в `JAVA_HOME` и `ANDROID_HOME`): `gradlew assembleDebug`, `gradlew testDebugUnitTest`, `gradlew assembleRelease` (подпись из `keystore.properties`, не в git). Rust и NDK не нужны.

## Desktop

- `apps/desktop/src-tauri/src/settings.rs` - модель настроек, хранение в `settings.json` (app config dir). Адрес сервера синхронизации зашит в `SERVER_URL` и при загрузке перезаписывает сохранённый.
- `state.rs` - `AppState`, `toggle_eyes_break`.
- `overlay.rs` - окна-перекрытия на каждый монитор, подсказка паузы, диалог игры.
- `autostart.rs` - автозапуск при входе (реестр Run через `auto-launch`, путь в кавычках; при старте релиза запись обновляется на текущий exe, debug её не трогает).
- `session.rs` - события входа/разблокировки Windows (WTS). Упражнения показываются только после `exercise_time` из настроек (по умолчанию 22:00): `game_watch` раз в сутки при наступлении времени (и при старте, если оно уже прошло) вызывает `session::trigger_exercises`. Перед показом оверлея (и при старте приложения) делается синхронизация `sync::refresh_before_show` (до 6 с, офлайн - по локальным данным), чтобы день, завершённый на телефоне, не показывал упражнения.
- `game_watch.rs` - опрос раз в 2 с: foreground-окно, запущенные процессы игр (Toolhelp), простой пользователя (`GetLastInputInfo`); передаёт это в `scheduler::Planner`, показывает диалог «это игра?» после закрытия неизвестного fullscreen-приложения.
- `scheduler.rs` - чистая логика (с тестами), когда показывать тренировку и отдых. Таймер отдыха идёт всегда, пока пользователь активен (простой больше 5 минут его ставит на паузу). Пока запущена игра типа `Focus` или неизвестное fullscreen-приложение, оверлеи не показываются; они появляются через `game_grace_min` (5 минут) после закрытия, перезапуск игры за это время сбрасывает отсчёт. Игры типа `Casual` не блокируют: отдых показывается как обычно (с подсказкой клавиши паузы, если игра в фокусе). «Напомнить через N минут» / «Напомнить потом» (после игры) - команда `snooze_reminder`, кнопки в `apps/desktop/src/lib/Snooze.svelte` на оверлеях тренировки и отдыха. Отложенные напоминания лежат в `AppState.reminders`, показывает их только `game_watch`, сессия лишь ставит запрос (`Reminders::request`). Меню «Показать упражнения» в трее показывает тренировку сразу, минуя эту логику.
- `keyhook.rs` - `WH_KEYBOARD_LL`, только наблюдает за клавишей паузы игры.
- `tray.rs`, `shortcuts.rs` - трей и глобальные хоткеи.
- `db.rs` - SQLite (`control-myself.db` в app config dir): таблицы `days` (один документ на дату), `steps`, `meta`.
- `days.rs` - правила дня (в т.ч. `add_extra_task`: упражнение только на сегодня, `extra: true` в `DayTask`, переживает пересборку списка по настройкам): показывать ли упражнения (не показываем, если день `done` или `skipped`), статусы, итог дня.
- `sync.rs` - клиент синхронизации (push грязных дней, pull по `cursor`), фон раз в 5 минут и после правок.
- `realtime.rs` - WebSocket к `/api/ws` сервера: по сообщению `days`/`all` запускает `sync::run_once` (событие `synced`), по `media`/`all` шлёт событие `media-changed`; при подключении сразу синхронизируется, при обрыве переподключается с задержкой 2-60 с. Запускается из `sync::start`.
- `media.rs` - команды галереи (`media_init/complete/list/delete`), ходят только на сервер синхронизации; байты файлов уходят из webview напрямую в B2 по presigned URL (`apps/desktop/src/lib/media.ts`, превью делается в JS). Экран: `apps/desktop/src/routes/media` (лента по дням, альбомы по дням, бесконечная прокрутка через IntersectionObserver). Превью фото делает сервер, URL превью стабильный и кэшируется веб-вью (`immutable`), не менять формат URL без нужды.
- `commands.rs` - команды для фронтенда; обёртки в `apps/desktop/src/lib/api.ts`.
- `apps/desktop/src/routes/`: `calendar` (главная; сетка на shadcn `Calendar` с выпадающими месяцем и годом, кнопкой «Сегодня» и цветом дня по статусу; шаги выбранного дня с целью `steps_goal` из настроек), `settings`, `overlay/exercises`, `overlay/rest`, `overlay/pause-hint`, `game-prompt`. График: `apps/desktop/src/lib/Chart.svelte`.

## Android

Код в `apps/android/app/src/main/java/com/dadada/self_monitoring/`.

- `applicationId` `com.dadada.self_monitoring` и ключ подписи те же, что у прежней Tauri-версии: приложение ставится поверх неё и открывает те же `filesDir/control-myself/control-myself.db` и `settings.json`. Не менять ни id, ни путь, ни схему без миграции. `versionCode` должен расти (последняя Tauri-сборка - 1355).
- `App.kt` - общий контейнер: БД, настройки, синхронизация; `revision` перезагружает экраны, `localChange()` после правки обновляет уведомление и синхронизирует.
- `data/` - модели, `SettingsStore` (сохраняет незнакомые ключи), `Db`, правила дня `Days.kt`, `Sync.kt`, `Realtime.kt` (WebSocket и периодическая синхронизация только пока приложение на экране), `Media.kt`. Адрес сервера зашит в `SERVER_URL`.
- `ExerciseReminder.kt` - уведомление об упражнениях висит с первого времени напоминания, пока день не `done`/`skipped`. Оно ongoing, но на Android 14+ его всё равно можно смахнуть, поэтому `deleteIntent` сразу возвращает его (беззвучно). В уведомлении только кнопка «Сделал»; кнопка несёт дату, чтобы вчерашняя не завершила сегодня. Любое изменение данных должно проходить через `ExerciseReminder.refresh`.
- `Scheduler` (AlarmManager) ставит напоминания (по умолчанию 10:00 и 18:00), отчёт (22:00) и полночь (убрать вчерашнее уведомление). `AlarmReceiver` → `ReportWorker` (WorkManager): шаги и здоровье, `sync`, при ошибке уведомление «Не удалось отправить» и повторы раз в 30 минут (до 8 попыток). `BootReceiver` восстанавливает всё после перезагрузки.
- `EyeRestService` (foreground, `specialUse`) + `EyeRestTimer` (чистая логика) - отдых для глаз по времени с включённым экраном: уведомление с «Начать отдых» (`RestActivity`) и «Через 5 минут».
- Метрики здоровья читают `StepsReader` и `HealthReader` из Health Connect за 7 дней (откуда их пишет Mi Fitness, нужно включить синхронизацию с Health Connect в самом Mi Fitness). Каждый тип читается, только если выдано его разрешение. Один JSON-объект на дату (таблица `health`), синхронизируется как `steps`; новые метрики добавляются без смены схемы. Экран `ui/HealthSummary.kt`. Стресса в Health Connect нет.
- `Uploads.kt` - очередь загрузок в B2 по presigned URL, живёт с процессом; снимки с камеры лежат в `cacheDir/capture` и удаляются после загрузки. Превью видео делается на телефоне, фото - на сервере. URL превью стабильный и кэшируется Coil, оригиналы на диск не кэшируются.
- `ui/` - экраны «Сегодня», «Календарь», «Галерея», «Настройки», вход.
- `GalleryLock.kt` + `ui/GalleryLockScreen.kt` - PIN из 4 цифр на галерею и вход по отпечатку (`androidx.biometric`, поэтому `MainActivity` - `FragmentActivity`). PIN хранится как PBKDF2-хэш в SharedPreferences `gallery_lock`; после 5 ошибок каждая следующая попытка ждёт 30 с. Галерея блокируется, когда приложение уходит с экрана; камера и выбор файлов не блокируют, если открыты не дольше 5 минут. Выход из аккаунта сбрасывает PIN (это и восстановление забытого). На вкладке галереи стоит `FLAG_SECURE`.
- На мобильном нет игр, хоткеев, автозагрузки.

## Desktop на Qt

- Qt 6.12.1 MinGW в `C:\Qt`, всё на C++ (без Rust и webview). Сборка: `pwsh apps/desktop-qt/build.ps1`, результат - `apps/desktop-qt/build/control-myself.exe`.
- `src/core/` - настройки, SQLite (`Qt Sql`), правила дня, планировщик (`scheduler.cpp`) и клавиши паузы без UI; тесты в `tests/` (Qt Test, запускаются из `build.ps1`; `ui_test` с переменной `CM_SCREENSHOT=<путь.png>` сохраняет снимок экрана упражнений). Данные лежат там же, где у Tauri: `%APPDATA%\com.dadada.self-monitoring`. Пока Qt-версия не заменила Tauri, это ещё одно место с типами и правилами дня.
- `controller.cpp` - состояние приложения и всё, что на экране; `game_watch.cpp` - опрос раз в 2 с и передача в планировщик; `overlay.cpp` - перекрытия на всех мониторах; `ui/` - формы и тема (только тёмная).
- `src/sync/` - протокол (`protocol.cpp`), клиент синхронизации на `QNetworkAccessManager` (`sync_client.cpp`) и WebSocket `/api/ws` (`realtime.cpp`, нужен модуль Qt WebSockets). Всё асинхронно на главном потоке; запрос синхронизации во время идущей выполняется следом за ней. Тесты в `tests/sync_test.cpp` поднимают локальный фальшивый сервер.
- `src/win/` - WinAPI: процессы и простой, события входа/разблокировки (WTS), хук клавиши паузы (ставится только на время ожидания), автозапуск (реестр Run, то же имя `Self Monitoring`, что у Tauri), пауза медиа (через Windows PowerShell: в MinGW нет заголовков `Windows.Media.Control`); кнопки «Назад», «Пауза / играть», «Вперёд» на экране отдыха шлют системные медиаклавиши.
- Галерея закрыта PIN из 4 цифр (`media/gallery_lock.cpp`, в `gallery_lock.json` только PBKDF2-хэш; экран `ui/gallery_gate.cpp`). Блокируется, когда главное окно скрывается в трей (сворачивание не блокирует), и при этом закрывается окно просмотра. Выход из аккаунта сбрасывает PIN.
- Запускается только одна копия (`win/single_instance.cpp`, именованный mutex); установщик перед заменой файлов завершает `control-myself.exe`.
- Окна и логика живут на главном потоке. Кнопки внутри оверлея закрывают его, поэтому окна удаляются через `deleteLater`.
- Главное окно (`ui/main_window.cpp`) открывается из трея и без входа показывает только кнопку входа: календарь (`calendar_page.cpp`, график `line_chart.cpp`) и настройки (`settings_page.cpp`). Экраны не зависят от `Controller`, связь через `std::function` в `main.cpp`. `ui_test` с `CM_SCREENSHOT` сохраняет и их снимки (`<путь>.calendar.png`, `<путь>.settings.png`; экран отдыха - `<путь>.rest.png`).
- Галерея: `src/media/` - запросы к серверу (`media_api.cpp`), очередь загрузок в B2 по одной (`uploader.cpp`, живёт в `Controller`) и превью видео через `Qt Multimedia` (`video_thumb.cpp`); `ui/gallery_page.cpp`, `tile_grid.cpp` (рисует только видимые плитки), `thumbs.cpp` (кэш превью на диске, оригиналы на диск не пишутся) и `media_viewer.cpp` (фото и видеоплеер). `media_test` с `CM_VIDEO=<путь.mp4>` проверяет превью на настоящем видео.

## Автообновление

- Qt и Android при запуске процесса читают `releases/latest` репозитория `veatla/self-monitoring`, берут файл `.exe` / `.apk`, проверяют SHA-256 из поля `digest` и устанавливают. Tauri-версия не обновляется.
- Пока приложение запущено, о новых релизах сообщает сервер: `server/src/releases.rs` раз в 10 минут спрашивает GitHub и через WebSocket шлёт `release:<версия>` (`hub.rs`). Клиент идёт в GitHub, только если версия новее его собственной и ещё не скачана. Нужен вход в аккаунт (без него WebSocket нет), на Android - приложение на экране.
- Релиз делается тегом `vX.Y.Z` (`.github/workflows/build.yml`): `versionName` в Android должен совпадать с тегом, `versionCode` - расти; версия Qt берётся из тега (`CM_VERSION`).
- Qt: `src/update/` (`updater.cpp` - проверка и скачивание, `auto_update.cpp` - когда ставить). Обновляется только установленная копия (рядом есть `unins000.exe`), сборка из `build/` себя не трогает. Установщик - Inno Setup (`installer.iss`, `package.ps1 -Version x.y.z`), ставит в `%LOCALAPPDATA%\Programs\control-myself` без прав администратора и после тихой установки запускает приложение.
- Android: `Updater.kt` и `data/Update.kt`; debug-сборка не обновляется (другая подпись).

## Статусы дней

- `done` - все упражнения отмечены и нажато «Готово».
- `skipped` - нажато «Пропустить на этот раз»; в этот день оверлей больше не показывается автоматически. Если потом выполнить задачи через трей «Показать упражнения», статус станет `done`.
- `pending` - запись есть, но день не завершён.
- Конфликты при синхронизации: побеждает документ с большим `updated_at`.

## Правила

- Desktop, новый плагин: добавить его права в `apps/desktop/src-tauri/capabilities/default.json`; окна перекрытий перечислены там же по label.
- Desktop: окна создавать и закрывать на главном потоке (`run_on_main_thread` из фоновых потоков).
- Desktop: оверлеи упражнений и отдыха нельзя закрыть, пока флаг в `AppState` активен; аварийный выход - хоткей и пункт трея.
