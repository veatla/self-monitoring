<script lang="ts">
  import { page } from "$app/state";

  const key = $derived(page.url.searchParams.get("key") ?? "Esc");
</script>

<main>
  Нажми <kbd>{key}</kbd>, чтобы поставить игру на паузу. Затем экран закроется на отдых.
</main>

<style>
  main {
    box-sizing: border-box;
    height: 100vh;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 0 1rem;
    text-align: center;
    background: #1b1e27;
    border: 2px solid #3b82f6;
    font-size: 1.1rem;
  }
  kbd {
    margin: 0 0.4rem;
    padding: 0.1rem 0.5rem;
    border-radius: 4px;
    background: #3b82f6;
    font-weight: 700;
  }
</style>
