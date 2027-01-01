import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import {
  ApprovalRequestType,
  ApprovalWorkflow,
  ApproverOptions,
  SaveWorkflowPayload,
} from './approval-workflows.models';

const API = '/api/v1/approval-workflows';

/** Gọi API cấu hình luồng phê duyệt (PLT-06). */
@Injectable({ providedIn: 'root' })
export class ApprovalWorkflowsApi {
  private readonly http = inject(HttpClient);

  list(): Observable<ApprovalWorkflow[]> {
    return this.http.get<ApprovalWorkflow[]>(API);
  }

  approverOptions(): Observable<ApproverOptions> {
    return this.http.get<ApproverOptions>(`${API}/approver-options`);
  }

  save(type: ApprovalRequestType, payload: SaveWorkflowPayload): Observable<ApprovalWorkflow> {
    return this.http.put<ApprovalWorkflow>(`${API}/${type}`, payload);
  }
}
