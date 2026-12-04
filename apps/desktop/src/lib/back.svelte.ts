// Android back button. Tauri's own back handler walks the web view history unless
// the page listens to `onBackButtonPress` (see +layout.svelte). With the listener,
// the button closes the topmost thing registered here (a dialog, the photo/video
// viewer) and otherwise exits the app.

const stack: (() => void)[] = [];

/** Closes the topmost registered layer. Returns false when there is none. */
export function handleBack(): boolean {
  const top = stack[stack.length - 1];
  if (!top) return false;
  top();
  return true;
}

/** While `active()` is true, the back button calls `close` instead of exiting. Call during component init. */
export function useBack(active: () => boolean, close: () => void) {
  $effect(() => {
    if (!active()) return;
    stack.push(close);
    return () => {
      const i = stack.lastIndexOf(close);
      if (i >= 0) stack.splice(i, 1);
    };
  });
}
