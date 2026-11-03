<script lang="ts">
  import { onMount, untrack } from "svelte";
  import { listen } from "@tauri-apps/api/event";
  import {
    Camera,
    ChevronLeft,
    CircleAlert,
    Folder,
    Images,
    Play,
    RotateCcw,
    Trash,
    Video,
    X,
  } from "@lucide/svelte";
  import * as AlertDialog from "$lib/components/ui/alert-dialog";
  import { Button, buttonVariants } from "$lib/components/ui/button";
  import * as Dialog from "$lib/components/ui/dialog";
  import * as Tabs from "$lib/components/ui/tabs";
  import {
    dateKey,
    mediaAlbums,
    mediaDelete,
    mediaList,
    type MediaAlbum,
    type MediaCursor,
    type MediaItem,
  } from "$lib/api";
  import { useBack } from "$lib/back.svelte";
  import { isAbort, uploadMedia } from "$lib/media";

  interface Upload {
    id: number;
    file: File;
    preview: string;
    isVideo: boolean;
    /** 0..1 */
    progress: number;
    error: string;
    controller: AbortController | null;
  }

  type View = "timeline" | "albums";

  let view = $state<View>("timeline");
  /** Day (YYYY-MM-DD) of the opened album, or null for the whole timeline. */
  let album = $state<string | null>(null);

  let items = $state<MediaItem[]>([]);
  let nextBefore = $state<MediaCursor | null>(null);
  let albums = $state<MediaAlbum[]>([]);
  let nextAlbum = $state<string | null>(null);
  let loading = $state(false);
  let loaded = $state(false);
  let error = $state("");
  let opened = $state<MediaItem | null>(null);
  let pendingDelete = $state<MediaItem | null>(null);
  let uploads = $state<Upload[]>([]);
  let sentinel = $state<HTMLElement | null>(null);

  // Android back closes the viewer / the confirmation instead of leaving the app.
  useBack(() => !!opened, () => (opened = null));
  useBack(() => !!pendingDelete, () => (pendingDelete = null));

  let counter = 0;
  // Bumped on every reset so a slow response for the previous view is ignored.
  let generation = 0;
  // Uploads run one at a time: phone uplinks are slow and parallel PUTs just compete.
  let queue: Promise<void> = Promise.resolve();

  const hasMore = $derived(view === "albums" ? nextAlbum !== null : nextBefore !== null);

  const todayKey = dateKey(new Date());
  const yesterdayKey = dateKey(new Date(Date.now() - 86_400_000));

  function dayTitle(key: string): string {
    if (key === todayKey) return "Сегодня";
    if (key === yesterdayKey) return "Вчера";
    const [y, m, d] = key.split("-").map(Number);
    return new Date(y, m - 1, d).toLocaleDateString("ru-RU", {
      day: "numeric",
      month: "long",
      year: y === new Date().getFullYear() ? undefined : "numeric",
      weekday: "long",
    });
  }

  /** Items split by local day, newest first (the list is already in that order). */
  const groups = $derived.by(() => {
    const out: { day: string; items: MediaItem[] }[] = [];
    for (const item of items) {
      const day = dateKey(new Date(item.taken_at));
      const last = out[out.length - 1];
      if (last?.day === day) last.items.push(item);
      else out.push({ day, items: [item] });
    }
    return out;
  });

  async function load(reset: boolean) {
    if (loading && !reset) return;
    if (reset) generation++;
    const mine = generation;
    loading = true;
    error = "";
    try {
      if (view === "albums") {
        const page = await mediaAlbums(reset ? null : nextAlbum);
        if (mine !== generation) return;
        albums = reset ? page.albums : [...albums, ...page.albums];
        nextAlbum = page.next_before;
      } else {
        const page = await mediaList(reset ? null : nextBefore, album);
        if (mine !== generation) return;
        items = reset ? page.items : [...items, ...page.items];
        nextBefore = page.next_before;
      }
      loaded = true;
    } catch (e) {
      if (mine === generation) error = String(e);
    } finally {
      if (mine === generation) loading = false;
    }
  }

  /** Switches the view or album and starts from the top. */
  function show(nextView: View, nextAlbumDay: string | null = null) {
    view = nextView;
    album = nextAlbumDay;
    items = [];
    albums = [];
    nextBefore = null;
    nextAlbum = null;
    loaded = false;
    load(true);
  }

  /**
   * After an upload: fetch the newest page and merge it in, instead of resetting,
   * so the part of the list the user already scrolled through stays.
   */
  async function refreshHead() {
    if (view !== "timeline") return;
    const mine = generation;
    try {
      const page = await mediaList(null, album);
      if (mine !== generation) return;
      const known = new Set(items.map((i) => i.id));
      const fresh = page.items.filter((i) => !known.has(i.id));
      if (fresh.length) items = [...fresh, ...items].sort((a, b) => b.taken_at - a.taken_at);
    } catch (e) {
      error = String(e);
    }
  }

  // Infinite scroll: whenever the sentinel below the list is (about to be) on
  // screen and there is more, load the next page. The observer is recreated
  // after every page so a sentinel that is still visible loads again.
  $effect(() => {
    void items.length;
    void albums.length;
    const el = sentinel;
    if (!el || !hasMore) return;
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) untrack(() => load(false));
      },
      { rootMargin: "800px" },
    );
    observer.observe(el);
    return () => observer.disconnect();
  });

  function drop(id: number) {
    const u = uploads.find((x) => x.id === id);
    if (u) URL.revokeObjectURL(u.preview);
    uploads = uploads.filter((x) => x.id !== id);
  }

  async function run(id: number) {
    const u = uploads.find((x) => x.id === id);
    // Cancelled while waiting in the queue, or already running.
    if (!u || u.controller) return;
    const controller = new AbortController();
    u.controller = controller;
    try {
      await uploadMedia(u.file, {
        signal: controller.signal,
        onProgress: (f) => (u.progress = Math.min(f, 0.99)),
      });
      drop(id);
      await refreshHead();
    } catch (e) {
      if (isAbort(e)) drop(id);
      else u.error = e instanceof Error ? e.message : String(e);
    } finally {
      u.controller = null;
    }
  }

  function start(id: number) {
    const u = uploads.find((x) => x.id === id);
    if (u) {
      u.error = "";
      u.progress = 0;
    }
    queue = queue.then(() => run(id));
  }

  function onPick(event: Event) {
    const input = event.currentTarget as HTMLInputElement;
    const files = Array.from(input.files ?? []);
    input.value = "";
    for (const file of files) {
      const id = ++counter;
      uploads.unshift({
        id,
        file,
        preview: URL.createObjectURL(file),
        isVideo: file.type.startsWith("video/") || /\.(mp4|mov|webm|3gp|mkv)$/i.test(file.name),
        progress: 0,
        error: "",
        controller: null,
      });
      start(id);
    }
  }

  /** The center button: cancel while uploading or queued, retry after a failure. */
  function centerAction(u: Upload) {
    if (u.error) start(u.id);
    else if (u.controller) u.controller.abort();
    else drop(u.id);
  }

  async function remove(item: MediaItem) {
    pendingDelete = null;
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

  // Ring geometry for the upload progress circle.
  const RADIUS = 20;
  const CIRCUMFERENCE = 2 * Math.PI * RADIUS;

  onMount(() => {
    load(true);
    // A file was added or removed from another device.
    const unlisten = listen("media-changed", () => (view === "timeline" ? refreshHead() : load(true)));
    return () => {
      unlisten.then((f) => f());
    };
  });
</script>

{#snippet preview(src: string)}
  <!-- Hidden on error so the placeholder icon behind it shows through. -->
  <img
    class="absolute inset-0 size-full object-cover"
    {src}
    alt=""
    loading="lazy"
    decoding="async"
    onerror={(e) => ((e.currentTarget as HTMLImageElement).style.visibility = "hidden")}
  />
{/snippet}

{#snippet skeletons()}
  {#each Array(12) as _, i (i)}
    <div class="bg-card aspect-square animate-pulse rounded-md"></div>
  {/each}
{/snippet}

<main class="flex flex-col gap-3 p-4">
  <div class="flex flex-wrap gap-2">
    <label class={buttonVariants({ size: "lg" }) + " cursor-pointer"}>
      <Camera /> Фото
      <input type="file" accept="image/*" capture="environment" onchange={onPick} hidden />
    </label>
    <label class={buttonVariants({ size: "lg" }) + " cursor-pointer"}>
      <Video /> Видео
      <input type="file" accept="video/*" capture="environment" onchange={onPick} hidden />
    </label>
    <label class={buttonVariants({ size: "lg", variant: "secondary" }) + " cursor-pointer"}>
      <Images /> Из галереи
      <input type="file" accept="image/*,video/*" multiple onchange={onPick} hidden />
    </label>
  </div>

  {#if album}
    <div class="flex items-center gap-2">
      <Button variant="outline" size="icon" onclick={() => show("albums")} aria-label="К альбомам"><ChevronLeft /></Button>
      <h2 class="text-sm font-semibold capitalize">{dayTitle(album)}</h2>
    </div>
  {:else}
    <Tabs.Root value={view} onValueChange={(v) => show(v as View)}>
      <Tabs.List>
        <Tabs.Trigger value="timeline">Лента</Tabs.Trigger>
        <Tabs.Trigger value="albums">Альбомы</Tabs.Trigger>
      </Tabs.List>
    </Tabs.Root>
  {/if}

  {#if error}<p class="text-destructive text-sm">{error}</p>{/if}

  {#if view === "albums"}
    <div class="grid grid-cols-[repeat(auto-fill,minmax(140px,1fr))] gap-2">
      {#each albums as a (a.day)}
        <button
          class="bg-card relative grid aspect-square place-items-center overflow-hidden rounded-md text-left"
          onclick={() => show("timeline", a.day)}
        >
          <Folder class="text-muted-foreground absolute" />
          {@render preview(a.cover_thumb_url)}
          <span class="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/80 to-transparent p-2 pt-6 text-white">
            <span class="block text-xs font-semibold capitalize">{dayTitle(a.day)}</span>
            <span class="text-xs opacity-80">{a.count}</span>
          </span>
        </button>
      {/each}
      {#if loading && albums.length === 0}{@render skeletons()}{/if}
    </div>
    {#if loaded && albums.length === 0 && !error}
      <p class="text-muted-foreground text-sm">Альбомов пока нет. Они появляются сами, по одному на каждый день.</p>
    {/if}
  {:else}
    {#if uploads.length}
      <section class="flex flex-col gap-1">
        <h3 class="text-muted-foreground text-xs font-medium">Загружается</h3>
        <div class="grid grid-cols-[repeat(auto-fill,minmax(110px,1fr))] gap-1">
          {#each uploads as u (u.id)}
            <div class="bg-card relative grid aspect-square place-items-center overflow-hidden rounded-md" title={u.error}>
              {#if u.isVideo}
                <!-- svelte-ignore a11y_media_has_caption -->
                <video class="absolute inset-0 size-full object-cover" src={u.preview + "#t=0.1"} preload="metadata" muted playsinline></video>
              {:else}
                <img class="absolute inset-0 size-full object-cover" src={u.preview} alt="" />
              {/if}
              <div class="absolute inset-0 bg-black/45"></div>
              {#if u.error}
                <span class="text-destructive absolute top-1.5 left-1.5 grid rounded-full bg-white/90"><CircleAlert size={20} /></span>
              {/if}
              <div class="relative size-[52px]">
                <svg class="-rotate-90" viewBox="0 0 48 48" width="52" height="52" fill="none" stroke-width="3">
                  <circle class="stroke-white/30" cx="24" cy="24" r={RADIUS} />
                  {#if !u.error}
                    <circle
                      class="stroke-white transition-[stroke-dashoffset] duration-200 ease-linear"
                      stroke-linecap="round"
                      cx="24"
                      cy="24"
                      r={RADIUS}
                      stroke-dasharray={CIRCUMFERENCE}
                      stroke-dashoffset={CIRCUMFERENCE * (1 - u.progress)}
                    />
                  {/if}
                </svg>
                <button
                  class="absolute inset-0 m-auto grid size-8 place-items-center rounded-full text-white hover:bg-white/15"
                  onclick={() => centerAction(u)}
                  aria-label={u.error ? "Повторить" : "Отменить"}
                >
                  {#if u.error}<RotateCcw size={20} />{:else}<X size={20} />{/if}
                </button>
              </div>
              {#if !u.error}
                <span class="absolute bottom-1.5 w-full text-center text-xs text-white">{Math.round(u.progress * 100)}%</span>
              {/if}
            </div>
          {/each}
        </div>
      </section>
    {/if}

    {#each groups as g (g.day)}
      <section class="flex flex-col gap-1">
        {#if !album}
          <h3 class="bg-background/90 sticky top-0 z-10 py-1 text-xs font-semibold capitalize backdrop-blur">{dayTitle(g.day)}</h3>
        {/if}
        <div class="grid grid-cols-[repeat(auto-fill,minmax(110px,1fr))] gap-1">
          {#each g.items as item (item.id)}
            <button
              class="bg-card relative grid aspect-square place-items-center overflow-hidden rounded-md"
              onclick={() => (opened = item)}
              aria-label={when(item.taken_at)}
            >
              {#if item.kind === "video"}
                <Video class="text-muted-foreground absolute" />
              {:else}
                <Images class="text-muted-foreground absolute" />
              {/if}
              {@render preview(item.thumb_url)}
              {#if item.kind === "video"}
                <span class="absolute right-1.5 bottom-1.5 grid size-6 place-items-center rounded-full bg-black/60 text-white">
                  <Play size={14} fill="currentColor" />
                </span>
              {/if}
            </button>
          {/each}
        </div>
      </section>
    {/each}

    {#if loading && items.length === 0}
      <div class="grid grid-cols-[repeat(auto-fill,minmax(110px,1fr))] gap-1">{@render skeletons()}</div>
    {/if}

    {#if loaded && items.length === 0 && uploads.length === 0 && !error}
      <p class="text-muted-foreground text-sm">
        {album ? "В этот день ничего нет." : "Пока пусто. Снимите фото или видео, оно уйдёт в хранилище и не попадёт в галерею телефона."}
      </p>
    {/if}
  {/if}

  <!-- Infinite scroll trigger; the effect above watches it. -->
  {#if hasMore}
    <div bind:this={sentinel} class="text-muted-foreground flex h-12 items-center justify-center text-xs">
      {loading ? "Загрузка..." : ""}
    </div>
  {/if}
</main>

<Dialog.Root open={!!opened} onOpenChange={(o) => !o && (opened = null)}>
  <Dialog.Content class="flex h-[90vh] flex-col gap-2 p-2 sm:max-w-4xl">
    {#if opened}
      <div class="flex items-center gap-2 pr-10 pl-1">
        <Dialog.Title class="flex-1 text-xs font-normal">{when(opened.taken_at)}</Dialog.Title>
        <Button variant="destructive" size="icon" onclick={() => (pendingDelete = opened)} aria-label="Удалить"><Trash /></Button>
      </div>
      <Dialog.Description class="sr-only">Просмотр файла</Dialog.Description>
      {#key opened.id}
        {#if opened.kind === "video"}
          <!-- svelte-ignore a11y_media_has_caption -->
          <video class="min-h-0 w-full flex-1 object-contain" src={opened.url} controls playsinline preload="metadata"></video>
        {:else}
          <img class="min-h-0 w-full flex-1 object-contain" src={opened.url} alt="" />
        {/if}
      {/key}
    {/if}
  </Dialog.Content>
</Dialog.Root>

<AlertDialog.Root open={!!pendingDelete} onOpenChange={(o) => !o && (pendingDelete = null)}>
  <AlertDialog.Content>
    <AlertDialog.Header>
      <AlertDialog.Title>Удалить файл?</AlertDialog.Title>
      <AlertDialog.Description>Файл будет удалён из хранилища. Это нельзя отменить.</AlertDialog.Description>
    </AlertDialog.Header>
    <AlertDialog.Footer>
      <AlertDialog.Cancel>Отмена</AlertDialog.Cancel>
      <AlertDialog.Action class={buttonVariants({ variant: "destructive" })} onclick={() => pendingDelete && remove(pendingDelete)}>
        Удалить
      </AlertDialog.Action>
    </AlertDialog.Footer>
  </AlertDialog.Content>
</AlertDialog.Root>
