<script lang="ts">
  import { page } from "$app/state";

  const key = $derived(page.url.searchParams.get("key") ?? "Esc");
</script>

<main class="bg-card border-primary flex h-screen items-center justify-center border-2 px-4 text-center text-lg">
  <p>
    Нажми
    <kbd class="bg-primary text-primary-foreground mx-1 rounded px-2 py-0.5 font-bold">{key}</kbd>,
    чтобы поставить игру на паузу. Затем экран закроется на отдых.
  </p>
</main>
