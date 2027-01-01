import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';

import { AuthService } from '../../../core/auth/auth.service';
import { formatDate } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import { EmployeeLeaveBalance, LEAVE_ERROR_PREFIXES, LeaveApi } from '../leave.api';
import { currentYear, formatDays, yearOptions } from '../leave.format';

const PAGE_SIZE = 20;

/** Quỹ phép của nhân viên trong phạm vi dữ liệu; HR chốt quỹ của năm hiện tại tại đây. */
@Component({
  selector: 'hrm-employee-balances-page',
  imports: [TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', '../leave.scss'],
  templateUrl: './employee-balances-page.html',
})
export class EmployeeBalancesPage {
  private readonly api = inject(LeaveApi);
  private readonly auth = inject(AuthService);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);

  protected readonly formatDays = formatDays;
  protected readonly formatDate = formatDate;
  protected readonly currentYear = currentYear();
  protected readonly years = yearOptions(this.currentYear);

  protected readonly year = signal(this.currentYear);
  protected readonly page = signal(0);
  protected readonly rows = signal<EmployeeLeaveBalance[]>([]);
  protected readonly total = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  /** Backend chỉ nhận chốt năm hiện tại. */
  protected readonly canClose = computed(
    () => this.auth.hasPermission('leave:configure') && this.year() === this.currentYear,
  );

  constructor() {
    this.reload();
  }

  protected selectYear(value: string): void {
    this.year.set(Number(value));
    this.page.set(0);
    this.error.set(null);
    this.notice.set(null);
    this.reload();
  }

  protected goTo(page: number): void {
    this.page.set(page);
    this.reload();
  }

  protected closeYear(): void {
    const year = this.year();
    const params = { year, previous: year - 1 };
    if (!confirm(this.transloco.translate('leave.balances.confirmClose', params))) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.api.closeYear(year).subscribe({
      next: (result) => {
        this.busy.set(false);
        const done = this.transloco.translate('leave.balances.closed', {
          ...result,
          previous: year - 1,
          carriedDays: formatDays(result.carriedDays),
        });
        const missing = this.transloco.translate('leave.balances.withoutPrevious', {
          count: result.withoutPrevious,
          previous: year - 1,
        });
        this.notice.set(result.withoutPrevious > 0 ? `${done} ${missing}` : done);
        this.reload();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.error.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
      },
    });
  }

  private reload(): void {
    const year = this.year();
    const page = this.page();
    this.loading.set(true);
    this.api.listBalances(year, page, PAGE_SIZE).subscribe({
      next: (result) => {
        if (year === this.year() && page === this.page()) {
          this.rows.set(result.content);
          this.total.set(result.totalElements);
          this.totalPages.set(result.totalPages);
          this.loading.set(false);
        }
      },
      error: (err: unknown) => {
        this.error.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
        this.loading.set(false);
      },
    });
  }
}
