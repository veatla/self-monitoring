import { getSettings } from "$lib/api";

/** Whether the user is logged in to the sync server; `checked` is false until first read. */
export const auth = $state({ checked: false, loggedIn: false });

export async function refreshAuth() {
  const settings = await getSettings();
  auth.loggedIn = !!settings.sync_token;
  auth.checked = true;
}
