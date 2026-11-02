<script lang="ts">
  import { onMount } from "svelte";
  import { goto } from "$app/navigation";
  import { auth, refreshAuth } from "$lib/auth.svelte";
  import { isAndroid } from "$lib/platform";
  import {
    getSettings,
    saveSettings,
    syncLogout,
    syncNow,
    type Game,
    type Settings,
    type Task,
  } from "$lib/api";

  let settings = $state<Settings | null>(null);
  let autostart = $state(false);
  let status = $state("");
  let syncStatus = $state("");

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
    await refreshAuth();
    await goto("/login", { replaceState: true });
  }

  onMount(async () => {
    settings = await getSettings();
    if (!isAndroid) {
      const { isEnabled } = await import("@tauri-apps/plugin-autostart");
      autostart = await isEnabled();
    }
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
    const timeRe = /^([01]\d|2[0-3]):[0-5]\d$/;
    if (isAndroid && ![...settings.reminder_times, settings.report_time].every((t) => timeRe.test(t))) {
      status = "Время должно быть в формате ЧЧ:ММ, например 18:00";
      return;
    }
    try {
      await saveSettings($state.snapshot(settings) as Settings);
      if (!isAndroid) {
        const { enable, disable } = await import("@tauri-apps/plugin-autostart");
        if (autostart) await enable();
        else await disable();
      }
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

    {#if isAndroid}
      <section>
        <h2>Уведомления</h2>
        <label>
          Напоминания (время через запятую)
          <input
            value={settings.reminder_times.join(", ")}
            placeholder="10:00, 18:00"
            onchange={(e) =>
              settings && (settings.reminder_times = e.currentTarget.value.split(",").map((s) => s.trim()).filter(Boolean))}
          />
        </label>
        <label>Отправка отчёта за день <input bind:value={settings.report_time} placeholder="22:00" size="6" /></label>
        <p class="muted">Новое расписание применится, когда вы выйдете из приложения.</p>
      </section>
    {:else}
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
    {/if}

    <div class="row">
      <button onclick={save}>Сохранить</button>
      <span>{status}</span>
    </div>

    <section>
      <h2>Синхронизация</h2>
      <p class="muted">Вы вошли как {settings.sync_username}</p>
      <div class="row">
        <button onclick={syncManually}>Синхронизировать</button>
        <button class="secondary" onclick={logout}>Выйти</button>
      </div>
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
