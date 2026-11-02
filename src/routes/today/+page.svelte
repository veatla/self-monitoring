<script lang="ts">
  import { goto } from "$app/navigation";
  import TodayForm from "$lib/TodayForm.svelte";
  import * as Card from "$lib/components/ui/card";
</script>

<main class="flex flex-col items-center gap-3 px-4 py-4">
  <Card.Root class="w-full max-w-lg">
    <Card.Header>
      <Card.Title class="text-base">Сегодня</Card.Title>
    </Card.Header>
    <Card.Content>
      <TodayForm onfinished={() => goto("/calendar")} />
    </Card.Content>
  </Card.Root>
</main>
