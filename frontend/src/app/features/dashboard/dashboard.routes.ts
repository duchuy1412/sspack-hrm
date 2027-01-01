import { Routes } from '@angular/router';

/** Route của phân hệ "dashboard" (DSH), được lazy-load từ app.routes.ts. */
export default [
  {
    path: '',
    loadComponent: () => import('./dashboard-page').then((m) => m.DashboardPage),
  },
] satisfies Routes;
