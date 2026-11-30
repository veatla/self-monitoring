import { invoke } from "@tauri-apps/api/core";

export type GameKind = "focus" | "casual";

export interface Task {
  id: string;
  title: string;
  count: number;
}

export interface Game {
  exe: string;
  kind: GameKind;
  pause_key: string;
}

export interface Settings {
  tasks: Task[];
  games: Game[];
  ignored_exes: string[];
  fullscreen_exclusions: string[];
  excluded_users: string[];
  eyes_break_enabled: boolean;
  break_interval_min: number;
  break_duration_sec: number;
  game_grace_min: number;
  toggle_hotkey: string;
  emergency_hotkey: string;
  server_url: string;
  sync_username: string;
  sync_token: string;
  exercise_time: string;
  reminder_times: string[];
  report_time: string;
  reminder_sound: "notification" | "ringtone" | "alarm" | "silent";
  steps_goal: number;
}

export type DayStatus = "pending" | "done" | "skipped";

export interface DayTask extends Task {
  done: boolean;
  /** Added for this day only. */
  extra?: boolean;
}

export interface DayRecord {
  date: string;
  status: DayStatus;
  weight_kg: number | null;
  comment: string;
  tasks: DayTask[];
  updated_at: number;
  steps: number | null;
  health: Health | null;
}

export interface Workout {
  /** Health Connect name such as "running", "walking". */
  type: string;
  title: string;
  /** Epoch milliseconds. */
  start: number;
  end: number;
}

/** Health Connect metrics for one day; every field is optional. */
export interface Health {
  hr_avg?: number;
  hr_min?: number;
  hr_max?: number;
  spo2_avg?: number;
  bp_sys_avg?: number;
  bp_dia_avg?: number;
  weight_kg?: number;
  sleep_min?: number;
  sleep_deep_min?: number;
  sleep_rem_min?: number;
  sleep_light_min?: number;
  sleep_awake_min?: number;
  /** Wake-up time, HH:MM. */
  sleep_end?: string;
  calories_total?: number;
  calories_active?: number;
  active_min?: number;
  workouts?: Workout[];
}

/** Local date as YYYY-MM-DD (matches the Rust side). */
export function dateKey(d: Date): string {
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

export const getSettings = () => invoke<Settings>("get_settings");
export const saveSettings = (settings: Settings) => invoke<void>("save_settings", { settings });
export type ReminderKind = "exercises" | "rest";

/** `minutes` = remind in N minutes; `null` = remind after the running game is closed. */
export const snoozeReminder = (kind: ReminderKind, minutes: number | null) =>
  invoke<void>("snooze_reminder", { kind, minutes });
export const getGameRunning = () => invoke<boolean>("get_game_running");
export const previewRestScreen =() => invoke<void>("preview_rest");
export const stepsStatus = () => invoke<string | null>("steps_status");
export const healthStatus = () => invoke<string | null>("health_status");
export const getToday =() => invoke<DayRecord>("get_today");
export const setTaskDone = (id: string, done: boolean) =>
  invoke<DayRecord>("set_task_done", { id, done });
export const addExtraTask = (title: string, count: number) =>
  invoke<DayRecord>("add_extra_task", { title, count });
export const removeExtraTask = (id: string) => invoke<DayRecord>("remove_extra_task", { id });
export const completeDay = (weightKg: number | null, comment: string) =>
  invoke<void>("complete_day", { weightKg, comment });
export const skipDay = (weightKg: number | null, comment: string) =>
  invoke<void>("skip_day", { weightKg, comment });
export const getDays = (from: string, to: string) => invoke<DayRecord[]>("get_days", { from, to });
export const saveDayNotes = (date: string, weightKg: number | null, comment: string) =>
  invoke<DayRecord>("save_day_notes", { date, weightKg, comment });
export const setDayStatus = (date: string, status: DayStatus) =>
  invoke<DayRecord>("set_day_status", { date, status });
export const syncLogin = (username: string, password: string, register: boolean) =>
  invoke<void>("sync_login", { username, password, register });
export const syncNow = () => invoke<void>("sync_now");
export const syncLogout = () => invoke<void>("sync_logout");
export const finishRest = () => invoke<void>("finish_rest");
export const emergencyClose = () => invoke<void>("emergency_close");
export const addGame = (exe: string, kind: GameKind, pauseKey: string) =>
  invoke<void>("add_game", { exe, kind, pauseKey });
export const ignoreExe = (exe: string) => invoke<void>("ignore_exe", { exe });

export type MediaKind = "photo" | "video";

export interface MediaItem {
  id: string;
  kind: MediaKind;
  content_type: string;
  size: number;
  /** Capture time, ms since epoch. */
  taken_at: number;
  /** Presigned URL of the original, valid for about an hour. */
  url: string;
  /** Small preview. The URL never changes, so the web view caches it. */
  thumb_url: string;
}

/** Position in the list, passed back to get the next page. */
export interface MediaCursor {
  taken_at: number;
  n: number;
}

export interface MediaPage {
  items: MediaItem[];
  next_before: MediaCursor | null;
}

export interface MediaAlbum {
  /** Local day, YYYY-MM-DD. */
  day: string;
  count: number;
  cover_thumb_url: string;
}

export interface MediaAlbums {
  albums: MediaAlbum[];
  next_before: string | null;
}

export interface MediaUpload {
  id: string;
  upload_url: string;
  thumb_upload_url: string | null;
}

/** Minutes east of UTC, so the server knows where the user's day starts. */
const tzOffsetMin = () => -new Date().getTimezoneOffset();

export const mediaInit = (media: {
  kind: MediaKind;
  contentType: string;
  size: number;
  takenAt: number;
  thumb: boolean;
}) => invoke<MediaUpload>("media_init", { media });
export const mediaComplete = (id: string) => invoke<void>("media_complete", { id });
export const mediaList = (before: MediaCursor | null, day: string | null = null) =>
  invoke<MediaPage>("media_list", { before, day, tzOffsetMin: tzOffsetMin() });
export const mediaAlbums = (before: string | null) =>
  invoke<MediaAlbums>("media_albums", { before, tzOffsetMin: tzOffsetMin() });
export const mediaDelete = (id: string) => invoke<void>("media_delete", { id });
