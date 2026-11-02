<script lang="ts">
  import { onMount } from "svelte";
  import { mediaDelete, mediaList, type MediaItem } from "$lib/api";
  import { uploadMedia } from "$lib/media";

  let items = $state<MediaItem[]>([]);
  let nextBefore = $state<number | null>(null);
  let loading = $state(false);
  let error = $state("");
  let opened = $state<MediaItem | null>(null);
  // Files being uploaded right now, with progress 0..1 (-1 = failed).
  let uploads = $state<{ name: string; progress: number; error?: string }[]>([]);

  const busy = $derived(uploads.some((u) => u.progress >= 0 && u.progress < 1));

  async function load(reset: boolean) {
    if (loading) return;
    loading = true;
    error = "";
    try {
      const page = await mediaList(reset ? null : nextBefore);
      items = reset ? page.items : [...items, ...page.items];
      nextBefore = page.next_before;
    } catch (e) {
      error = String(e);
    } finally {
      loading = false;
    }
  }

  async function onPick(event: Event) {
    const input = event.currentTarget as HTMLInputElement;
    const files = Array.from(input.files ?? []);
    input.value = "";
    // One at a time: phone uplinks are slow and parallel PUTs just compete.
    for (const file of files) {
      const entry = { name: file.name, progress: 0 } as (typeof uploads)[number];
      uploads.push(entry);
      const state = uploads[uploads.length - 1];
      try {
        await uploadMedia(file, (f) => (state.progress = Math.min(f, 0.99)));
        state.progress = 1;
      } catch (e) {
        state.progress = -1;
        state.error = e instanceof Error ? e.message : String(e);
      }
    }
    uploads = uploads.filter((u) => u.progress < 0);
    await load(true);
  }

  async function remove(item: MediaItem) {
    if (!confirm("Удалить файл из хранилища? Это нельзя отменить.")) return;
    try {
      await mediaDelete(item.id);
      items = items.filter((i) => i.id !== item.id);
      opened = null;
    } catch (e) {
      error = String(e);
    }
  }

  const when = (ms: number) =>
    new Date(ms).toLocaleString("ru-RU", { day: "numeric", month: "long", year: "numeric", hour: "2-digit", minute: "2-digit" });

  onMount(() => load(true));
</script>

<main>
  <h1>Галерея</h1>

  <div class="actions">
    <label class="btn" class:disabled={busy}>
      Снять фото
      <input type="file" accept="image/*" capture="environment" onchange={onPick} disabled={busy} hidden />
    </label>
    <label class="btn" class:disabled={busy}>
      Снять видео
      <input type="file" accept="video/*" capture="environment" onchange={onPick} disabled={busy} hidden />
    </label>
    <label class="btn secondary" class:disabled={busy}>
      Выбрать файлы
      <input type="file" accept="image/*,video/*" multiple onchange={onPick} disabled={busy} hidden />
    </label>
  </div>

  {#each uploads as u}
    <div class="upload">
      <span>{u.name}</span>
      {#if u.progress < 0}
        <span class="err">{u.error}</span>
      {:else}
        <progress value={u.progress} max="1"></progress>
      {/if}
    </div>
  {/each}

  {#if error}<p class="err">{error}</p>{/if}

  <div class="grid">
    {#each items as item (item.id)}
      <button class="tile" onclick={() => (opened = item)} aria-label={when(item.taken_at)}>
        {#if item.thumb_url}
          <img src={item.thumb_url} alt="" loading="lazy" />
        {:else if item.kind === "photo"}
          <img src={item.url} alt="" loading="lazy" />
        {:else}
          <span class="placeholder">Видео</span>
        {/if}
        {#if item.kind === "video"}<span class="badge">▶</span>{/if}
      </button>
    {/each}
  </div>

  {#if !loading && items.length === 0 && !error}
    <p class="muted">Пока пусто. Снимите фото или видео, оно уйдёт в хранилище и не попадёт в галерею телефона.</p>
  {/if}

  {#if nextBefore !== null}
    <button class="secondary" onclick={() => load(false)} disabled={loading}>Показать ещё</button>
  {/if}
</main>

{#if opened}
  <div class="viewer" role="dialog" aria-modal="true">
    <div class="bar">
      <span>{when(opened.taken_at)}</span>
      <span class="spacer"></span>
      <button class="danger" onclick={() => opened && remove(opened)}>Удалить</button>
      <button class="secondary" onclick={() => (opened = null)}>Закрыть</button>
    </div>
    {#key opened.id}
      {#if opened.kind === "video"}
        <!-- svelte-ignore a11y_media_has_caption -->
        <video src={opened.url} controls playsinline preload="metadata"></video>
      {:else}
        <img src={opened.url} alt="" />
      {/if}
    {/key}
  </div>
{/if}

<style>
  main {
    padding: 1rem 16px 2rem;
    display: flex;
    flex-direction: column;
    gap: 0.8rem;
  }
  h1 {
    margin: 0;
    font-size: 1.5rem;
  }
  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
  }
  .btn {
    cursor: pointer;
    border-radius: 8px;
    padding: 0.5rem 1rem;
    background: #3b82f6;
    color: white;
  }
  .btn.secondary {
    background: #2a2e3a;
  }
  .btn.disabled {
    opacity: 0.4;
    pointer-events: none;
  }
  .upload {
    display: flex;
    flex-direction: column;
    gap: 0.2rem;
    font-size: 0.85rem;
  }
  .upload progress {
    width: 100%;
  }
  .err {
    color: #f87171;
    margin: 0;
  }
  .muted {
    color: #9aa0b0;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(110px, 1fr));
    gap: 4px;
  }
  .tile {
    position: relative;
    aspect-ratio: 1;
    padding: 0;
    border-radius: 4px;
    overflow: hidden;
    background: #1b1e27;
  }
  .tile img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .placeholder {
    color: #9aa0b0;
    font-size: 0.8rem;
  }
  .badge {
    position: absolute;
    right: 6px;
    bottom: 6px;
    font-size: 0.8rem;
    background: rgba(0, 0, 0, 0.6);
    border-radius: 50%;
    width: 1.5rem;
    height: 1.5rem;
    display: grid;
    place-items: center;
  }
  .viewer {
    position: fixed;
    inset: 0;
    z-index: 10;
    background: #000;
    display: flex;
    flex-direction: column;
  }
  .bar {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.6rem 16px;
    font-size: 0.85rem;
  }
  .spacer {
    flex: 1;
  }
  .danger {
    background: #b91c1c;
  }
  .viewer img,
  .viewer video {
    flex: 1;
    min-height: 0;
    width: 100%;
    object-fit: contain;
  }
</style>
