import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { TranslocoPipe } from '@jsverse/transloco';

import { AuthService } from '../../core/auth/auth.service';

interface LeaveTab {
  readonly path: string;
  readonly labelKey: string;
  readonly permission: string;
}

/** Tab theo thứ tự hiển thị; người dùng chỉ thấy tab mình có quyền. */
export const LEAVE_TABS: readonly LeaveTab[] = [
  { path: 'requests', labelKey: 'leave.tabs.myRequests', permission: 'leave:request' },
  { path: 'my-balance', labelKey: 'leave.tabs.myBalance', permission: 'leave:request' },
  { path: 'types', labelKey: 'leave.tabs.types', permission: 'leave:configure' },
  { path: 'holidays', labelKey: 'leave.tabs.holidays', permission: 'leave:configure' },
  { path: 'balances', labelKey: 'leave.tabs.balances', permission: 'leave:configure' },
];

/** Khung phân hệ Nghỉ phép: tiêu đề và tab. */
@Component({
  selector: 'hrm-leave-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="display">{{ 'leave.title' | transloco }}</h1>
    @if (tabs().length > 0) {
      <nav class="tabs" [attr.aria-label]="'leave.title' | transloco">
        @for (tab of tabs(); track tab.path) {
          <a
            class="tab"
            [routerLink]="tab.path"
            routerLinkActive="active"
            ariaCurrentWhenActive="page"
            >{{ tab.labelKey | transloco }}</a
          >
        }
      </nav>
    }
    <router-outlet />
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-6);
    }
    .tabs {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2) var(--space-6);
      border-bottom: 1px solid var(--line);
    }
    .tab {
      padding: var(--space-2) 0;
      margin-bottom: -1px;
      border-bottom: 2px solid transparent;
      color: var(--ink-muted);
      font: var(--text-subheading);
      text-decoration: none;
    }
    .tab.active {
      border-bottom-color: var(--brand-strong);
      color: var(--brand-strong);
    }
  `,
})
export class LeaveLayout {
  private readonly auth = inject(AuthService);

  protected readonly tabs = computed(() =>
    LEAVE_TABS.filter((tab) => this.auth.hasPermission(tab.permission)),
  );
}
