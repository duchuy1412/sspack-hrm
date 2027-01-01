import { todayIso } from '../../shared/format/date';

/** Số ngày nghỉ với dấu phẩy thập phân: 12 → `12`, 2.5 → `2,5`; null/undefined → chuỗi rỗng. */
export function formatDays(value: number | null | undefined): string {
  return value === null || value === undefined ? '' : String(value).replace('.', ',');
}

/** Đọc số ngày gõ tay, nhận cả `2,5` và `2.5`; null nếu không phải số không âm có tối đa một chữ số lẻ. */
export function parseDays(input: string): number | null {
  const cleaned = input.trim().replace(',', '.');
  return /^\d+(\.\d)?$/.test(cleaned) ? Number(cleaned) : null;
}

/** Năm hiện tại theo giờ Việt Nam. */
export function currentYear(): number {
  return Number(todayIso().slice(0, 4));
}

/** Các năm chọn được: hai năm trước đến năm sau. */
export function yearOptions(current: number): number[] {
  return [current - 2, current - 1, current, current + 1];
}
