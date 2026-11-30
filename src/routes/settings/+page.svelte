<script lang="ts">
  import { onMount } from "svelte";
  import { LogOut, Plus, RefreshCw, Save, Trash } from "@lucide/svelte";
  import { Button } from "$lib/components/ui/button";
  import * as Card from "$lib/components/ui/card";
  import { Input } from "$lib/components/ui/input";
  import { Label } from "$lib/components/ui/label";
  import * as NativeSelect from "$lib/components/ui/native-select";
  import { Switch } from "$lib/components/ui/switch";
  import { invoke } from "@tauri-apps/api/core";
  import { goto } from "$app/navigation";
  import { auth, refreshAuth } from "$lib/auth.svelte";
  import { isAndroid } from "$lib/platform";
  import {
    getSettings,
    previewRestScreen,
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
      autostart = await invoke<boolean>("get_autostart");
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

  let newGameExe = $state("");
  let gameError = $state("");

  /** Adds a game by executable name, e.g. `dota2` or `dota2.exe`. */
  function addGameManually() {
    if (!settings) return;
    let exe = newGameExe.trim();
    if (!exe) return;
    if (!/\.[A-Za-z0-9]+$/.test(exe)) exe += ".exe";
    if (settings.games.some((g) => g.exe.toLowerCase() === exe.toLowerCase())) {
      gameError = `${exe} уже в списке`;
      return;
    }
    settings.games.push({ exe, kind: "focus", pause_key: "Esc" });
    newGameExe = "";
    gameError = "";
  }

  async function previewRest() {
    await previewRestScreen();
  }

  async function save() {
    if (!settings) return;
    status = "";
    const timeRe = /^([01]\d|2[0-3]):[0-5]\d$/;
    if (!isAndroid && !timeRe.test(settings.exercise_time)) {
      status = "Время упражнений должно быть в формате ЧЧ:ММ, например 22:00";
      return;
    }
    if (isAndroid && ![...settings.reminder_times, settings.report_time].every((t) => timeRe.test(t))) {
      status = "Время должно быть в формате ЧЧ:ММ, например 18:00";
      return;
    }
    try {
      await saveSettings($state.snapshot(settings) as Settings);
      if (!isAndroid) {
        await invoke("set_autostart", { enabled: autostart });
      }
      status = "Сохранено";
    } catch (e) {
      status = `Сохранено, но хоткей не принят: ${e}`;
    }
  }
</script>

{#snippet field(id: string, label: string)}
  <Label for={id}>{label}</Label>
{/snippet}

{#if settings}
  <main class="mx-auto flex max-w-2xl flex-col gap-4 p-4">
    <Card.Root>
      <Card.Header><Card.Title class="text-sm">Упражнения</Card.Title></Card.Header>
      <Card.Content class="flex flex-col gap-2">
        {#each settings.tasks as task (task.id)}
          <div class="flex items-center gap-2">
            <Input class="flex-1" bind:value={task.title} placeholder="Название" />
            <Input class="w-20" type="number" min="1" bind:value={task.count} />
            <Button variant="ghost" size="icon" onclick={() => removeTask(task.id)} aria-label="Удалить"><Trash /></Button>
          </div>
        {/each}
        <Button variant="secondary" class="self-start" onclick={addTask}><Plus /> Добавить упражнение</Button>
      </Card.Content>
    </Card.Root>

    <Card.Root>
      <Card.Header><Card.Title class="text-sm">Шаги</Card.Title></Card.Header>
      <Card.Content class="flex items-center gap-3">
        {@render field("steps-goal", "Цель на день, шагов")}
        <Input id="steps-goal" class="w-28" type="number" min="0" step="500" bind:value={settings.steps_goal} />
      </Card.Content>
    </Card.Root>

    {#if isAndroid}
      <Card.Root>
        <Card.Header><Card.Title class="text-sm">Уведомления</Card.Title></Card.Header>
        <Card.Content class="flex flex-col gap-3">
          <div class="flex flex-col gap-1.5">
            {@render field("reminders", "Напоминания (время через запятую)")}
            <Input
              id="reminders"
              value={settings.reminder_times.join(", ")}
              placeholder="10:00, 18:00"
              onchange={(e) =>
                settings && (settings.reminder_times = e.currentTarget.value.split(",").map((s) => s.trim()).filter(Boolean))}
            />
          </div>
          <div class="flex flex-col gap-1.5">
            {@render field("report", "Отправка отчёта за день")}
            <Input id="report" class="w-28" bind:value={settings.report_time} placeholder="22:00" />
          </div>
          <div class="flex flex-col gap-1.5">
            {@render field("sound", "Звук напоминаний")}
            <NativeSelect.Root id="sound" bind:value={settings.reminder_sound}>
              <NativeSelect.Option value="notification">Обычное уведомление</NativeSelect.Option>
              <NativeSelect.Option value="ringtone">Рингтон</NativeSelect.Option>
              <NativeSelect.Option value="alarm">Будильник</NativeSelect.Option>
              <NativeSelect.Option value="silent">Без звука</NativeSelect.Option>
            </NativeSelect.Root>
          </div>
          <p class="text-muted-foreground text-xs">Новое расписание применится, когда вы выйдете из приложения.</p>
        </Card.Content>
      </Card.Root>
    {:else}
      <Card.Root>
        <Card.Header><Card.Title class="text-sm">Время упражнений</Card.Title></Card.Header>
        <Card.Content class="flex flex-col gap-3">
          <div class="flex items-center gap-3">
            {@render field("exercise-time", "Показывать окно с тренировкой в")}
            <Input id="exercise-time" class="w-28" bind:value={settings.exercise_time} placeholder="22:00" />
          </div>
          <p class="text-muted-foreground text-xs">
            Окно появляется в это время (если не запущена игра, тогда после неё). Если компьютер включили
            позже, окно покажется при запуске или разблокировке. День выполнен или пропущен - не показывается.
          </p>
        </Card.Content>
      </Card.Root>

      <Card.Root>
        <Card.Header><Card.Title class="text-sm">Отдых для глаз</Card.Title></Card.Header>
        <Card.Content class="flex flex-col gap-3">
          <Label class="gap-3"><Switch bind:checked={settings.eyes_break_enabled} /> Включён</Label>
          <div class="flex items-center gap-3">
            {@render field("interval", "Интервал, минут")}
            <Input id="interval" class="w-24" type="number" min="1" bind:value={settings.break_interval_min} />
          </div>
          <div class="flex items-center gap-3">
            {@render field("duration", "Длительность, секунд")}
            <Input id="duration" class="w-24" type="number" min="5" bind:value={settings.break_duration_sec} />
          </div>
          <div class="flex items-center gap-3">
            {@render field("grace", "Пауза после закрытия игры, минут")}
            <Input id="grace" class="w-24" type="number" min="0" bind:value={settings.game_grace_min} />
          </div>
          <p class="text-muted-foreground text-xs">
            Таймер идёт всегда. Пока запущена игра «Требует концентрации» (или любое fullscreen-приложение),
            тренировка и отдых не показываются, а появляются через эту паузу после её закрытия. Если игру
            перезапустить раньше, отсчёт начнётся заново.
          </p>
          <div class="flex items-center gap-3">
            <Button variant="secondary" onclick={previewRest}>Показать экран отдыха сейчас</Button>
            <span class="text-muted-foreground text-xs">Проверка: закроется сам после таймера</span>
          </div>
        </Card.Content>
      </Card.Root>

      <Card.Root>
        <Card.Header><Card.Title class="text-sm">Игры</Card.Title></Card.Header>
        <Card.Content class="flex flex-col gap-3">
          {#each settings.games as game (game.exe)}
            <div class="flex flex-wrap items-center gap-2">
              <code class="bg-muted rounded px-1.5 py-0.5 text-xs">{game.exe}</code>
              <NativeSelect.Root bind:value={game.kind}>
                <NativeSelect.Option value="focus">Требует концентрации (всё после игры)</NativeSelect.Option>
                <NativeSelect.Option value="casual">Без постоянного внимания (отдых как обычно)</NativeSelect.Option>
              </NativeSelect.Root>
              <Label class="gap-2">Пауза <Input class="w-20" bind:value={game.pause_key} /></Label>
              <Button variant="ghost" size="icon" onclick={() => removeGame(game.exe)} aria-label="Удалить"><Trash /></Button>
            </div>
          {:else}
            <p class="text-muted-foreground text-xs">
              Пока пусто. Отдых для глаз работает только для игр из этого списка: добавьте игру здесь или
              закройте fullscreen-приложение, и приложение спросит про него.
            </p>
          {/each}
          <div class="flex flex-wrap items-center gap-2">
            <Input
              class="w-48"
              bind:value={newGameExe}
              placeholder="dota2.exe"
              aria-label="Имя exe-файла игры"
              onkeydown={(e) => e.key === "Enter" && addGameManually()}
            />
            <Button variant="secondary" onclick={addGameManually}><Plus /> Добавить игру</Button>
            {#if gameError}<span class="text-destructive text-xs">{gameError}</span>{/if}
          </div>
          <p class="text-muted-foreground text-xs">
            Имя файла видно в диспетчере задач (вкладка «Подробности»). После добавления нажмите «Сохранить».
          </p>
        </Card.Content>
      </Card.Root>

      <Card.Root>
        <Card.Header><Card.Title class="text-sm">Хоткеи</Card.Title></Card.Header>
        <Card.Content class="flex flex-col gap-3">
          <div class="flex flex-col gap-1.5">
            {@render field("hk-toggle", "Вкл/выкл отдых")}
            <Input id="hk-toggle" bind:value={settings.toggle_hotkey} />
          </div>
          <div class="flex flex-col gap-1.5">
            {@render field("hk-emergency", "Аварийно закрыть оверлей")}
            <Input id="hk-emergency" bind:value={settings.emergency_hotkey} />
          </div>
        </Card.Content>
      </Card.Root>

      <Card.Root>
        <Card.Header><Card.Title class="text-sm">Система</Card.Title></Card.Header>
        <Card.Content class="flex flex-col gap-3">
          <Label class="gap-3"><Switch bind:checked={autostart} /> Запускать при входе в Windows</Label>
          <div class="flex flex-col gap-1.5">
            {@render field("excluded", "Пользователи без упражнений (через запятую)")}
            <Input
              id="excluded"
              value={settings.excluded_users.join(", ")}
              onchange={(e) =>
                settings && (settings.excluded_users = e.currentTarget.value.split(",").map((s) => s.trim()).filter(Boolean))}
            />
          </div>
        </Card.Content>
      </Card.Root>
    {/if}

    <div class="flex items-center gap-3">
      <Button size="lg" onclick={save}><Save /> Сохранить</Button>
      <span class="text-muted-foreground text-xs">{status}</span>
    </div>

    <Card.Root>
      <Card.Header>
        <Card.Title class="text-sm">Синхронизация</Card.Title>
        <Card.Description>Вы вошли как {settings.sync_username}</Card.Description>
      </Card.Header>
      <Card.Content class="flex flex-col gap-3">
        <div class="flex flex-wrap gap-2">
          <Button onclick={syncManually}><RefreshCw /> Синхронизировать</Button>
          <Button variant="secondary" onclick={logout}><LogOut /> Выйти</Button>
        </div>
        {#if syncStatus}<span class="text-muted-foreground text-xs">{syncStatus}</span>{/if}
      </Card.Content>
    </Card.Root>
  </main>
{/if}
