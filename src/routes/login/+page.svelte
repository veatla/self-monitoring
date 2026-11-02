<script lang="ts">
  import { goto } from "$app/navigation";
  import { onMount } from "svelte";
  import { getSettings, syncLogin } from "$lib/api";
  import { auth, refreshAuth } from "$lib/auth.svelte";
  import { DEFAULT_SERVER_URL } from "$lib/config";
  import { isAndroid } from "$lib/platform";

  let username = $state("");
  let password = $state("");
  let error = $state("");
  let busy = $state(false);

  onMount(async () => {
    username = (await getSettings()).sync_username;
  });

  async function submit(register: boolean) {
    error = "";
    busy = true;
    try {
      await syncLogin(DEFAULT_SERVER_URL, username, password, register);
      password = "";
      await refreshAuth();
      await goto(isAndroid ? "/today" : "/calendar", { replaceState: true });
    } catch (e) {
      error = String(e);
    }
    busy = false;
  }
</script>

<main>
  <h1>Вход</h1>
  <form onsubmit={(e) => { e.preventDefault(); submit(false); }}>
    <label>Логин <input bind:value={username} autocomplete="username" /></label>
    <label>
      Пароль (от 8 символов)
      <input type="password" bind:value={password} autocomplete="current-password" />
    </label>
    {#if error}<p class="error">{error}</p>{/if}
    <div class="row">
      <button type="submit" disabled={busy}>Войти</button>
      <button type="button" class="secondary" disabled={busy} onclick={() => submit(true)}>
        Зарегистрироваться
      </button>
    </div>
  </form>
  {#if !auth.loggedIn}
    <p class="hint">Упражнения и напоминания работают и без входа, вход нужен для приложения и синхронизации.</p>
  {/if}
</main>

<style>
  main {
    max-width: 380px;
    margin: 0 auto;
    padding: 2rem 16px;
    display: flex;
    flex-direction: column;
    gap: 1rem;
  }
  h1 {
    margin: 0;
  }
  form {
    display: flex;
    flex-direction: column;
    gap: 0.8rem;
  }
  label {
    display: flex;
    flex-direction: column;
    gap: 0.3rem;
  }
  .row {
    display: flex;
    gap: 0.5rem;
    flex-wrap: wrap;
  }
  .error {
    color: #f87171;
    margin: 0;
  }
  .hint {
    opacity: 0.55;
    font-size: 0.9rem;
    margin: 0;
  }
</style>
