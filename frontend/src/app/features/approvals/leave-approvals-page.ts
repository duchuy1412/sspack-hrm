import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';

import { AuthService } from '../../core/auth/auth.service';
import { RbacErrorMessages } from '../admin/rbac.api';
import { LEAVE_REQUEST_ERROR_PREFIXES } from '../leave/leave.api';
import { LeavePeriodPipe, formatDays, formatPeriod } from '../leave/leave.format';
import { ApprovalsApi, BatchItemResult, MAX_BATCH, PendingLeave } from './approvals.api';

interface BatchLine {
  readonly item: PendingLeave;
  readonly approved: boolean;
  readonly message: string;
}

/** Đơn không còn ở trạng thái đang hiển thị: thử lại vô ích, phải tải lại danh sách. */
const STALE_STATUSES = [403, 404, 409];

/**
 * LEV-03: đơn nghỉ chờ tôi duyệt. Mỗi quyết định gửi kèm cấp đang hiển thị, nên khi đơn đã sang cấp khác máy chủ từ
 * chối thay vì duyệt nhầm cấp; trang báo rõ và tải lại.
 */
@Component({
  selector: 'hrm-leave-approvals-page',
  imports: [LeavePeriodPipe, ReactiveFormsModule, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: [
    '../../shared/ui/page-shared.scss',
    '../leave/leave.scss',
    '../leave/requests/requests.scss',
    './leave-approvals-page.scss',
  ],
  templateUrl: './leave-approvals-page.html',
})
export class LeaveApprovalsPage {
  private readonly api = inject(ApprovalsApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly dialog = viewChild<ElementRef<HTMLDialogElement>>('rejectDialog');

  protected readonly formatDays = formatDays;
  protected readonly maxBatch = MAX_BATCH;
  /** Mục Phê duyệt còn mở cho quyền duyệt công và hồ sơ; người chỉ có các quyền đó không gọi API đơn nghỉ. */
  protected readonly canApprove = inject(AuthService).hasPermission('leave:approve');

  protected readonly items = signal<PendingLeave[]>([]);
  protected readonly selected = signal<ReadonlySet<number>>(new Set());
  protected readonly loading = signal(this.canApprove);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly batchLines = signal<BatchLine[]>([]);
  protected readonly batchOk = computed(() => this.batchLines().filter((l) => l.approved).length);
  protected readonly allSelected = computed(
    () => this.items().length > 0 && this.selected().size === this.items().length,
  );

  protected readonly rejecting = signal<PendingLeave | null>(null);
  protected readonly dialogError = signal<string | null>(null);
  protected readonly reason = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, Validators.pattern(/\S/), Validators.maxLength(1000)],
  });

  constructor() {
    if (this.canApprove) {
      this.reload();
    }
  }

  protected toggle(id: number): void {
    this.selected.update((current) => {
      const next = new Set(current);
      if (!next.delete(id)) {
        next.add(id);
      }
      return next;
    });
  }

  protected toggleAll(): void {
    this.selected.set(
      this.allSelected() ? new Set() : new Set(this.items().map((i) => i.request.id)),
    );
  }

  protected approve(item: PendingLeave): void {
    this.start();
    this.api.approve(item.request.id, item.currentStep).subscribe({
      next: () => this.succeed('approvals.approved', item),
      error: (err: unknown) => this.fail(err),
    });
  }

  protected approveSelected(): void {
    const chosen = this.items().filter((i) => this.selected().has(i.request.id));
    if (
      chosen.length === 0 ||
      !confirm(this.transloco.translate('approvals.confirmBatch', { count: chosen.length }))
    ) {
      return;
    }
    this.start();
    const payload = chosen.map((i) => ({ id: i.request.id, step: i.currentStep }));
    this.api.approveBatch(payload).subscribe({
      next: (results) => {
        this.busy.set(false);
        this.batchLines.set(results.map((result, index) => this.toLine(chosen[index], result)));
        this.reload();
      },
      error: (err: unknown) => this.fail(err),
    });
  }

  protected openReject(item: PendingLeave): void {
    this.reason.reset();
    this.dialogError.set(null);
    this.rejecting.set(item);
    this.dialog()!.nativeElement.showModal();
  }

  protected closeReject(): void {
    this.dialog()!.nativeElement.close();
    this.rejecting.set(null);
  }

  protected reasonError(): string | null {
    if (!this.reason.touched || this.reason.valid) {
      return null;
    }
    return this.reason.hasError('maxlength')
      ? 'approvals.rejectDialog.maxlength'
      : 'approvals.rejectDialog.required';
  }

  protected reject(): void {
    const item = this.rejecting();
    this.reason.markAsTouched();
    if (!item || this.reason.invalid || this.busy()) {
      return;
    }
    this.start();
    this.dialogError.set(null);
    this.api.reject(item.request.id, item.currentStep, this.reason.value.trim()).subscribe({
      next: () => {
        this.closeReject();
        this.succeed('approvals.rejected', item);
      },
      error: (err: unknown) => {
        if (this.isStale(err)) {
          this.closeReject();
          this.fail(err);
        } else {
          // Lỗi mạng hoặc dữ liệu: giữ hộp thoại để không mất lý do đã gõ
          this.busy.set(false);
          this.dialogError.set(this.describe(err));
        }
      },
    });
  }

  protected period(item: PendingLeave): string {
    return formatPeriod(item.request, (part) =>
      this.transloco.translate(`leave.requests.dayPart.${part}`),
    );
  }

  private start(): void {
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.batchLines.set([]);
  }

  private succeed(key: string, item: PendingLeave): void {
    this.busy.set(false);
    this.notice.set(
      this.transloco.translate(key, { name: item.request.employeeName, period: this.period(item) }),
    );
    this.reload();
  }

  private fail(err: unknown): void {
    this.busy.set(false);
    this.error.set(this.describe(err));
    if (this.isStale(err)) {
      this.reload();
    }
  }

  private isStale(err: unknown): boolean {
    return err instanceof HttpErrorResponse && STALE_STATUSES.includes(err.status);
  }

  private describe(err: unknown): string {
    return this.errors.describe(err, LEAVE_REQUEST_ERROR_PREFIXES);
  }

  private toLine(item: PendingLeave, result: BatchItemResult): BatchLine {
    if (result.approved) {
      return { item, approved: true, message: '' };
    }
    const key = `approvals.errors.${result.errorCode}`;
    const translated = this.transloco.translate(key);
    return {
      item,
      approved: false,
      message: translated === key ? (result.errorMessage ?? '') : translated,
    };
  }

  private reload(): void {
    this.loading.set(true);
    this.selected.set(new Set());
    this.api.pendingLeaves().subscribe({
      next: (items) => {
        this.items.set(items);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(this.describe(err));
        this.loading.set(false);
      },
    });
  }
}
