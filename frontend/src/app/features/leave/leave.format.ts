import { Pipe, PipeTransform, inject } from '@angular/core';
import { TranslocoService } from '@jsverse/transloco';

import { formatDate, todayIso } from '../../shared/format/date';
import { DayPart, LeavePeriod } from './leave.api';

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

/**
 * Khoảng nghỉ: `14/03/2026`, `14/03/2026 (Buổi sáng)`, `14/03/2026 (Buổi chiều) – 17/03/2026`.
 * @param partName tên buổi đã dịch
 */
export function formatPeriod(period: LeavePeriod, partName: (part: DayPart) => string): string {
  const point = (date: string, part: DayPart) =>
    part === 'FULL' ? formatDate(date) : `${formatDate(date)} (${partName(part)})`;
  const start = point(period.startDate, period.startHalf);
  return period.startDate === period.endDate
    ? start
    : `${start} – ${point(period.endDate, period.endHalf)}`;
}

/** {@link formatPeriod} với tên buổi lấy từ file i18n. */
@Pipe({ name: 'leavePeriod' })
export class LeavePeriodPipe implements PipeTransform {
  private readonly transloco = inject(TranslocoService);

  transform(period: LeavePeriod): string {
    return formatPeriod(period, (part) =>
      this.transloco.translate(`leave.requests.dayPart.${part}`),
    );
  }
}
