<script lang="ts">
  import { onMount } from "svelte";
  import { disable, enable, isEnabled } from "@tauri-apps/plugin-autostart";
  import {
    getSettings,
    saveSettings,
    syncLogin,
    syncLogout,
    syncNow,
    type Game,
    type Settings,
    type Task,
  } from "$lib/api";

  let settings = $state<Settings | null>(null);
  let autostart = $state(false);
  let status = $state("");

  let serverUrl = $state("");
  let username = $state("");
  let password = $state("");
  let syncStatus = $state("");
  const loggedIn = $derived(!!settings?.sync_token);

  async function reloadSync() {
    const fresh = await getSettings();
    if (settings) {
      settings.server_url = fresh.server_url;
      settings.sync_username = fresh.sync_username;
      settings.sync_token = fresh.sync_token;
    }
  }

  async function login(register: boolean) {
    syncStatus = "";
    try {
      await syncLogin(serverUrl, username, password, register);
      password = "";
      await reloadSync();
      syncStatus = register ? "Аккаунт создан, синхронизация включена" : "Вход выполнен";
    } catch (e) {
      syncStatus = String(e);
    }
  }

  async function syncManually() {
    syncStatus = "Синхронизация...";
    try {
      await syncNow();
      syncStatus = "Синхронизировано";
    } catch (e) {
      syncStatus = String(e);
    }
  }

  async function logout() {
    await syncLogout();
    await reloadSync();
    syncStatus = "Вы вышли из аккаунта";
  }

  onMount(async () => {
    settings = await getSettings();
    serverUrl = settings.server_url;
    username = settings.sync_username;
    autostart = await isEnabled();
  });

  function addTask() {
    settings?.tasks.push({ id: crypto.randomUUID(), title: "", count: 10 } satisfies Task);
  }

  function removeTask(id: string) {
    if (settings) settings.tasks = settings.tasks.filter((t) => t.id !== id);
  }

  function removeGame(exe: string) {
    if (settings) settings.games = settings.games.filter((g: Game) => g.exe !== exe);
  }

  async function save() {
    if (!settings) return;
    status = "";
    try {
      await saveSettings($state.snapshot(settings) as Settings);
      if (autostart) await enable();
      else await disable();
      status = "Сохранено";
    } catch (e) {
      status = `Сохранено, но хоткей не принят: ${e}`;
    }
  }
</script>

{#if settings}
  <main>
    <h1>Настройки</h1>

    <section>
      <h2>Упражнения</h2>
      {#each settings.tasks as task (task.id)}
        <div class="row">
          <input bind:value={task.title} placeholder="Название" />
          <input type="number" min="1" bind:value={task.count} />
          <button class="secondary" onclick={() => removeTask(task.id)}>Удалить</button>
        </div>
      {/each}
      <button class="secondary" onclick={addTask}>Добавить упражнение</button>
    </section>

    <section>
      <h2>Отдых для глаз</h2>
      <label><input type="checkbox" bind:checked={settings.eyes_break_enabled} /> Включён</label>
      <label>Интервал, минут <input type="number" min="1" bind:value={settings.break_interval_min} /></label>
      <label>Длительность, секунд <input type="number" min="5" bind:value={settings.break_duration_sec} /></label>
    </section>

    <section>
      <h2>Игры</h2>
      {#each settings.games as game (game.exe)}
        <div class="row">
          <code>{game.exe}</code>
          <select bind:value={game.kind}>
            <option value="focus">Требует концентрации</option>
            <option value="casual">Без постоянного внимания</option>
          </select>
          <label>Пауза <input bind:value={game.pause_key} size="6" /></label>
          <button class="secondary" onclick={() => removeGame(game.exe)}>Удалить</button>
        </div>
      {:else}
        <p class="muted">Пока пусто. Игры добавятся после закрытия fullscreen-приложения.</p>
      {/each}
    </section>

    <section>
      <h2>Хоткеи</h2>
      <label>Вкл/выкл отдых <input bind:value={settings.toggle_hotkey} /></label>
      <label>Аварийно закрыть оверлей <input bind:value={settings.emergency_hotkey} /></label>
    </section>

    <section>
      <h2>Система</h2>
      <label><input type="checkbox" bind:checked={autostart} /> Запускать при входе в Windows</label>
      <label>
        Пользователи без упражнений (через запятую)
        <input
          value={settings.excluded_users.join(", ")}
          onchange={(e) =>
            settings && (settings.excluded_users = e.currentTarget.value.split(",").map((s) => s.trim()).filter(Boolean))}
        />
      </label>
    </section>

    <div class="row">
      <button onclick={save}>Сохранить</button>
      <span>{status}</span>
    </div>

    <section>
      <h2>Синхронизация</h2>
      {#if loggedIn}
        <p class="muted">Вы вошли как {settings.sync_username} на {settings.server_url}</p>
        <div class="row">
          <button onclick={syncManually}>Синхронизировать</button>
          <button class="secondary" onclick={logout}>Выйти</button>
        </div>
      {:else}
        <label>Адрес сервера <input bind:value={serverUrl} placeholder="https://example.com" size="32" /></label>
        <label>Логин <input bind:value={username} autocomplete="username" /></label>
        <label>Пароль <input type="password" bind:value={password} autocomplete="current-password" /></label>
        <div class="row">
          <button onclick={() => login(false)}>Войти</button>
          <button class="secondary" onclick={() => login(true)}>Зарегистрироваться</button>
        </div>
      {/if}
      {#if syncStatus}<span>{syncStatus}</span>{/if}
    </section>
  </main>
{/if}

<style>
  main {
    max-width: 720px;
    margin: 0 auto;
    padding: 1.5rem;
    display: flex;
    flex-direction: column;
    gap: 1.2rem;
  }
  h1,
  h2 {
    margin: 0;
  }
  h2 {
    font-size: 1.1rem;
    margin-bottom: 0.5rem;
  }
  section {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
    align-items: flex-start;
  }
  .row {
    display: flex;
    gap: 0.6rem;
    align-items: center;
  }
  label {
    display: flex;
    gap: 0.5rem;
    align-items: center;
  }
  .muted {
    opacity: 0.6;
    margin: 0;
  }
</style>
