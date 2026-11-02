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
  toggle_hotkey: string;
  emergency_hotkey: string;
  server_url: string;
  sync_username: string;
  sync_token: string;
  reminder_times: string[];
  report_time: string;
}

export type DayStatus = "pending" | "done" | "skipped";

export interface DayTask extends Task {
  done: boolean;
}

export interface DayRecord {
  date: string;
  status: DayStatus;
  weight_kg: number | null;
  comment: string;
  tasks: DayTask[];
  updated_at: number;
  steps: number | null;
}

/** Local date as YYYY-MM-DD (matches the Rust side). */
export function dateKey(d: Date): string {
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

export const getSettings = () => invoke<Settings>("get_settings");
export const saveSettings = (settings: Settings) => invoke<void>("save_settings", { settings });
export const getToday = () => invoke<DayRecord>("get_today");
export const setTaskDone = (id: string, done: boolean) =>
  invoke<DayRecord>("set_task_done", { id, done });
export const completeDay = (weightKg: number | null, comment: string) =>
  invoke<void>("complete_day", { weightKg, comment });
export const skipDay = (weightKg: number | null, comment: string) =>
  invoke<void>("skip_day", { weightKg, comment });
export const getDays = (from: string, to: string) => invoke<DayRecord[]>("get_days", { from, to });
export const saveDayNotes = (date: string, weightKg: number | null, comment: string) =>
  invoke<DayRecord>("save_day_notes", { date, weightKg, comment });
export const setDayStatus = (date: string, status: DayStatus) =>
  invoke<DayRecord>("set_day_status", { date, status });
export const syncLogin = (serverUrl: string, username: string, password: string, register: boolean) =>
  invoke<void>("sync_login", { serverUrl, username, password, register });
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
  thumb_url: string | null;
}

export interface MediaPage {
  items: MediaItem[];
  next_before: number | null;
}

export interface MediaUpload {
  id: string;
  upload_url: string;
  thumb_upload_url: string | null;
}

export const mediaInit = (media: {
  kind: MediaKind;
  contentType: string;
  size: number;
  takenAt: number;
  thumb: boolean;
}) => invoke<MediaUpload>("media_init", { media });
export const mediaComplete = (id: string) => invoke<void>("media_complete", { id });
export const mediaList = (before: number | null) => invoke<MediaPage>("media_list", { before });
export const mediaDelete = (id: string) => invoke<void>("media_delete", { id });
