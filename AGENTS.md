# AGENTS.md

control-myself: десктопное приложение (Windows), которое заставляет делать упражнения после входа/разблокировки и напоминает об отдыхе для глаз во время игр.

## Стек

- Tauri v2 (Rust, edition 2024), SvelteKit 2 + Svelte 5 (runes), adapter-static в режиме SPA, bun.
- Телефон отложен. Весь desktop-код под `#[cfg(desktop)]`, на mobile собирается только пустой билдер.

## Команды

- `bun install`
- `bun run tauri dev` - запуск
- `bun run check` - svelte-check
- `cargo check --manifest-path src-tauri/Cargo.toml`, `cargo test --manifest-path src-tauri/Cargo.toml`
- `cargo test --manifest-path server/Cargo.toml` - тесты сервера

## Структура

- `src-tauri/src/settings.rs` - модель настроек, хранение в `settings.json` (app config dir).
- `state.rs` - `AppState`, `toggle_eyes_break`.
- `overlay.rs` - окна-перекрытия на каждый монитор, подсказка паузы, диалог игры.
- `session.rs` - события входа/разблокировки Windows (WTS).
- `game_watch.rs` - опрос foreground-окна раз в 2 с, детект fullscreen и игр, таймер отдыха.
- `keyhook.rs` - `WH_KEYBOARD_LL`, только наблюдает за клавишей паузы игры.
- `tray.rs`, `shortcuts.rs` - трей и глобальные хоткеи.
- `db.rs` - SQLite (`control-myself.db` в app config dir): таблицы `days` (один документ на дату), `steps`, `meta`.
- `days.rs` - правила дня: показывать ли упражнения (не показываем, если день `done` или `skipped`), статусы, итог дня.
- `sync.rs` - клиент синхронизации (push грязных дней, pull по `cursor`), фон раз в 5 минут и после правок.
- `commands.rs` - команды для фронтенда; обёртки в `src/lib/api.ts`.
- `src/routes/`: `calendar` (главная), `settings`, `overlay/exercises`, `overlay/rest`, `overlay/pause-hint`, `game-prompt`. График: `src/lib/Chart.svelte`.
- `server/` - отдельный crate с сервером синхронизации (axum + SQLite), см. `server/README.md`. Типы `Day`/`Steps` дублируются с клиентом, при изменении схемы править оба места.

## Статусы дней

- `done` - все упражнения отмечены и нажато «Готово».
- `skipped` - нажато «Пропустить на этот раз»; в этот день оверлей больше не показывается автоматически. Если потом выполнить задачи через трей «Показать упражнения», статус станет `done`.
- `pending` - запись есть, но день не завершён.
- Конфликты при синхронизации: побеждает документ с большим `updated_at`.

## Правила

- Новый плагин: добавить его права в `src-tauri/capabilities/default.json`; окна перекрытий перечислены там же по label.
- Окна создавать и закрывать на главном потоке (`run_on_main_thread` из фоновых потоков).
- Оверлеи упражнений и отдыха нельзя закрыть, пока флаг в `AppState` активен; аварийный выход - хоткей и пункт трея.
