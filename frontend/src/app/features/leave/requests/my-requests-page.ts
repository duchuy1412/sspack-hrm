import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';

import { formatDate } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import {
  LEAVE_REQUEST_ERROR_PREFIXES,
  LeaveApi,
  LeaveApprovalStep,
  LeaveBalance,
  LeaveRequest,
  LeaveRequestDetail,
  LeaveType,
} from '../leave.api';
import { LeavePeriodPipe, currentYear, formatDays, formatPeriod } from '../leave.format';
import { LeaveRequestForm } from './leave-request-form';

const PAGE_SIZE = 10;

/** LEV-02: đơn nghỉ của tôi: quỹ phép còn lại, tạo đơn, trạng thái, tiến trình duyệt, rút đơn. */
@Component({
  selector: 'hrm-my-requests-page',
  imports: [DatePipe, LeavePeriodPipe, LeaveRequestForm, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', '../leave.scss', './requests.scss'],
  templateUrl: './my-requests-page.html',
})
export class MyRequestsPage {
  private readonly api = inject(LeaveApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);

  protected readonly formatDays = formatDays;
  protected readonly formatDate = formatDate;
  protected readonly year = currentYear();

  protected readonly balance = signal<LeaveBalance | null>(null);
  protected readonly types = signal<LeaveType[]>([]);
  protected readonly rows = signal<LeaveRequest[]>([]);
  protected readonly page = signal(0);
  protected readonly total = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly creating = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  /** Đơn đang mở tiến trình; `detail` null trong lúc tải. */
  protected readonly openId = signal<number | null>(null);
  protected readonly detail = signal<LeaveRequestDetail | null>(null);

  constructor() {
    this.api.listTypes(false).subscribe({
      next: (types) => this.types.set(types),
      error: (err: unknown) => this.fail(err),
    });
    this.reload();
  }

  protected openForm(): void {
    this.notice.set(null);
    this.error.set(null);
    this.creating.set(true);
  }

  protected onSent(request: LeaveRequest): void {
    this.creating.set(false);
    this.error.set(null);
    this.notice.set(
      this.transloco.translate('leave.requests.sent', {
        period: this.period(request),
        days: formatDays(request.totalDays),
      }),
    );
    this.page.set(0);
    this.reload();
  }

  protected cancel(request: LeaveRequest): void {
    const params = { period: this.period(request) };
    if (!confirm(this.transloco.translate('leave.requests.confirmCancel', params))) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.api.cancelRequest(request.id).subscribe({
      next: () => {
        this.busy.set(false);
        this.notice.set(this.transloco.translate('leave.requests.cancelled', params));
        this.reload();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.fail(err);
        // Thường là đơn vừa được duyệt: tải lại để thấy trạng thái thật
        this.reload();
      },
    });
  }

  protected toggle(request: LeaveRequest): void {
    this.detail.set(null);
    if (this.openId() === request.id) {
      this.openId.set(null);
      return;
    }
    this.openId.set(request.id);
    this.api.requestDetail(request.id).subscribe({
      next: (detail) => {
        if (this.openId() === detail.request.id) {
          this.detail.set(detail);
        }
      },
      error: (err: unknown) => {
        this.openId.set(null);
        this.fail(err);
      },
    });
  }

  /** Khóa i18n cho trạng thái một cấp; cấp chưa quyết định của đơn đã xong thì không duyệt nữa. */
  protected stepState(step: LeaveApprovalStep, request: LeaveRequest): string {
    if (step.decision) {
      return step.decision;
    }
    if (request.status !== 'PENDING') {
      return 'stopped';
    }
    return step.approverNames.length > 0 || this.isCurrent(step) ? 'waiting' : 'upcoming';
  }

  protected goTo(page: number): void {
    this.page.set(page);
    this.reload();
  }

  /** Cấp đầu tiên chưa quyết định; người duyệt không có hồ sơ thì danh sách tên rỗng dù cấp đang chờ. */
  private isCurrent(step: LeaveApprovalStep): boolean {
    return this.detail()?.steps.find((s) => s.decision === null)?.step === step.step;
  }

  private period(request: LeaveRequest): string {
    return formatPeriod(request, (part) =>
      this.transloco.translate(`leave.requests.dayPart.${part}`),
    );
  }

  private reload(): void {
    const page = this.page();
    this.loading.set(true);
    this.openId.set(null);
    this.detail.set(null);
    this.api.myBalance(this.year).subscribe({
      next: (balance) => this.balance.set(balance),
      error: (err: unknown) => this.fail(err),
    });
    this.api.myRequests(page, PAGE_SIZE).subscribe({
      next: (result) => {
        if (page === this.page()) {
          this.rows.set(result.content);
          this.total.set(result.totalElements);
          this.totalPages.set(result.totalPages);
          this.loading.set(false);
        }
      },
      error: (err: unknown) => {
        this.fail(err);
        this.loading.set(false);
      },
    });
  }

  private fail(err: unknown): void {
    this.error.set(this.errors.describe(err, LEAVE_REQUEST_ERROR_PREFIXES));
  }
}
