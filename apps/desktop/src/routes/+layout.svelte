<script lang="ts">
  import "../app.css";
  import { goto } from "$app/navigation";
  import { page } from "$app/state";
  import { onMount } from "svelte";
  import { CalendarDays, Dumbbell, Images, Settings } from "@lucide/svelte";
  import { Button } from "$lib/components/ui/button";
  import { auth, refreshAuth } from "$lib/auth.svelte";
  import { exit, onBackButtonPress } from "@tauri-apps/api/app";
  import { handleBack } from "$lib/back.svelte";
  import { isAndroid } from "$lib/platform";

  let { children } = $props();

  // Screens of the main window. Overlays and dialogs are separate windows and
  // never require a login, so the exercises screen still works offline.
  const appRoutes = ["/calendar", "/settings", "/today", "/media"];
  const isAppRoute = $derived(appRoutes.some((p) => page.url.pathname.startsWith(p)));
  const showNav = $derived(isAppRoute && auth.loggedIn);

  const links = $derived([
    ...(isAndroid ? [{ href: "/today", label: "Сегодня", icon: Dumbbell }] : []),
    { href: "/calendar", label: "Календарь", icon: CalendarDays },
    { href: "/media", label: "Галерея", icon: Images },
    { href: "/settings", label: "Настройки", icon: Settings },
  ]);

  // The on-screen keyboard shrinks the window (MainActivity pads the content by the
  // keyboard), and the bottom bar would ride up on top of it, so it is hidden then.
  // Focus is not a reliable signal: "back" closes the keyboard but leaves the focus.
  let nativeKeyboard = $state<boolean | null>(null);
  let measured = $state(false);
  // The Android shell reports the real keyboard state; the window size is the fallback.
  const typing = $derived(nativeKeyboard ?? measured);
  let fullHeight = 0;
  let fullWidth = 0;
  function measureKeyboard() {
    const { innerHeight: h, innerWidth: w } = window;
    // A new orientation (width change) starts a new baseline.
    if (w !== fullWidth) {
      fullWidth = w;
      fullHeight = h;
    }
    fullHeight = Math.max(fullHeight, h);
    measured = fullHeight - h > 150;
  }

  onMount(() => {
    refreshAuth();
    // Having a listener switches off Tauri's default "go back in history".
    const backListener = isAndroid
      ? onBackButtonPress(() => {
          if (!handleBack()) exit(0);
        })
      : null;
    measureKeyboard();
    const onKeyboard = () => {
      const kb = (window as unknown as { __kb?: boolean }).__kb;
      if (typeof kb === "boolean") nativeKeyboard = kb;
    };
    onKeyboard();
    window.addEventListener("resize", measureKeyboard);
    window.addEventListener("kbchange", onKeyboard);
    return () => {
      window.removeEventListener("resize", measureKeyboard);
      window.removeEventListener("kbchange", onKeyboard);
      backListener?.then((l) => l.unregister());
    };
  });

  $effect(() => {
    if (isAppRoute && auth.checked && !auth.loggedIn) goto("/login", { replaceState: true });
  });
</script>

{#if showNav && isAndroid && !typing}
  <!-- Phone: bottom bar like in most mobile apps. The page is padded below. -->
  <nav class="bg-background/95 fixed inset-x-0 bottom-0 z-40 flex border-t backdrop-blur">
    {#each links as { href, label, icon: Icon } (href)}
      {@const active = page.url.pathname.startsWith(href)}
      <a
        {href}
        class="flex flex-1 flex-col items-center gap-0.5 pt-2 pb-1.5 text-[11px] {active
          ? 'text-foreground font-medium'
          : 'text-muted-foreground'}"
        aria-current={active ? "page" : undefined}
      >
        <span class="rounded-full px-4 py-1 transition-colors {active ? 'bg-secondary' : ''}">
          <Icon size={22} strokeWidth={active ? 2.4 : 1.8} />
        </span>
        {label}
      </a>
    {/each}
  </nav>
{:else if showNav && !isAndroid}
  <nav class="flex flex-wrap gap-1 border-b px-4 py-2">
    {#each links as { href, label, icon: Icon } (href)}
      {@const active = page.url.pathname.startsWith(href)}
      <Button {href} variant={active ? "secondary" : "ghost"} size="lg" class={active ? "" : "text-muted-foreground"}>
        <Icon /> {label}
      </Button>
    {/each}
  </nav>
{/if}

{#if !isAppRoute || (auth.checked && auth.loggedIn)}
  <div class={showNav && isAndroid && !typing ? "pb-16" : ""}>
    {@render children()}
  </div>
{/if}
