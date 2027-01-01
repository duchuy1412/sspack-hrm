import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { Page } from '../employees.api';

export type ContractType = 'PROBATION' | 'FIXED_TERM' | 'INDEFINITE';
export type ContractStatus = 'DRAFT' | 'ACTIVE' | 'EXPIRED' | 'TERMINATED';

export const CONTRACT_TYPES: readonly ContractType[] = ['PROBATION', 'FIXED_TERM', 'INDEFINITE'];

/** Cảnh báo trước 30 ngày (SRS EMP-02). */
export const EXPIRY_WARNING_DAYS = 30;

/** Khớp `employee.api.ContractDtos.ContractResponse`. Ngày dạng `yyyy-MM-dd`, lương là số đồng. */
export interface Contract {
  id: number;
  employeeId: number;
  contractNo: string;
  type: ContractType;
  startDate: string;
  endDate: string | null;
  baseSalary: number;
  insuranceSalary: number | null;
  signedDate: string | null;
  terminatedOn: string | null;
  /** Trạng thái tại hôm nay, server đã suy ra hết hạn. */
  status: ContractStatus;
  daysLeft: number | null;
  editable: boolean;
  terminable: boolean;
  version: number;
  updatedAt: string;
}

export interface ContractInput {
  contractNo: string;
  type: ContractType;
  startDate: string;
  endDate: string | null;
  baseSalary: number;
  insuranceSalary: number | null;
  signedDate: string | null;
}

/** Khớp `ContractDtos.ExpiringContractResponse`; không có lương. */
export interface ExpiringContract {
  contractId: number;
  contractNo: string;
  type: ContractType;
  endDate: string;
  daysLeft: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  departmentName: string | null;
}

/** Gọi API hợp đồng lao động (EMP-02). */
@Injectable({ providedIn: 'root' })
export class ContractsApi {
  private readonly http = inject(HttpClient);

  list(employeeId: number): Observable<Contract[]> {
    return this.http.get<Contract[]>(`/api/v1/employees/${employeeId}/contracts`);
  }

  create(employeeId: number, input: ContractInput): Observable<Contract> {
    return this.http.post<Contract>(`/api/v1/employees/${employeeId}/contracts`, input);
  }

  update(id: number, input: ContractInput, version: number): Observable<Contract> {
    return this.http.put<Contract>(`/api/v1/contracts/${id}`, { ...input, version });
  }

  activate(id: number, version: number): Observable<Contract> {
    return this.http.post<Contract>(`/api/v1/contracts/${id}/activate`, { version });
  }

  terminate(id: number, terminatedOn: string, version: number): Observable<Contract> {
    return this.http.post<Contract>(`/api/v1/contracts/${id}/terminate`, { terminatedOn, version });
  }

  expiring(days: number, page: number, size: number): Observable<Page<ExpiringContract>> {
    const params = new HttpParams().set('days', days).set('page', page).set('size', size);
    return this.http.get<Page<ExpiringContract>>('/api/v1/contracts/expiring', { params });
  }
}
