<script lang="ts">
  import { goto } from "$app/navigation";
  import TodayForm from "$lib/TodayForm.svelte";
</script>

<main>
  <h1>Сегодня</h1>
  <TodayForm onfinished={() => goto("/calendar")} />
</main>

<style>
  main {
    padding: 1rem 16px 2rem;
    display: flex;
    flex-direction: column;
    gap: 0.8rem;
    align-items: center;
  }
  h1 {
    margin: 0;
    font-size: 1.5rem;
    align-self: flex-start;
  }
</style>
