<script lang="ts">
  import { onMount, untrack } from "svelte";
  import { getLocalTimeZone, parseDate, today, type DateValue } from "@internationalized/date";
  import { listen } from "@tauri-apps/api/event";
  import { CalendarCheck, Check, RotateCcw, Save, SkipForward } from "@lucide/svelte";
  import Chart from "$lib/Chart.svelte";
  import HealthSummary from "$lib/HealthSummary.svelte";
  import { Button } from "$lib/components/ui/button";
  import { Calendar, Day as CalendarDay } from "$lib/components/ui/calendar";
  import * as Card from "$lib/components/ui/card";
  import { Label } from "$lib/components/ui/label";
  import { Input } from "$lib/components/ui/input";
  import { Textarea } from "$lib/components/ui/textarea";
  import { cn } from "$lib/utils";
  import {
    dateKey,
    getDays,
    getSettings,
    stepsStatus,
    healthStatus,
    saveDayNotes,
    setDayStatus,
    type DayRecord,
    type DayStatus,
  } from "$lib/api";

  const STATUS_LABEL: Record<DayStatus, string> = {
    done: "Выполнено",
    skipped: "Пропущено",
    pending: "Не выполнено",
  };

  const todayKey = dateKey(new Date());
  // The month shown by the calendar; the dropdowns and arrows move it.
  let placeholder = $state<DateValue>(today(getLocalTimeZone()));
  let value = $state<DateValue | undefined>(today(getLocalTimeZone()));
  let stepsGoal = $state(10000);
  // Why the phone has no steps (set by the Android side); empty when all is well.
  let stepsNote = $state<string | null>(null);
  // Which health metrics the phone cannot read (missing permissions); empty when all is well.
  let healthNote = $state<string | null>(null);
  let records = $state<Record<string, DayRecord>>({});
  let selected = $state(todayKey);
  let weight = $state("");
  let comment = $state("");
  let message = $state("");

  const cursor = $derived(new Date(placeholder.year, placeholder.month - 1, 1));

  const selectedRecord = $derived(records[selected]);
  const weightPoints = $derived(
    Object.values(records)
      .filter((r) => r.weight_kg != null)
      .sort((a, b) => a.date.localeCompare(b.date))
      .slice(-90)
      .map((r) => ({ label: r.date, value: r.weight_kg as number })),
  );
  async function load() {
    // Wide range so the charts have history; the grid only reads the shown month.
    const from = dateKey(new Date(cursor.getFullYear(), cursor.getMonth() - 3, 1));
    const to = dateKey(new Date(cursor.getFullYear(), cursor.getMonth() + 1, 0));
    const list = await getDays(from, to);
    records = Object.fromEntries(list.map((r) => [r.date, r]));
  }

  /**
   * Reload after another device changed something. The weight and comment inputs
   * follow the new values only if the user has not edited them in the meantime.
   */
  async function reloadKeepingEdits() {
    const before = records[selected];
    const oldWeight = before?.weight_kg?.toString() ?? "";
    const oldComment = before?.comment ?? "";
    await load();
    const now = records[selected];
    if (weight === oldWeight) weight = now?.weight_kg?.toString() ?? "";
    if (comment === oldComment) comment = now?.comment ?? "";
  }

  function select(date: string) {
    selected = date;
    value = parseDate(date);
    const r = records[date];
    weight = r?.weight_kg?.toString() ?? "";
    comment = r?.comment ?? "";
    message = "";
  }

  function goToday() {
    const t = today(getLocalTimeZone());
    placeholder = t;
    value = t;
    select(todayKey);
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
    getSettings().then((s) => (stepsGoal = s.steps_goal));
    stepsStatus().then((n) => (stepsNote = n));
    healthStatus().then((n) => (healthNote = n));
    load().then(() => select(todayKey));
    const unlisten = listen("synced", () => {
      reloadKeepingEdits();
      stepsStatus().then((n) => (stepsNote = n));
      healthStatus().then((n) => (healthNote = n));
    });
    const onVisible = () => document.visibilityState === "visible" && reloadKeepingEdits();
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      unlisten.then((f) => f());
      document.removeEventListener("visibilitychange", onVisible);
    };
  });

  // Reload when the visible month changes (arrows or dropdowns). `!` beats the
  // calendar's own "today" and "selected" colors so the status stays visible.
  $effect(() => {
    void placeholder.year;
    void placeholder.month;
    untrack(() => load());
  });

  const STATUS_CLASS: Record<DayStatus, string> = {
    done: "bg-emerald-700! text-white!",
    skipped: "bg-amber-700! text-white!",
    pending: "bg-muted!",
  };

  const stepsPercent = $derived(
    selectedRecord?.steps != null && stepsGoal > 0 ? Math.min(100, (selectedRecord.steps / stepsGoal) * 100) : 0,
  );
