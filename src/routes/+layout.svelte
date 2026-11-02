<script lang="ts">
  import { goto } from "$app/navigation";
  import { page } from "$app/state";
  import { onMount } from "svelte";
  import { auth, refreshAuth } from "$lib/auth.svelte";
  import { isAndroid } from "$lib/platform";

  let { children } = $props();

  // Screens of the main window. Overlays and dialogs are separate windows and
  // never require a login, so the exercises screen still works offline.
  const appRoutes = ["/calendar", "/settings", "/today", "/media"];
  const isAppRoute = $derived(appRoutes.some((p) => page.url.pathname.startsWith(p)));
  const showNav = $derived(isAppRoute && auth.loggedIn);

  onMount(refreshAuth);

  $effect(() => {
    if (isAppRoute && auth.checked && !auth.loggedIn) goto("/login", { replaceState: true });
  });
</script>

{#if showNav}
  <nav>
    {#if isAndroid}
      <a href="/today" class:active={page.url.pathname.startsWith("/today")}>Сегодня</a>
    {/if}
    <a href="/calendar" class:active={page.url.pathname.startsWith("/calendar")}>Календарь</a>
    <a href="/media" class:active={page.url.pathname.startsWith("/media")}>Галерея</a>
    <a href="/settings" class:active={page.url.pathname.startsWith("/settings")}>Настройки</a>
  </nav>
{/if}

{#if !isAppRoute || (auth.checked && auth.loggedIn)}
  {@render children()}
{/if}

<style>
  nav {
    display: flex;
    gap: 1rem;
    padding: 0.8rem 1.5rem;
    border-bottom: 1px solid #2a2e3a;
  }
  a {
    color: #9aa0b0;
    text-decoration: none;
  }
  a.active {
    color: #e8eaf0;
    font-weight: 600;
  }
  :global(html, body) {
    margin: 0;
    height: 100%;
    font-family: system-ui, "Segoe UI", sans-serif;
    background: #12141a;
    color: #e8eaf0;
  }
  :global(button) {
    font: inherit;
    cursor: pointer;
    border: 0;
    border-radius: 8px;
    padding: 0.5rem 1rem;
    background: #3b82f6;
    color: white;
  }
  :global(button.secondary) {
    background: #2a2e3a;
  }
  :global(button:disabled) {
    opacity: 0.4;
    cursor: not-allowed;
  }
  :global(input, select) {
    font: inherit;
    padding: 0.4rem 0.6rem;
    border-radius: 6px;
    border: 1px solid #3a3f4e;
    background: #1b1e27;
    color: inherit;
  }
</style>
