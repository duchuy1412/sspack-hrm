import { inject } from '@angular/core';
import { RedirectFunction, Routes } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { requireAnyPermission } from '../../core/auth/permission.guard';

/** Trang mặc định: HR vào cấu hình, nhân viên vào quỹ phép của mình, người chỉ có quyền xem vào danh sách quỹ. */
export const leaveHome: RedirectFunction = () => {
  const auth = inject(AuthService);
  if (auth.hasPermission('leave:configure')) {
    return '/leave/types';
  }
  return auth.hasPermission('leave:request') ? '/leave/my-balance' : '/leave/balances';
};

/**
 * Phân hệ Nghỉ phép, lazy-load từ app.routes.ts. LEV-01: loại nghỉ; LEV-06: ngày lễ; quỹ phép.
 * Thêm trang mới (đơn nghỉ, lịch nghỉ): thêm route con ở đây và một tab trong `LEAVE_TABS` (leave-layout.ts).
 */
export default [
  {
    path: '',
    loadComponent: () => import('./leave-layout').then((m) => m.LeaveLayout),
    children: [
      { path: '', pathMatch: 'full', redirectTo: leaveHome },
      {
        path: 'my-balance',
        canActivate: [requireAnyPermission('leave:request')],
        loadComponent: () => import('./balances/my-balance-page').then((m) => m.MyBalancePage),
      },
      {
        path: 'types',
        canActivate: [requireAnyPermission('leave:configure')],
        loadComponent: () => import('./types/leave-types-page').then((m) => m.LeaveTypesPage),
      },
      {
        path: 'holidays',
        canActivate: [requireAnyPermission('leave:configure')],
        loadComponent: () => import('./holidays/holidays-page').then((m) => m.HolidaysPage),
      },
      {
        path: 'balances',
        canActivate: [requireAnyPermission('leave:read')],
        loadComponent: () =>
          import('./balances/employee-balances-page').then((m) => m.EmployeeBalancesPage),
      },
    ],
  },
] satisfies Routes;
