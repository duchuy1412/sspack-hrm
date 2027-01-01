import { axisTicks, formatMonth, formatPercent } from './chart-math';

describe('chart-math (DSH-01)', () => {
  it('vạch trục bắt đầu từ 0, bước tròn, phủ hết giá trị lớn nhất', () => {
    expect(axisTicks(0)).toEqual([0, 1]);
    expect(axisTicks(0.3)).toEqual([0, 1]);
    expect(axisTicks(3.8)).toEqual([0, 1, 2, 3, 4]);
    expect(axisTicks(25)).toEqual([0, 10, 20, 30]);
    expect(axisTicks(40)).toEqual([0, 10, 20, 30, 40]);
    expect(axisTicks(1234)).toEqual([0, 500, 1000, 1500]);
  });

  it('định dạng phần trăm với dấu phẩy và tháng MM/yyyy', () => {
    expect(formatPercent(3.8)).toBe('3,8%');
    expect(formatPercent(0)).toBe('0,0%');
    expect(formatMonth('2026-11')).toBe('11/2026');
  });
});
