<script lang="ts">
  import { onMount } from "svelte";
  import { listen } from "@tauri-apps/api/event";
  import { Plus, X } from "@lucide/svelte";
  import { Button } from "$lib/components/ui/button";
  import { Checkbox } from "$lib/components/ui/checkbox";
  import { Input } from "$lib/components/ui/input";
  import { Label } from "$lib/components/ui/label";
  import { Textarea } from "$lib/components/ui/textarea";
  import { cn } from "$lib/utils";
  import { addExtraTask, completeDay, getToday, removeExtraTask, setTaskDone, skipDay, type DayRecord, type DayTask } from "$lib/api";

  import Snooze from "$lib/Snooze.svelte";

  // `snoozable` is set for the full-screen overlay on the desktop only.
  let {
    onfinished,
    large = false,
    snoozable = false,
  }: { onfinished?: () => void; large?: boolean; snoozable?: boolean } = $props();

  let day = $state<DayRecord | null>(null);
  let tasks = $state<DayTask[]>([]);
  let weight = $state("");
  let comment = $state("");
  let error = $state("");
  let busy = $state(false);

  const remaining = $derived(tasks.filter((t) => !t.done).length);

  async function load() {
    day = await getToday();
    tasks = day.tasks;
    weight = day.weight_kg?.toString() ?? "";
    comment = day.comment;
  }

  onMount(() => {
    load();
    // The phone can change today's state from a notification button while hidden.
    const onVisible = () => document.visibilityState === "visible" && !busy && load();
    document.addEventListener("visibilitychange", onVisible);
    // Another device changed today's state: refresh it but keep what is being typed.
    const unlisten = listen("synced", async () => {
      if (busy) return;
      const old = day;
      const fresh = await getToday();
      // Inputs follow the new values only if they were not edited here.
      if (weight === (old?.weight_kg?.toString() ?? "")) weight = fresh.weight_kg?.toString() ?? "";
      if (comment === (old?.comment ?? "")) comment = fresh.comment;
      day = fresh;
      tasks = fresh.tasks;
    });
    return () => {
      document.removeEventListener("visibilitychange", onVisible);
      unlisten.then((f) => f());
    };
  });

  function parseWeight(): number | null | undefined {
    const raw = weight.trim().replace(",", ".");
    if (!raw) return null;
    const n = Number(raw);
    if (!Number.isFinite(n)) {
      error = "Вес должен быть числом";
      return undefined;
    }
    return n;
  }

  async function toggle(task: DayTask) {
    const updated = await setTaskDone(task.id, !task.done);
    tasks = updated.tasks;
  }

  let extraTitle = $state("");
  let extraCount = $state("10");

  async function addExtra() {
    error = "";
    try {
      const updated = await addExtraTask(extraTitle, Number(extraCount));
      tasks = updated.tasks;
      extraTitle = "";
    } catch (e) {
      error = String(e);
    }
  }

  async function removeExtra(task: DayTask) {
    tasks = (await removeExtraTask(task.id)).tasks;
  }

  async function submit(action: typeof completeDay) {
    const w = parseWeight();
    if (w === undefined) return;
    error = "";
    busy = true;
    try {
      await action(w, comment);
      onfinished?.();
    } catch (e) {
      error = String(e);
    }
    busy = false;
  }
</script>

<div class={cn("flex w-[min(480px,100%)] flex-col gap-4", large && "w-[min(560px,100%)]")}>
  <p class="text-muted-foreground text-sm">
    {#if day?.status === "done"}Сегодня уже выполнено{:else if day?.status === "skipped"}Сегодня пропущено{:else}Осталось: {remaining}{/if}
  </p>
  <ul class="flex flex-col gap-3">
    {#each tasks as task (task.id)}
      <li class="flex items-center gap-2">
        <Label class={cn("cursor-pointer gap-3", large ? "text-3xl" : "text-lg")}>
          <Checkbox
            class={large ? "size-8 [&_svg]:size-6" : "size-6 [&_svg]:size-5"}
            checked={task.done}
            onCheckedChange={() => toggle(task)}
          />
          <span class={cn(task.done && "text-muted-foreground line-through")}>{task.title}: {task.count}</span>
        </Label>
        {#if task.extra}
          <Button variant="ghost" size="icon" onclick={() => removeExtra(task)} aria-label="Убрать упражнение"><X /></Button>
        {/if}
      </li>
    {/each}
  </ul>
  <form
    class="flex items-center gap-2"
    onsubmit={(e) => {
      e.preventDefault();
      addExtra();
    }}
  >
    <Input class="flex-1" bind:value={extraTitle} placeholder="Ещё упражнение на сегодня" aria-label="Название упражнения" />
    <Input class="w-20" type="number" min="1" bind:value={extraCount} aria-label="Количество" />
    <Button type="submit" variant="secondary" size="icon" aria-label="Добавить"><Plus /></Button>
  </form>

  <div class="flex flex-col gap-3">
    <div class="flex flex-col gap-1.5">
      <Label for="weight">Вес, кг (необязательно)</Label>
      <Input id="weight" class="w-32" bind:value={weight} inputmode="decimal" placeholder="80.5" />
    </div>
    <div class="flex flex-col gap-1.5">
      <Label for="comment">Комментарий (необязательно)</Label>
      <Textarea id="comment" bind:value={comment} rows={3} placeholder="Что делал дополнительно" />
    </div>
  </div>

  {#if error}<p class="text-destructive text-sm">{error}</p>{/if}

  <div class="flex flex-wrap gap-2">
    <Button size="lg" onclick={() => submit(completeDay)} disabled={remaining > 0 || tasks.length === 0 || busy}>Готово</Button>
    <Button size="lg" variant="secondary" onclick={() => submit(skipDay)} disabled={busy}>Пропустить на этот раз</Button>
  </div>
  <p class="text-muted-foreground text-xs">Если пропустить и ничего не сделать, день будет отмечен как пропущенный.</p>
  {#if snoozable}<Snooze kind="exercises" />{/if}
</div>
