import { Routes } from '@angular/router';

/** Route của phân hệ Phê duyệt, lazy-load từ app.routes.ts. LEV-03: đơn nghỉ chờ tôi duyệt. */
export default [
  {
    path: '',
    loadComponent: () => import('./leave-approvals-page').then((m) => m.LeaveApprovalsPage),
  },
] satisfies Routes;