</script>

<main class="mx-auto grid max-w-4xl gap-4 p-4 md:grid-cols-2">
  <Card.Root>
    <Card.Header class="flex-row items-center justify-between">
      <Card.Title class="text-sm">Календарь</Card.Title>
      <Button variant="outline" size="sm" onclick={goToday}><CalendarCheck /> Сегодня</Button>
    </Card.Header>
    <Card.Content class="flex flex-col gap-3">
      <Calendar
        type="single"
        bind:value
        bind:placeholder
        locale="ru-RU"
        weekStartsOn={1}
        captionLayout="dropdown"
        monthFormat="long"
        preventDeselect
        class="mx-auto w-fit p-0 [--cell-size:--spacing(10)]"
        onValueChange={(v) => v && v.toString() !== selected && select(v.toString())}
      >
        {#snippet day({ day, outsideMonth })}
          {@const status = records[day.toString()]?.status}
          <CalendarDay
            class={cn(
              status && !outsideMonth && STATUS_CLASS[status],
              "data-[selected]:ring-foreground data-[selected]:ring-2",
              outsideMonth && "opacity-40",
            )}
          />
        {/snippet}
      </Calendar>
      <ul class="text-muted-foreground flex flex-wrap gap-4 text-xs">
        <li class="flex items-center gap-1.5"><i class="size-3 rounded-sm bg-emerald-700"></i> выполнено</li>
        <li class="flex items-center gap-1.5"><i class="size-3 rounded-sm bg-amber-700"></i> пропущено</li>
        <li class="flex items-center gap-1.5"><i class="bg-muted size-3 rounded-sm"></i> не выполнено</li>
      </ul>
    </Card.Content>
  </Card.Root>

  <Card.Root>
    <Card.Header>
      <Card.Title class="text-sm">{selected}</Card.Title>
      <Card.Description>
        {selectedRecord ? STATUS_LABEL[selectedRecord.status] : "Нет записи"}
      </Card.Description>
    </Card.Header>
    <Card.Content class="flex flex-col gap-3">
      <div class="flex flex-col gap-1.5">
        <div class="flex items-baseline justify-between text-sm">
          <span>Шаги</span>
          <span class="text-muted-foreground text-xs">
            {selectedRecord?.steps != null ? selectedRecord.steps : "нет данных"}{stepsGoal > 0 ? ` / ${stepsGoal}` : ""}
          </span>
        </div>
        <div class="bg-muted h-2 overflow-hidden rounded-full">
          <div class="bg-primary h-full rounded-full" style="width: {stepsPercent}%"></div>
        </div>
        {#if stepsNote && selected === todayKey && selectedRecord?.steps == null}
          <p class="text-muted-foreground text-xs">{stepsNote}</p>
        {/if}
      </div>
      <HealthSummary health={selectedRecord?.health} note={selected === todayKey ? healthNote : null} />
      {#if selectedRecord?.tasks.length}
        <ul class="text-sm">
          {#each selectedRecord.tasks as t (t.id)}
            <li class={cn(!t.done && "text-muted-foreground")}>{t.done ? "✓" : "○"} {t.title}: {t.count}</li>
          {/each}
        </ul>
      {/if}
      <div class="flex flex-wrap gap-2">
        <Button onclick={() => mark("done")}><Check /> Выполнено</Button>
        <Button variant="secondary" onclick={() => mark("skipped")}><SkipForward /> Пропущено</Button>
        <Button variant="secondary" onclick={() => mark("pending")}><RotateCcw /> Сбросить</Button>
      </div>
      <div class="flex flex-col gap-1.5">
        <Label for="weight">Вес, кг</Label>
        <Input id="weight" class="w-32" bind:value={weight} inputmode="decimal" />
      </div>
      <div class="flex flex-col gap-1.5">
        <Label for="comment">Комментарий</Label>
        <Textarea id="comment" bind:value={comment} rows={4} />
      </div>
      <div class="flex items-center gap-3">
        <Button onclick={saveNotes}><Save /> Сохранить</Button>
        <span class="text-muted-foreground text-xs">{message}</span>
      </div>
    </Card.Content>
  </Card.Root>

  <Card.Root class="md:col-span-2">
    <Card.Content><Chart title="Вес, кг" kind="line" unit="кг" points={weightPoints} /></Card.Content>
  </Card.Root>
</main>
