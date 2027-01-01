import { formatDays, parseDays, yearOptions } from './leave.format';

describe('định dạng số ngày nghỉ', () => {
  it('dùng dấu phẩy thập phân, bỏ phần lẻ bằng 0', () => {
    expect(formatDays(12)).toBe('12');
    expect(formatDays(2.5)).toBe('2,5');
    expect(formatDays(0)).toBe('0');
    expect(formatDays(null)).toBe('');
    expect(formatDays(undefined)).toBe('');
  });

  it('đọc được cả dấu phẩy và dấu chấm, từ chối chuỗi khác', () => {
    expect(parseDays(' 2,5 ')).toBe(2.5);
    expect(parseDays('3.5')).toBe(3.5);
    expect(parseDays('10')).toBe(10);
    expect(parseDays('')).toBeNull();
    expect(parseDays('-1')).toBeNull();
    expect(parseDays('2,55')).toBeNull();
    expect(parseDays('hai')).toBeNull();
  });

  it('chọn được từ hai năm trước đến năm sau', () => {
    expect(yearOptions(2027)).toEqual([2025, 2026, 2027, 2028]);
  });
});
