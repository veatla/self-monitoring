<script lang="ts">
  import { onMount } from "svelte";
  import { finishRest, getSettings } from "$lib/api";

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

<main>
  <h1>Отдых для глаз</h1>
  <p class="hint">Посмотри вдаль</p>
  <div class="timer">{Math.max(left, 0)}</div>
</main>

<style>
  main {
    height: 100vh;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    background: #0b0d12;
  }
  h1 {
    font-size: 3rem;
    margin: 0;
  }
  .hint {
    font-size: 1.5rem;
    opacity: 0.7;
  }
  .timer {
    font-size: 10rem;
    font-weight: 700;
  }
</style>
