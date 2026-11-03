<script lang="ts">
  import TodayForm from "$lib/TodayForm.svelte";
</script>

<main class="bg-background flex h-screen flex-col items-center justify-center gap-4">
  <h1 class="text-5xl font-bold">Время размяться</h1>
  <TodayForm large snoozable />
</main>
