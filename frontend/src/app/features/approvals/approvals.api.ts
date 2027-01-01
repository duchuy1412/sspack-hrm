import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { LeaveRequest, LeaveRequestDetail } from '../leave/leave.api';

/** Đơn nghỉ chờ tôi duyệt; `currentStep` phải gửi lại khi quyết định. */
export interface PendingLeave {
  request: LeaveRequest;
  currentStep: number;
  totalSteps: number;
}

export interface BatchItemResult {
  id: number;
  approved: boolean;
  errorCode: string | null;
  errorMessage: string | null;
}

/** Khớp giới hạn của backend (`LeaveRequestDtos.MAX_BATCH`). */
export const MAX_BATCH = 50;

const API = '/api/v1/leave-requests';

/** Gọi API duyệt đơn nghỉ (LEV-03). */
@Injectable({ providedIn: 'root' })
export class ApprovalsApi {
  private readonly http = inject(HttpClient);

  pendingLeaves(): Observable<PendingLeave[]> {
    return this.http.get<PendingLeave[]>(`${API}/pending-approvals`);
  }

  approve(id: number, step: number): Observable<LeaveRequestDetail> {
    return this.http.post<LeaveRequestDetail>(`${API}/${id}/approve`, { step });
  }

  reject(id: number, step: number, reason: string): Observable<LeaveRequestDetail> {
    return this.http.post<LeaveRequestDetail>(`${API}/${id}/reject`, { step, reason });
  }

  approveBatch(items: { id: number; step: number }[]): Observable<BatchItemResult[]> {
    return this.http
      .post<{ results: BatchItemResult[] }>(`${API}/approve-batch`, { items })
      .pipe(map((response) => response.results));
  }
}
