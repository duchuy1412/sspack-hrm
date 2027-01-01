/** Hàm thuần cho biểu đồ và định dạng số của dashboard. */

/**
 * Vạch trục tung từ 0, bước 1, 2 hoặc 5 × 10ⁿ và không nhỏ hơn 1 (số người không lẻ), vạch cuối không thấp hơn
 * `max`.
 */
export function axisTicks(max: number): number[] {
  const rough = Math.max(max / 4, 1);
  const power = 10 ** Math.floor(Math.log10(rough));
  const step = [1, 2, 5, 10].map((m) => m * power).find((s) => s >= rough)!;
  const count = Math.max(Math.ceil(max / step), 1);
  return Array.from({ length: count + 1 }, (_, i) => i * step);
}

/** 3.8 → `3,8%`. */
export function formatPercent(value: number): string {
  return `${value.toFixed(1).replace('.', ',')}%`;
}

/** `2026-11` → `11/2026`. */
export function formatMonth(month: string): string {
  const [year, m] = month.split('-');
  return `${m}/${year}`;
}
