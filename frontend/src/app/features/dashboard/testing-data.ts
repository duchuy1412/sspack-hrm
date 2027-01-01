import { TrendMonth, WorkforceStructure, WorkforceTrend } from './dashboard.api';

/** Dữ liệu hư cấu: 12 tháng từ 12/2025 đến 11/2026. */
export function trend(extra: Partial<WorkforceTrend> = {}): WorkforceTrend {
  const rows: [number, number, number, number | null][] = [
    [20, 0, 1, 4.9],
    [20, 0, 0, 0],
    [20, 0, 0, 0],
    [21, 1, 0, 0],
    [21, 0, 0, 0],
    [20, 0, 1, 4.9],
    [20, 0, 0, 0],
    [20, 0, 0, 0],
    [20, 0, 0, 0],
    [20, 0, 0, 0],
    [24, 4, 0, 0],
    [25, 2, 1, 4.1],
  ];
  const months: TrendMonth[] = rows.map(([headcount, hires, leavers, turnoverRate], i) => {
    const month = i === 0 ? '2025-12' : `2026-${String(i).padStart(2, '0')}`;
    return { month, asOf: `${month}-09`, headcount, hires, leavers, turnoverRate };
  });
  return { months, unresolvedLeavers: 0, ...extra };
}

export function structure(extra: Partial<WorkforceStructure> = {}): WorkforceStructure {
  return {
    asOf: '2026-11-09',
    total: 25,
    byDepartment: [
      { departmentId: 3, name: 'Xưởng In', employees: 12 },
      { departmentId: 4, name: 'Phòng Kiểm soát chất lượng', employees: 8 },
      { departmentId: 5, name: 'Phòng Nhân sự', employees: 5 },
    ],
    byGender: [
      { key: 'MALE', employees: 14 },
      { key: 'FEMALE', employees: 10 },
      { key: 'OTHER', employees: 0 },
      { key: 'UNKNOWN', employees: 1 },
    ],
    byAge: [
      { key: 'UNDER_25', employees: 2 },
      { key: 'FROM_25_TO_34', employees: 11 },
      { key: 'FROM_35_TO_44', employees: 8 },
      { key: 'FROM_45_TO_54', employees: 3 },
      { key: 'FROM_55', employees: 0 },
      { key: 'UNKNOWN', employees: 1 },
    ],
    byTenure: [
      { key: 'UNDER_1_YEAR', employees: 6 },
      { key: 'FROM_1_TO_3_YEARS', employees: 5 },
      { key: 'FROM_3_TO_5_YEARS', employees: 5 },
      { key: 'FROM_5_TO_10_YEARS', employees: 5 },
      { key: 'FROM_10_YEARS', employees: 4 },
    ],
    byContractType: [
      { key: 'PROBATION', employees: 5 },
      { key: 'FIXED_TERM', employees: 8 },
      { key: 'INDEFINITE', employees: 10 },
      { key: 'UNKNOWN', employees: 2 },
    ],
    ...extra,
  };
}
