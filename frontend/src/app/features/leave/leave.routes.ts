import { inject } from '@angular/core';
import { RedirectFunction, Routes } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { requireAnyPermission } from '../../core/auth/permission.guard';

/** Trang mặc định: ai gửi được đơn thì vào đơn của mình, HR vào cấu hình, người chỉ có quyền xem vào danh sách quỹ. */
export const leaveHome: RedirectFunction = () => {
  const auth = inject(AuthService);
  if (auth.hasPermission('leave:request')) {
    return '/leave/requests';
  }
  return auth.hasPermission('leave:configure') ? '/leave/types' : '/leave/balances';
};

/**
 * Phân hệ Nghỉ phép, lazy-load từ app.routes.ts. LEV-01: loại nghỉ; LEV-02: đơn của tôi; LEV-06: ngày lễ; quỹ phép.
 * Duyệt đơn (LEV-03) ở phân hệ Phê duyệt. Thêm trang mới (lịch nghỉ): thêm route con ở đây và một tab trong `LEAVE_TABS` (leave-layout.ts).
 */
export default [
  {
    path: '',
    loadComponent: () => import('./leave-layout').then((m) => m.LeaveLayout),
    children: [
      { path: '', pathMatch: 'full', redirectTo: leaveHome },
      {
        path: 'requests',
        canActivate: [requireAnyPermission('leave:request')],
        loadComponent: () => import('./requests/my-requests-page').then((m) => m.MyRequestsPage),
      },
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
