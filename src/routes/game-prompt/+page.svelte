<script lang="ts">
  import { page } from "$app/state";
  import { getCurrentWindow } from "@tauri-apps/api/window";
  import { addGame, ignoreExe, type GameKind } from "$lib/api";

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

<main>
  <h2>Добавить <code>{exe}</code> в список игр?</h2>
  <label>
    Клавиша паузы
    <input bind:value={pauseKey} size="8" />
  </label>
  <button onclick={() => choose("focus")}>Да, требует концентрации (отдых для глаз включён)</button>
  <button class="secondary" onclick={() => choose("casual")}>Да, но без постоянного внимания (отдых выключен)</button>
  <button class="secondary" onclick={notGame}>Это не игра</button>
</main>

<style>
  main {
    display: flex;
    flex-direction: column;
    gap: 0.8rem;
    padding: 1.2rem;
  }
  h2 {
    margin: 0;
    font-size: 1.2rem;
  }
</style>
