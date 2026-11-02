<script lang="ts">
  import { onMount } from "svelte";
  import { listen } from "@tauri-apps/api/event";
  import { Check, ChevronLeft, ChevronRight, RotateCcw, Save, SkipForward } from "@lucide/svelte";
  import Chart from "$lib/Chart.svelte";
  import { Button } from "$lib/components/ui/button";
  import * as Card from "$lib/components/ui/card";
  import { Label } from "$lib/components/ui/label";
  import { Input } from "$lib/components/ui/input";
  import { Textarea } from "$lib/components/ui/textarea";
  import { cn } from "$lib/utils";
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

  const STATUS_CLASS: Record<DayStatus, string> = {
    done: "bg-emerald-700 text-white hover:bg-emerald-600",
    skipped: "bg-amber-700 text-white hover:bg-amber-600",
    pending: "bg-muted hover:bg-muted/70",
  };
</script>

<main class="mx-auto grid max-w-4xl gap-4 p-4 md:grid-cols-2">
  <Card.Root>
    <Card.Header class="flex-row items-center justify-between">
      <Button variant="outline" size="icon" onclick={() => shift(-1)} aria-label="Предыдущий месяц"><ChevronLeft /></Button>
      <Card.Title class="text-sm capitalize">{monthTitle}</Card.Title>
      <Button variant="outline" size="icon" onclick={() => shift(1)} aria-label="Следующий месяц"><ChevronRight /></Button>
    </Card.Header>
    <Card.Content class="flex flex-col gap-3">
      <div class="grid grid-cols-7 gap-1">
        {#each WEEKDAYS as d (d)}<div class="text-muted-foreground text-center text-xs">{d}</div>{/each}
        {#each cells as date, i (date ?? `blank-${i}`)}
          {#if date}
            {@const status = records[date]?.status}
            <button
              class={cn(
                "aspect-square rounded-md border-2 border-transparent text-sm transition-colors",
                status ? STATUS_CLASS[status] : "bg-card hover:bg-muted/50",
                date === todayKey && "border-muted-foreground",
                date === selected && "border-foreground",
              )}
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
        {#if selectedRecord?.steps != null}· шагов: {selectedRecord.steps}{/if}
      </Card.Description>
    </Card.Header>
    <Card.Content class="flex flex-col gap-3">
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

  <div class="grid gap-4 md:col-span-2 md:grid-cols-2">
    <Card.Root>
      <Card.Content><Chart title="Вес, кг" kind="line" unit="кг" points={weightPoints} /></Card.Content>
    </Card.Root>
    <Card.Root>
      <Card.Content><Chart title="Шаги за 30 дней" kind="bar" points={stepsPoints} /></Card.Content>
    </Card.Root>
  </div>
</main>
