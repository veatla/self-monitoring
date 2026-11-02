<script lang="ts">
  import { onMount } from "svelte";
  import { listen } from "@tauri-apps/api/event";
  import Chart from "$lib/Chart.svelte";
  import {
    dateKey,
    getDays,
    saveDayNotes,
    setDayStatus,
    type DayRecord,
    type DayStatus,
  } from "$lib/api";

  const WEEKDAYS = ["Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"];
  const STATUS_LABEL: Record<DayStatus, string> = {
    done: "Выполнено",
    skipped: "Пропущено",
    pending: "Не выполнено",
  };

  const todayKey = dateKey(new Date());
  let cursor = $state(new Date(new Date().getFullYear(), new Date().getMonth(), 1));
  let records = $state<Record<string, DayRecord>>({});
  let selected = $state(todayKey);
  let weight = $state("");
  let comment = $state("");
  let message = $state("");

  const monthTitle = $derived(
    cursor.toLocaleDateString("ru-RU", { month: "long", year: "numeric" }),
  );

  // Cells for the grid: leading blanks (Monday first) then every day of the month.
  const cells = $derived.by(() => {
    const y = cursor.getFullYear();
    const m = cursor.getMonth();
    const lead = (new Date(y, m, 1).getDay() + 6) % 7;
    const count = new Date(y, m + 1, 0).getDate();
    return [
      ...Array.from({ length: lead }, () => null),
      ...Array.from({ length: count }, (_, i) => dateKey(new Date(y, m, i + 1))),
    ];
  });

  const selectedRecord = $derived(records[selected]);
  const weightPoints = $derived(
    Object.values(records)
      .filter((r) => r.weight_kg != null)
      .sort((a, b) => a.date.localeCompare(b.date))
      .slice(-90)
      .map((r) => ({ label: r.date, value: r.weight_kg as number })),
  );
  const stepsPoints = $derived(
    Object.values(records)
      .filter((r) => r.steps != null)
      .sort((a, b) => a.date.localeCompare(b.date))
      .slice(-30)
      .map((r) => ({ label: r.date, value: r.steps as number })),
  );

  async function load() {
    // Wide range so the charts have history; the grid only reads the shown month.
    const from = dateKey(new Date(cursor.getFullYear(), cursor.getMonth() - 3, 1));
    const to = dateKey(new Date(cursor.getFullYear(), cursor.getMonth() + 1, 0));
    const list = await getDays(from, to);
    records = Object.fromEntries(list.map((r) => [r.date, r]));
  }

  function select(date: string) {
    selected = date;
    const r = records[date];
    weight = r?.weight_kg?.toString() ?? "";
    comment = r?.comment ?? "";
    message = "";
  }

  function shift(delta: number) {
    cursor = new Date(cursor.getFullYear(), cursor.getMonth() + delta, 1);
    load();
  }

  async function saveNotes() {
    const raw = weight.trim().replace(",", ".");
    const w = raw ? Number(raw) : null;
    if (w !== null && !Number.isFinite(w)) {
      message = "Вес должен быть числом";
      return;
    }
    try {
      const rec = await saveDayNotes(selected, w, comment);
      records[rec.date] = { ...records[rec.date], ...rec };
      message = "Сохранено";
    } catch (e) {
      message = String(e);
    }
  }

  async function mark(status: DayStatus) {
    try {
      const rec = await setDayStatus(selected, status);
      records[rec.date] = { ...records[rec.date], ...rec };
      message = "";
    } catch (e) {
      message = String(e);
    }
  }

  onMount(() => {
    load().then(() => select(todayKey));
    const unlisten = listen("synced", () => load());
    const onVisible = () => document.visibilityState === "visible" && load();
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      unlisten.then((f) => f());
      document.removeEventListener("visibilitychange", onVisible);
    };
  });
</script>

