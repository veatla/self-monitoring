<script lang="ts">
  import { onMount } from "svelte";
  import { finishRest, getSettings } from "$lib/api";
  import Snooze from "$lib/Snooze.svelte";

  let left = $state(20);

  onMount(() => {
    let timer: ReturnType<typeof setInterval> | undefined;
    getSettings().then((s) => {
      left = s.break_duration_sec;
      timer = setInterval(() => {
        left -= 1;
        if (left <= 0) {
          clearInterval(timer);
          finishRest();
        }
      }, 1000);
    });
    return () => clearInterval(timer);
  });
</script>

<main class="bg-background flex h-screen flex-col items-center justify-center">
  <h1 class="text-5xl font-bold">Отдых для глаз</h1>
  <p class="text-muted-foreground mt-3 text-2xl">Посмотри вдаль</p>
  <div class="text-[10rem] leading-none font-bold tabular-nums">{Math.max(left, 0)}</div>
  <div class="mt-6"><Snooze kind="rest" /></div>
</main>
