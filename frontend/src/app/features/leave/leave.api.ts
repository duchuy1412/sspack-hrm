import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { Page } from '../employees/employees.api';

/** Loại nghỉ (LEV-01), khớp `leave.api.LeaveDtos.LeaveTypeResponse`. */
export interface LeaveType {
  id: number;
  code: string;
  name: string;
  deductBalance: boolean;
  paid: boolean;
  /** null: không giới hạn. */
  maxDaysPerRequest: number | null;
  active: boolean;
  version: number;
}

export interface LeaveTypeInput {
  name: string;
  deductBalance: boolean;
  paid: boolean;
  maxDaysPerRequest: number | null;
}

/** Ngày lễ (LEV-06); `date` dạng `yyyy-MM-dd`. */
export interface Holiday {
  id: number;
  date: string;
  name: string;
  /** Cùng ngày dương lịch mỗi năm nên sao chép được sang năm sau. */
  fixedSolar: boolean;
  version: number;
}

export interface HolidayInput {
  date: string;
  name: string;
  fixedSolar: boolean;
}

export interface CopyHolidaysResult {
  copied: Holiday[];
  existing: number;
  manual: string[];
}

export interface LeaveBalance {
  year: number;
  /** false: số tạm tính theo chính sách, quỹ chưa được tạo. */
  opened: boolean;
  entitledDays: number;
  carriedDays: number;
  carriedRemainingDays: number;
  carryExpireOn: string | null;
  carriedOutDays: number;
  usedDays: number;
  pendingDays: number;
  availableDays: number;
  availableAt: string;
}

export interface EmployeeLeaveBalance {
  employeeId: number;
  employeeCode: string;
  fullName: string;
  departmentName: string | null;
  balance: LeaveBalance;
}

export interface CloseYearResult {
  year: number;
  employees: number;
  opened: number;
  carriedEmployees: number;
  carriedDays: number;
  withoutPrevious: number;
}

export type DayPart = 'FULL' | 'MORNING' | 'AFTERNOON';
export type LeaveRequestStatus =
  'DRAFT' | 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED' | 'CANCEL_PENDING';

/** Khoảng nghỉ; một ngày thì hai buổi giống nhau. */
export interface LeavePeriod {
  startDate: string;
  startHalf: DayPart;
  endDate: string;
  endHalf: DayPart;
}

export interface LeaveRequestQuery extends LeavePeriod {
  leaveTypeId: number;
}

export interface LeavePreview {
  /** 0: cả khoảng là cuối tuần hoặc ngày lễ, không gửi được. */
  totalDays: number;
  excludedDays: { date: string; reason: 'WEEKEND' | 'HOLIDAY' }[];
  deductBalance: boolean;
  /** Lớn hơn 0: vượt quỹ phép, không gửi được. */
  shortageDays: number;
}

/** Đơn nghỉ (LEV-02), khớp `leave.api.LeaveRequestDtos.LeaveRequestResponse`. */
export interface LeaveRequest extends LeavePeriod {
  id: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  departmentName: string | null;
  leaveTypeId: number;
  leaveTypeName: string;
  deductBalance: boolean;
  totalDays: number;
  reason: string | null;
  status: LeaveRequestStatus;
  createdAt: string;
}

export interface LeaveApprovalStep {
  step: number;
  /** Rỗng khi cấp chưa tới lượt. */
  approverNames: string[];
  decision: 'APPROVE' | 'REJECT' | null;
  decidedByName: string | null;
  comment: string | null;
  decidedAt: string | null;
}

export interface LeaveRequestDetail {
  request: LeaveRequest;
  steps: LeaveApprovalStep[];
}

const TYPES = '/api/v1/leave-types';
const HOLIDAYS = '/api/v1/holidays';
const BALANCES = '/api/v1/leave-balances';
const REQUESTS = '/api/v1/leave-requests';

/** Gọi API cấu hình nghỉ phép, quỹ phép và đơn nghỉ của tôi. */
@Injectable({ providedIn: 'root' })
export class LeaveApi {
  private readonly http = inject(HttpClient);

  listTypes(includeInactive: boolean): Observable<LeaveType[]> {
    return this.http.get<LeaveType[]>(TYPES, { params: { includeInactive } });
  }

  createType(code: string, input: LeaveTypeInput): Observable<LeaveType> {
    return this.http.post<LeaveType>(TYPES, { code, ...input });
  }

  updateType(id: number, input: LeaveTypeInput, version: number): Observable<LeaveType> {
    return this.http.put<LeaveType>(`${TYPES}/${id}`, { ...input, version });
  }

  setTypeActive(id: number, active: boolean, version: number): Observable<LeaveType> {
    return this.http.put<LeaveType>(`${TYPES}/${id}/status`, { active, version });
  }

  listHolidays(year: number): Observable<Holiday[]> {
    return this.http.get<Holiday[]>(HOLIDAYS, { params: { year } });
  }

  createHoliday(input: HolidayInput): Observable<Holiday> {
    return this.http.post<Holiday>(HOLIDAYS, input);
  }

  updateHoliday(id: number, input: HolidayInput, version: number): Observable<Holiday> {
    return this.http.put<Holiday>(`${HOLIDAYS}/${id}`, { ...input, version });
  }

  deleteHoliday(id: number): Observable<void> {
    return this.http.delete<void>(`${HOLIDAYS}/${id}`);
  }

  copyHolidays(year: number): Observable<CopyHolidaysResult> {
    return this.http.post<CopyHolidaysResult>(`${HOLIDAYS}/copy`, { year });
  }

  myBalance(year: number): Observable<LeaveBalance> {
    return this.http.get<LeaveBalance>(`${BALANCES}/me`, { params: { year } });
  }

  listBalances(year: number, page: number, size: number): Observable<Page<EmployeeLeaveBalance>> {
    const params = new HttpParams().set('year', year).set('page', page).set('size', size);
    return this.http.get<Page<EmployeeLeaveBalance>>(BALANCES, { params });
  }

  closeYear(year: number): Observable<CloseYearResult> {
    return this.http.post<CloseYearResult>(`${BALANCES}/close`, { year });
  }

  previewRequest(query: LeaveRequestQuery): Observable<LeavePreview> {
    return this.http.post<LeavePreview>(`${REQUESTS}/preview`, query);
  }

  submitRequest(query: LeaveRequestQuery, reason: string | null): Observable<LeaveRequest> {
    return this.http.post<LeaveRequest>(REQUESTS, { ...query, reason });
  }

  myRequests(page: number, size: number): Observable<Page<LeaveRequest>> {
    return this.http.get<Page<LeaveRequest>>(`${REQUESTS}/me`, { params: { page, size } });
  }

  requestDetail(id: number): Observable<LeaveRequestDetail> {
    return this.http.get<LeaveRequestDetail>(`${REQUESTS}/${id}`);
  }

  cancelRequest(id: number): Observable<LeaveRequest> {
    return this.http.post<LeaveRequest>(`${REQUESTS}/${id}/cancel`, null);
  }
}

/** Nhóm chuỗi i18n tra mã lỗi: của phân hệ trước, chung sau. */
export const LEAVE_ERROR_PREFIXES = ['leave.errors', 'admin.errors'];

/** Trang đơn nghỉ còn gặp lỗi của bộ máy phê duyệt. */
export const LEAVE_REQUEST_ERROR_PREFIXES = ['leave.errors', 'approvals.errors', 'admin.errors'];
