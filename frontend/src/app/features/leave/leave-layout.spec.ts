import { Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SystemRole } from '../../../testing/fake-auth';
import { LeaveLayout } from './leave-layout';
import { leaveHome } from './leave.routes';
import { setUpLeavePage } from './testing-data';

describe('Khung phân hệ Nghỉ phép', () => {
  async function open(...roles: SystemRole[]) {
    await setUpLeavePage(LeaveLayout, ...roles);
    const fixture = TestBed.createComponent(LeaveLayout);
    fixture.detectChanges();
    const tabs = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.tab'), (a) =>
      a.textContent!.trim(),
    );
    const home = runInInjectionContext(TestBed.inject(Injector), () => leaveHome({} as never));
    return { tabs, home };
  }

  it('nhân viên chỉ thấy quỹ phép của mình và vào thẳng trang đó', async () => {
    expect(await open('EMPLOYEE')).toEqual({
      tabs: ['Quỹ phép của tôi'],
      home: '/leave/my-balance',
    });
  });

  it('HR kiêm nhân viên thấy đủ tab, mặc định vào Loại nghỉ', async () => {
    expect(await open('HR', 'EMPLOYEE')).toEqual({
      tabs: ['Quỹ phép của tôi', 'Loại nghỉ', 'Ngày lễ', 'Quỹ phép nhân viên'],
      home: '/leave/types',
    });
  });

  it('người chỉ có quyền xem vào danh sách quỹ trong phạm vi của mình', async () => {
    expect(await open('MANAGER')).toEqual({ tabs: [], home: '/leave/balances' });
  });
});
