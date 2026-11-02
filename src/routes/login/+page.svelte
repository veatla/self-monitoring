<script lang="ts">
  import { goto } from "$app/navigation";
  import { onMount } from "svelte";
  import { getSettings, syncLogin } from "$lib/api";
  import { auth, refreshAuth } from "$lib/auth.svelte";
  import { DEFAULT_SERVER_URL } from "$lib/config";
  import { isAndroid } from "$lib/platform";
  import { Button } from "$lib/components/ui/button";
  import * as Card from "$lib/components/ui/card";
  import { Input } from "$lib/components/ui/input";
  import { Label } from "$lib/components/ui/label";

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

<main class="mx-auto flex max-w-sm flex-col gap-4 px-4 py-8">
  <Card.Root>
    <Card.Header>
      <Card.Title class="text-base">Вход</Card.Title>
    </Card.Header>
    <Card.Content>
      <form
        class="flex flex-col gap-3"
        onsubmit={(e) => {
          e.preventDefault();
          submit(false);
        }}
      >
        <div class="flex flex-col gap-1.5">
          <Label for="username">Логин</Label>
          <Input id="username" bind:value={username} autocomplete="username" />
        </div>
        <div class="flex flex-col gap-1.5">
          <Label for="password">Пароль (от 8 символов)</Label>
          <Input id="password" type="password" bind:value={password} autocomplete="current-password" />
        </div>
        {#if error}<p class="text-destructive text-xs">{error}</p>{/if}
        <div class="flex flex-wrap gap-2">
          <Button type="submit" size="lg" disabled={busy}>Войти</Button>
          <Button type="button" variant="secondary" size="lg" disabled={busy} onclick={() => submit(true)}>
            Зарегистрироваться
          </Button>
        </div>
      </form>
    </Card.Content>
  </Card.Root>
  {#if !auth.loggedIn}
    <p class="text-muted-foreground text-xs">
      Упражнения и напоминания работают и без входа, вход нужен для приложения и синхронизации.
    </p>
  {/if}
</main>
