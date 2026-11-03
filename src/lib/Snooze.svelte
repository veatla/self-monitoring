<script lang="ts">
  import { onMount } from "svelte";
  import { Button } from "$lib/components/ui/button";
  import * as NativeSelect from "$lib/components/ui/native-select";
  import { getGameRunning, snoozeReminder, type ReminderKind } from "$lib/api";

  let { kind }: { kind: ReminderKind } = $props();

  // 5 to 90 minutes.
  const OPTIONS = [5, 10, 15, 20, 30, 45, 60, 75, 90];
  const label = (m: number) => (m < 60 ? `${m} мин` : m % 60 === 0 ? `${m / 60} ч` : `${Math.floor(m / 60)} ч ${m % 60} мин`);

  let gameRunning = $state(false);
  let minutes = $state("15");
  let error = $state("");

  onMount(async () => {
    gameRunning = await getGameRunning();
  });

  async function snooze(m: number | null) {
    error = "";
    try {
      await snoozeReminder(kind, m);
    } catch (e) {
      error = String(e);
    }
  }
</script>

<div class="flex flex-wrap items-center gap-2">
  {#if gameRunning}
    <!-- A game is running: come back after it is closed (plus the grace period). -->
    <Button variant="outline" onclick={() => snooze(null)}>Напомнить потом</Button>
  {:else}
    <NativeSelect.Root bind:value={minutes} aria-label="Через сколько напомнить">
      {#each OPTIONS as m (m)}
        <NativeSelect.Option value={String(m)}>{label(m)}</NativeSelect.Option>
      {/each}
    </NativeSelect.Root>
    <Button variant="outline" onclick={() => snooze(Number(minutes))}>Напомнить через</Button>
  {/if}
  {#if error}<span class="text-destructive text-sm">{error}</span>{/if}
</div>
