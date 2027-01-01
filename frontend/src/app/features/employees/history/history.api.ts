import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export type EmploymentEventType =
  'HIRE' | 'TRANSFER' | 'PROMOTION' | 'SALARY_CHANGE' | 'RESIGN' | 'TERMINATE';

/** Loại nhân sự ghi trực tiếp được; vào làm và nghỉ việc do hệ thống ghi. */
export type RecordableEventType = 'TRANSFER' | 'PROMOTION' | 'SALARY_CHANGE';
export const RECORDABLE_EVENTS: readonly RecordableEventType[] = [
  'TRANSFER',
  'PROMOTION',
  'SALARY_CHANGE',
];

/**
 * Khớp `employee.api.EmploymentHistoryDtos.EmploymentHistoryResponse`. Phòng ban, chức danh null nghĩa là sự
 * kiện không đổi. Không có số tiền lương: xem ở hợp đồng.
 */
export interface EmploymentHistory {
  id: number;
  type: EmploymentEventType;
  /** `yyyy-MM-dd` */
  effectiveDate: string;
  departmentId: number | null;
  departmentName: string | null;
  positionId: number | null;
  positionName: string | null;
  decisionNo: string | null;
  note: string | null;
  createdAt: string;
}

export interface EmploymentEventInput {
  type: RecordableEventType;
  effectiveDate: string;
  departmentId: number | null;
  positionId: number | null;
  decisionNo: string | null;
  note: string | null;
}

export interface RecordedEvent {
  entry: EmploymentHistory;
  /** Phòng ban hoặc chức danh hiện tại của hồ sơ đã đổi theo sự kiện. */
  profileUpdated: boolean;
}

/** Gọi API quá trình công tác (EMP-03). Chỉ xem và thêm, không sửa, không xóa. */
@Injectable({ providedIn: 'root' })
export class EmploymentHistoryApi {
  private readonly http = inject(HttpClient);

  list(employeeId: number): Observable<EmploymentHistory[]> {
    return this.http.get<EmploymentHistory[]>(
      `/api/v1/employees/${employeeId}/employment-histories`,
    );
  }

  /** `version` là phiên bản hồ sơ đang thấy, để phát hiện hồ sơ vừa được người khác sửa. */
  record(
    employeeId: number,
    input: EmploymentEventInput,
    version: number,
  ): Observable<RecordedEvent> {
    return this.http.post<RecordedEvent>(`/api/v1/employees/${employeeId}/employment-histories`, {
      ...input,
      version,
    });
  }
}
