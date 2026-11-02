<script lang="ts">
  interface Point {
    label: string;
    value: number;
  }
  let {
    points,
    kind,
    unit = "",
    title,
  }: { points: Point[]; kind: "line" | "bar"; unit?: string; title: string } = $props();

  const W = 640;
  const H = 180;
  const PAD = { l: 44, r: 12, t: 12, b: 24 };

  const range = $derived.by(() => {
    const vals = points.map((p) => p.value);
    if (!vals.length) return { min: 0, max: 1 };
    let min = kind === "bar" ? 0 : Math.min(...vals);
    let max = Math.max(...vals);
    if (min === max) {
      min -= 1;
      max += 1;
    }
    const pad = kind === "bar" ? 0 : (max - min) * 0.1;
    return { min: kind === "bar" ? 0 : min - pad, max: max + pad };
  });

  const x = (i: number) =>
    PAD.l + (points.length <= 1 ? (W - PAD.l - PAD.r) / 2 : (i * (W - PAD.l - PAD.r)) / (points.length - 1));
  const y = (v: number) => PAD.t + ((range.max - v) / (range.max - range.min)) * (H - PAD.t - PAD.b);
  const path = $derived(points.map((p, i) => `${i ? "L" : "M"}${x(i)},${y(p.value)}`).join(" "));
  const barW = $derived(Math.max(2, ((W - PAD.l - PAD.r) / Math.max(points.length, 1)) * 0.7));
  const fmt = (v: number) => (Number.isInteger(v) ? String(v) : v.toFixed(1));
</script>

<figure>
  <figcaption>{title}</figcaption>
  {#if points.length === 0}
    <p class="empty">Нет данных</p>
  {:else}
    <svg viewBox="0 0 {W} {H}" role="img" aria-label={title}>
      <line x1={PAD.l} x2={W - PAD.r} y1={y(range.min)} y2={y(range.min)} class="axis" />
      <text x={PAD.l - 6} y={y(range.max) + 4} class="tick" text-anchor="end">{fmt(range.max)}</text>
      <text x={PAD.l - 6} y={y(range.min)} class="tick" text-anchor="end">{fmt(range.min)}</text>
      {#if kind === "line"}
        <path d={path} class="line" />
        {#each points as p, i (p.label)}
          <circle cx={x(i)} cy={y(p.value)} r="3" class="dot"><title>{p.label}: {fmt(p.value)} {unit}</title></circle>
        {/each}
      {:else}
        {#each points as p, i (p.label)}
          <rect x={x(i) - barW / 2} y={y(p.value)} width={barW} height={y(range.min) - y(p.value)} class="bar">
            <title>{p.label}: {fmt(p.value)} {unit}</title>
          </rect>
        {/each}
      {/if}
      <text x={PAD.l} y={H - 6} class="tick">{points[0].label.slice(5)}</text>
      <text x={W - PAD.r} y={H - 6} class="tick" text-anchor="end">{points[points.length - 1].label.slice(5)}</text>
    </svg>
  {/if}
</figure>

<style>
  figure {
    margin: 0;
  }
  figcaption {
    font-size: 0.95rem;
    margin-bottom: 0.3rem;
    color: var(--muted-foreground);
  }
  svg {
    width: 100%;
    height: auto;
  }
  .axis {
    stroke: var(--border);
  }
  .tick {
    fill: var(--muted-foreground);
    font-size: 11px;
  }
  .line {
    fill: none;
    stroke: var(--chart-2);
    stroke-width: 2;
  }
  .dot {
    fill: var(--chart-2);
  }
  .bar {
    fill: var(--chart-2);
  }
  .empty {
    color: var(--muted-foreground);
    margin: 0;
  }
</style>
