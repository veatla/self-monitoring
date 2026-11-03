<script lang="ts">
  import { page } from "$app/state";
  import { getCurrentWindow } from "@tauri-apps/api/window";
  import { addGame, ignoreExe, type GameKind } from "$lib/api";
  import { Button } from "$lib/components/ui/button";
  import { Input } from "$lib/components/ui/input";
  import { Label } from "$lib/components/ui/label";

  const exe = $derived(page.url.searchParams.get("exe") ?? "");
  let pauseKey = $state("Esc");

  async function choose(kind: GameKind) {
    await addGame(exe, kind, pauseKey);
    await getCurrentWindow().close();
  }

  async function notGame() {
    await ignoreExe(exe);
    await getCurrentWindow().close();
  }
</script>

<main class="flex flex-col gap-3 p-5">
  <h2 class="text-sm font-semibold">Добавить <code class="bg-muted rounded px-1">{exe}</code> в список игр?</h2>
  <div class="flex items-center gap-2">
    <Label for="pause-key">Клавиша паузы</Label>
    <Input id="pause-key" class="w-24" bind:value={pauseKey} />
  </div>
  <Button size="lg" class="h-auto py-2 whitespace-normal" onclick={() => choose("focus")}>
    Да, требует концентрации (тренировка и отдых покажутся после игры)
  </Button>
  <Button size="lg" variant="secondary" class="h-auto py-2 whitespace-normal" onclick={() => choose("casual")}>
    Да, но без постоянного внимания (отдых показывается как обычно)
  </Button>
  <Button size="lg" variant="ghost" onclick={notGame}>Это не игра</Button>
</main>
