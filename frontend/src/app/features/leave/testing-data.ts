import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Provider, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslocoTestingModule } from '@jsverse/transloco';

import viJson from '../../../../public/i18n/vi.json';
import { FakeAuth, SystemRole } from '../../../testing/fake-auth';
import { AuthService } from '../../core/auth/auth.service';
import { LeaveBalance, LeaveRequest } from './leave.api';

/** Cấu hình TestBed chung cho các trang nghỉ phép (chỉ dùng trong test). */
export async function setUpLeavePage(page: Type<unknown>, ...roles: SystemRole[]): Promise<void> {
  // jsdom chưa có showModal/close
  HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
    this.open = true;
  };
  HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
    this.open = false;
  };
  const providers: Provider[] = [
    { provide: AuthService, useValue: new FakeAuth().signInAs(...roles) },
  ];
  await TestBed.configureTestingModule({
    imports: [
      page,
      TranslocoTestingModule.forRoot({
        langs: { vi: viJson },
        translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
        preloadLangs: true,
      }),
    ],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ...providers],
  }).compileComponents();
}

export function typeInto(host: HTMLElement, selector: string, value: string): void {
  const input = host.querySelector<HTMLInputElement>(selector)!;
  input.value = value;
  input.dispatchEvent(new Event('input'));
  input.dispatchEvent(new Event('blur'));
}

export function submitDialog(host: HTMLElement): void {
  host.querySelector<HTMLFormElement>('dialog form')!.dispatchEvent(new Event('submit'));
}

export function leaveBalance(year: number, extra: Partial<LeaveBalance> = {}): LeaveBalance {
  return {
    year,
    opened: true,
    entitledDays: 12,
    carriedDays: 0,
    carriedRemainingDays: 0,
    carryExpireOn: null,
    carriedOutDays: 0,
    usedDays: 0,
    pendingDays: 0,
    availableDays: 12,
    availableAt: `${year}-02-10`,
    ...extra,
  };
}

export function leaveRequest(id: number, extra: Partial<LeaveRequest> = {}): LeaveRequest {
  return {
    id,
    employeeId: 11,
    employeeCode: 'SP0011',
    employeeName: 'Phạm Văn Đức',
    departmentName: 'Tổ In offset',
    leaveTypeId: 1,
    leaveTypeName: 'Phép năm',
    deductBalance: true,
    startDate: '2026-03-13',
    startHalf: 'AFTERNOON',
    endDate: '2026-03-16',
    endHalf: 'FULL',
    totalDays: 1.5,
    reason: 'Việc nhà',
    status: 'PENDING',
    createdAt: '2026-03-02T09:30:00+07:00',
    ...extra,
  };
}
