import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

/** Số tháng của biểu đồ xu hướng (SRS DSH-01). */
export const TREND_MONTHS = 12;

/** Khớp `dashboard.api.WorkforceDashboardController.TrendMonthResponse`. */
export interface TrendMonth {
  /** `yyyy-MM` */
  month: string;
  /** Ngày chốt số: cuối tháng, tháng hiện tại là hôm nay. */
  asOf: string;
  headcount: number;
  hires: number;
  leavers: number;
  /** Đơn vị %; null khi không có nhân viên đầu kỳ lẫn cuối kỳ. */
  turnoverRate: number | null;
}

export interface WorkforceTrend {
  months: TrendMonth[];
  /** Hồ sơ đã nghỉ nhưng ngày nghỉ thiếu hoặc không hợp lệ, không có trong số liệu. */
  unresolvedLeavers: number;
}

export interface DepartmentCount {
  departmentId: number;
  name: string;
  employees: number;
}

/** `key` là mã nhóm, tra chuỗi ở i18n `dashboard.groups`; `UNKNOWN` là chưa có thông tin. */
export interface GroupCount {
  key: string;
  employees: number;
}

/** Nhân viên hiện tại; mỗi cơ cấu cộng lại bằng `total`. */
export interface WorkforceStructure {
  asOf: string;
  total: number;
  byDepartment: DepartmentCount[];
  byGender: GroupCount[];
  byAge: GroupCount[];
  byTenure: GroupCount[];
  byContractType: GroupCount[];
}

/** Gọi API dashboard nhân sự (DSH-01, DSH-02). */
@Injectable({ providedIn: 'root' })
export class DashboardApi {
  private readonly http = inject(HttpClient);

  trend(months = TREND_MONTHS): Observable<WorkforceTrend> {
    return this.http.get<WorkforceTrend>('/api/v1/dashboard/workforce-trend', {
      params: { months },
    });
  }

  structure(): Observable<WorkforceStructure> {
    return this.http.get<WorkforceStructure>('/api/v1/dashboard/workforce-structure');
  }
}
