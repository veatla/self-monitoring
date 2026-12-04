<script lang="ts">
  import type { Health } from "$lib/api";

  let { health, note = null }: { health: Health | null | undefined; note?: string | null } = $props();

  const WORKOUT_LABEL: Record<string, string> = {
    walking: "Ходьба",
    running: "Бег",
    running_treadmill: "Бег на дорожке",
    biking: "Велосипед",
    biking_stationary: "Велотренажёр",
    hiking: "Поход",
    swimming_pool: "Плавание в бассейне",
    swimming_open_water: "Плавание на открытой воде",
    yoga: "Йога",
    strength_training: "Силовая тренировка",
    high_intensity_interval_training: "Интервальная тренировка",
    elliptical: "Эллипс",
    rowing_machine: "Гребной тренажёр",
    stair_climbing: "Подъём по лестнице",
    pilates: "Пилатес",
    dancing: "Танцы",
  };

  const num = (v: number | undefined, digits = 0) => (v == null ? null : v.toFixed(digits));
  const hm = (min: number) => `${Math.floor(min / 60)} ч ${String(Math.round(min % 60)).padStart(2, "0")} мин`;
  const time = (ms: number) =>
    new Date(ms).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" });

  // Only metrics that arrived are shown, so a missing sensor does not leave empty rows.
  const rows = $derived.by(() => {
    const h = health;
    if (!h) return [];
    const out: [string, string][] = [];
    if (h.hr_avg != null) out.push(["Пульс, средний", `${num(h.hr_avg)} уд/мин (${h.hr_min}–${h.hr_max})`]);
    if (h.spo2_avg != null) out.push(["Кислород в крови, средний", `${num(h.spo2_avg, 1)} %`]);
    if (h.bp_sys_avg != null && h.bp_dia_avg != null)
      out.push(["Давление, среднее", `${num(h.bp_sys_avg)}/${num(h.bp_dia_avg)} мм рт. ст.`]);
    if (h.weight_kg != null) out.push(["Вес (устройство)", `${num(h.weight_kg, 1)} кг`]);
    if (h.sleep_min != null) {
      const parts = [
        h.sleep_deep_min != null ? `глубокий ${hm(h.sleep_deep_min)}` : "",
        h.sleep_rem_min != null ? `REM ${hm(h.sleep_rem_min)}` : "",
      ].filter(Boolean);
      out.push(["Сон", `${hm(h.sleep_min)}${h.sleep_end ? `, проснулись в ${h.sleep_end}` : ""}${parts.length ? ` (${parts.join(", ")})` : ""}`]);
    }
    if (h.calories_active != null) out.push(["Активные калории", `${h.calories_active} ккал`]);
    if (h.calories_total != null) out.push(["Калории всего", `${h.calories_total} ккал`]);
    if (h.active_min != null) out.push(["Время активности", hm(h.active_min)]);
    return out;
  });
</script>

<div class="flex flex-col gap-1.5">
  <span class="text-sm">Здоровье</span>
  {#if rows.length || health?.workouts?.length}
    <dl class="text-muted-foreground grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-xs">
      {#each rows as [label, value] (label)}
        <dt>{label}</dt>
        <dd class="text-foreground text-right">{value}</dd>
      {/each}
    </dl>
    {#if health?.workouts?.length}
      <ul class="text-muted-foreground text-xs">
        {#each health.workouts as w (w.start)}
          <li>
            {w.title || WORKOUT_LABEL[w.type] || "Тренировка"}: {time(w.start)}–{time(w.end)},
            {Math.round((w.end - w.start) / 60000)} мин
          </li>
        {/each}
      </ul>
    {/if}
  {:else}
    <p class="text-muted-foreground text-xs">нет данных</p>
  {/if}
  {#if note}
    <p class="text-muted-foreground text-xs">{note}</p>
  {/if}
</div>
