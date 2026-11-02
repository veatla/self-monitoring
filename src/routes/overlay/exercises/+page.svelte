<script lang="ts">
  import { onMount } from "svelte";
  import { completeDay, getToday, setTaskDone, skipDay, type DayTask } from "$lib/api";

  let tasks = $state<DayTask[]>([]);
  let weight = $state("");
  let comment = $state("");
  let error = $state("");
  let busy = $state(false);

  const remaining = $derived(tasks.filter((t) => !t.done).length);

  onMount(async () => {
    const day = await getToday();
    tasks = day.tasks;
    weight = day.weight_kg?.toString() ?? "";
    comment = day.comment;
  });

  function parseWeight(): number | null | undefined {
    const raw = weight.trim().replace(",", ".");
    if (!raw) return null;
    const n = Number(raw);
    if (!Number.isFinite(n)) {
      error = "Вес должен быть числом";
      return undefined;
    }
    return n;
  }

  async function toggle(task: DayTask) {
    const day = await setTaskDone(task.id, !task.done);
    tasks = day.tasks;
  }

  async function submit(action: typeof completeDay) {
    const w = parseWeight();
    if (w === undefined) return;
    error = "";
    busy = true;
    try {
      await action(w, comment);
    } catch (e) {
      error = String(e);
      busy = false;
    }
  }
</script>

<main>
  <h1>Время размяться</h1>
  <p>Осталось: {remaining}</p>
  <ul>
    {#each tasks as task (task.id)}
      <li>
        <label>
          <input type="checkbox" checked={task.done} onchange={() => toggle(task)} />
          <span class:done={task.done}>{task.title}: {task.count}</span>
        </label>
      </li>
    {/each}
  </ul>

  <div class="notes">
    <label>
      Вес, кг (необязательно)
      <input bind:value={weight} inputmode="decimal" placeholder="80.5" size="8" />
    </label>
    <label>
      Комментарий (необязательно)
      <textarea bind:value={comment} rows="3" placeholder="Что делал дополнительно"></textarea>
    </label>
  </div>

  {#if error}<p class="error">{error}</p>{/if}

  <div class="actions">
    <button onclick={() => submit(completeDay)} disabled={remaining > 0 || busy}>Готово</button>
    <button class="secondary" onclick={() => submit(skipDay)} disabled={busy}>
      Пропустить на этот раз
    </button>
  </div>
  <p class="hint">Если пропустить и ничего не сделать, день будет отмечен как пропущенный.</p>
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
  p {
    margin: 0;
  }
  ul {
    list-style: none;
    padding: 0;
    font-size: 2rem;
    margin: 0.5rem 0;
  }
  li {
    margin: 0.8rem 0;
  }
  label {
    display: flex;
    gap: 1rem;
    align-items: center;
    cursor: pointer;
  }
  input[type="checkbox"] {
    width: 2rem;
    height: 2rem;
  }
  .done {
    text-decoration: line-through;
    opacity: 0.5;
  }
  .notes {
    display: flex;
    flex-direction: column;
    gap: 0.6rem;
    width: min(480px, 90vw);
  }
  .notes label {
    flex-direction: column;
    align-items: stretch;
    gap: 0.3rem;
    font-size: 1rem;
    cursor: default;
  }
  textarea {
    font: inherit;
    padding: 0.5rem;
    border-radius: 6px;
    border: 1px solid #3a3f4e;
    background: #1b1e27;
    color: inherit;
    resize: vertical;
  }
  .actions {
    display: flex;
    gap: 0.8rem;
  }
  .error {
    color: #f87171;
  }
  .hint {
    opacity: 0.55;
    font-size: 0.9rem;
  }
</style>
