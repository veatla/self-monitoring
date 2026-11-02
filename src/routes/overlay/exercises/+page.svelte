<script lang="ts">
  import TodayForm from "$lib/TodayForm.svelte";
</script>

<main>
  <h1>Время размяться</h1>
  <TodayForm large />
</main>

<style>
  main {
    height: 100vh;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.8rem;
    background: #0b0d12;
  }
  h1 {
    font-size: 3rem;
    margin: 0;
  }
</style>
