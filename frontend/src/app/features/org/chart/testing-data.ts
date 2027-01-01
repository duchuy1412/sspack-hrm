import { ChartDepartment, ChartMember } from './org-chart.models';

/** Dữ liệu hư cấu dùng chung cho spec của sơ đồ tổ chức. Không import từ file .spec khác: test trong đó sẽ bị nạp nhầm chỗ. */
export function member(
  id: number,
  fullName: string,
  extra: Partial<ChartMember> = {},
): ChartMember {
  return {
    id,
    code: `SP${String(id).padStart(4, '0')}`,
    fullName,
    positionName: 'Công nhân vận hành máy in',
    workEmail: null,
    avatarUrl: null,
    profileVisible: false,
    self: false,
    head: false,
    ...extra,
  };
}

export const CHART: ChartDepartment[] = [
  {
    id: 1,
    parentId: null,
    code: 'NM',
    name: 'Nhà máy',
    depth: 1,
    headEmployeeId: null,
    members: [member(1, 'Lương Thế Vinh')],
  },
  {
    id: 2,
    parentId: 1,
    code: 'XI',
    name: 'Xưởng In',
    depth: 2,
    headEmployeeId: null,
    members: [
      member(10, 'Trần Minh Anh'),
      member(11, 'Phạm Văn Đức', { self: true, profileVisible: true }),
    ],
  },
  {
    id: 3,
    parentId: 1,
    code: 'KHO',
    name: 'Kho vận',
    depth: 2,
    headEmployeeId: null,
    members: [member(22, 'Vũ Đình Khoa')],
  },
  {
    id: 4,
    parentId: null,
    code: 'BGD',
    name: 'Ban Giám đốc',
    depth: 1,
    headEmployeeId: null,
    members: [member(5, 'Đinh Quốc Bảo')],
  },
];
