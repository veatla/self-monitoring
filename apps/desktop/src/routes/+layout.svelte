<script lang="ts">
  import "../app.css";
  import { goto } from "$app/navigation";
  import { page } from "$app/state";
  import { onMount } from "svelte";
  import { CalendarDays, Images, Settings } from "@lucide/svelte";
  import { Button } from "$lib/components/ui/button";
  import { auth, refreshAuth } from "$lib/auth.svelte";

  let { children } = $props();

  // Screens of the main window. Overlays and dialogs are separate windows and
  // never require a login, so the exercises screen still works offline.
  const appRoutes = ["/calendar", "/settings", "/media"];
  const isAppRoute = $derived(appRoutes.some((p) => page.url.pathname.startsWith(p)));
  const showNav = $derived(isAppRoute && auth.loggedIn);

  const links = [
    { href: "/calendar", label: "Календарь", icon: CalendarDays },
    { href: "/media", label: "Галерея", icon: Images },
    { href: "/settings", label: "Настройки", icon: Settings },
  ];

  onMount(refreshAuth);

  $effect(() => {
    if (isAppRoute && auth.checked && !auth.loggedIn) goto("/login", { replaceState: true });
  });
</script>

{#if showNav}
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
  {@render children()}
{/if}
