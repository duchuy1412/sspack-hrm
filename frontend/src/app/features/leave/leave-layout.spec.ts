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

  it('nhân viên thấy đơn và quỹ phép của mình, vào thẳng trang đơn', async () => {
    expect(await open('EMPLOYEE')).toEqual({
      tabs: ['Đơn của tôi', 'Quỹ phép của tôi'],
      home: '/leave/requests',
    });
  });

  it('HR kiêm nhân viên thấy đủ tab, mặc định vào đơn của mình', async () => {
    expect(await open('HR', 'EMPLOYEE')).toEqual({
      tabs: ['Đơn của tôi', 'Quỹ phép của tôi', 'Loại nghỉ', 'Ngày lễ', 'Quỹ phép nhân viên'],
      home: '/leave/requests',
    });
  });

  it('HR không có vai trò nhân viên vào Loại nghỉ', async () => {
    expect((await open('HR')).home).toBe('/leave/types');
  });

  it('người chỉ có quyền xem vào danh sách quỹ trong phạm vi của mình', async () => {
    expect(await open('MANAGER')).toEqual({ tabs: [], home: '/leave/balances' });
  });
});