<main>
  <section class="calendar">
    <header>
      <button class="secondary" onclick={() => shift(-1)} aria-label="Предыдущий месяц">‹</button>
      <h2>{monthTitle}</h2>
      <button class="secondary" onclick={() => shift(1)} aria-label="Следующий месяц">›</button>
    </header>
    <div class="grid">
      {#each WEEKDAYS as d (d)}<div class="wd">{d}</div>{/each}
      {#each cells as date, i (date ?? `blank-${i}`)}
        {#if date}
          {@const status = records[date]?.status}
          <button
            class="cell {status ?? ''}"
            class:selected={date === selected}
            class:today={date === todayKey}
            onclick={() => select(date)}
            aria-label="{date}: {status ? STATUS_LABEL[status] : 'нет данных'}"
          >
            {Number(date.slice(8))}
          </button>
        {:else}
          <div></div>
        {/if}
      {/each}
    </div>
    <ul class="legend">
      <li><i class="done"></i> выполнено</li>
      <li><i class="skipped"></i> пропущено</li>
      <li><i class="pending"></i> не выполнено</li>
    </ul>
  </section>

  <section class="day">
    <h3>{selected}</h3>
    <p class="status">
      {selectedRecord ? STATUS_LABEL[selectedRecord.status] : "Нет записи"}
      {#if selectedRecord?.steps != null}· шагов: {selectedRecord.steps}{/if}
    </p>
    {#if selectedRecord?.tasks.length}
      <ul>
        {#each selectedRecord.tasks as t (t.id)}
          <li class:muted={!t.done}>{t.done ? "✓" : "○"} {t.title}: {t.count}</li>
        {/each}
      </ul>
    {/if}
    <div class="row">
      <button onclick={() => mark("done")}>Отметить выполненным</button>
      <button class="secondary" onclick={() => mark("skipped")}>Пропущено</button>
      <button class="secondary" onclick={() => mark("pending")}>Сбросить</button>
    </div>
    <label>
      Вес, кг
      <input bind:value={weight} inputmode="decimal" size="8" />
    </label>
    <label>
      Комментарий
      <textarea bind:value={comment} rows="4"></textarea>
    </label>
    <div class="row">
      <button onclick={saveNotes}>Сохранить</button>
      <span>{message}</span>
    </div>
  </section>

  <section class="charts">
    <Chart title="Вес, кг" kind="line" unit="кг" points={weightPoints} />
    <Chart title="Шаги за 30 дней" kind="bar" points={stepsPoints} />
  </section>
</main>

<style>
  main {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 1.5rem;
    padding: 1.5rem;
    max-width: 1000px;
    margin: 0 auto;
  }
  .charts {
    grid-column: 1 / -1;
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 1.5rem;
  }
  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 0.8rem;
  }
  h2,
  h3 {
    margin: 0;
    text-transform: capitalize;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    gap: 4px;
  }
  .wd {
    text-align: center;
    font-size: 0.8rem;
    opacity: 0.6;
  }
  .cell {
    aspect-ratio: 1;
    padding: 0;
    background: #1b1e27;
    border: 2px solid transparent;
  }
  .cell.done {
    background: #166534;
  }
  .cell.skipped {
    background: #92400e;
  }
  .cell.pending {
    background: #3a3f4e;
  }
  .cell.today {
    border-color: #9aa0b0;
  }
  .cell.selected {
    border-color: #3b82f6;
  }
  .legend {
    display: flex;
    gap: 1rem;
    list-style: none;
    padding: 0;
    font-size: 0.85rem;
    opacity: 0.8;
  }
  .legend i {
    display: inline-block;
    width: 0.8rem;
    height: 0.8rem;
    border-radius: 3px;
    margin-right: 0.3rem;
    vertical-align: middle;
  }
  i.done {
    background: #166534;
  }
  i.skipped {
    background: #92400e;
  }
  i.pending {
    background: #3a3f4e;
  }
  .day {
    display: flex;
    flex-direction: column;
    gap: 0.6rem;
  }
  .day ul {
    margin: 0;
    padding-left: 1.2rem;
    list-style: none;
  }
  .status {
    margin: 0;
    opacity: 0.8;
  }
  .muted {
    opacity: 0.55;
  }
  .row {
    display: flex;
    gap: 0.5rem;
    align-items: center;
    flex-wrap: wrap;
  }
  label {
    display: flex;
    flex-direction: column;
    gap: 0.3rem;
    align-items: flex-start;
  }
  textarea {
    width: 100%;
    box-sizing: border-box;
    font: inherit;
    padding: 0.5rem;
    border-radius: 6px;
    border: 1px solid #3a3f4e;
    background: #1b1e27;
    color: inherit;
    resize: vertical;
  }
  @media (max-width: 760px) {
    main,
    .charts {
      grid-template-columns: 1fr;
    }
  }
</style>
