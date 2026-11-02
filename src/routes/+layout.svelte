<script lang="ts">
  import { page } from "$app/state";

  let { children } = $props();

  // Navigation only exists in the main window, not in overlays or dialogs.
  const showNav = $derived(
    page.url.pathname.startsWith("/calendar") || page.url.pathname.startsWith("/settings"),
  );
</script>

{#if showNav}
  <nav>
    <a href="/calendar" class:active={page.url.pathname.startsWith("/calendar")}>Календарь</a>
    <a href="/settings" class:active={page.url.pathname.startsWith("/settings")}>Настройки</a>
  </nav>
{/if}

{@render children()}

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
