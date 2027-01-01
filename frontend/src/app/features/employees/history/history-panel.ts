import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { RouterLink } from '@angular/router';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';

import { formatDate, todayIso } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import { Position } from '../../org/org-catalog.api';
import { Employee } from '../employees.api';
import { DepartmentOption } from '../list/employees-page';
import {
  EmploymentEventInput,
  EmploymentHistory,
  EmploymentHistoryApi,
  RECORDABLE_EVENTS,
  RecordableEventType,
} from './history.api';

const ERROR_PREFIXES = ['employees.history.errors', 'employees.errors', 'admin.errors'];

type Field = 'effectiveDate' | 'departmentId' | 'positionId' | 'decisionNo' | 'note';

/**
 * EMP-03: tab Quá trình công tác. Ai thấy hồ sơ đều xem được dòng thời gian (server tự bỏ dòng lương với người
 * không được xem hợp đồng); nhân sự ghi thêm sự kiện. Lịch sử không sửa, không xóa.
 */
@Component({
  selector: 'hrm-history-panel',
  imports: [ReactiveFormsModule, RouterLink, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', './history-panel.scss'],
  templateUrl: './history-panel.html',
})
export class HistoryPanel {
  readonly employee = input.required<Employee>();
  /** Ô chọn phòng ban, chức danh: gồm cả mục đã ngừng hoạt động để ghi bù được sự kiện cũ. */
  readonly departments = input<DepartmentOption[]>([]);
  readonly positions = input<Position[]>([]);
  /** Đã ghi xong một sự kiện: hồ sơ có thể đã đổi, trang cha tải lại. */
  readonly recorded = output<void>();

  private readonly api = inject(EmploymentHistoryApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly types = RECORDABLE_EVENTS;
  protected readonly formatDate = formatDate;
  protected readonly today = todayIso();

  protected readonly entries = signal<EmploymentHistory[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly dialogOpen = signal(false);
  protected readonly dialogError = signal<string | null>(null);
  protected readonly serverFieldErrors = signal<Record<string, string>>({});
  protected readonly submitted = signal(false);

  private readonly employeeId = computed(() => this.employee().id);
  /** Nhân viên đã nghỉ việc thì server không nhận thêm sự kiện. */
  protected readonly canRecord = computed(() => {
    const e = this.employee();
    return e.editable && e.status !== 'RESIGNED' && e.status !== 'TERMINATED';
  });
  protected readonly sortedPositions = computed(() =>
    [...this.positions()].sort((a, b) => a.name.localeCompare(b.name, 'vi')),
  );

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    type: ['TRANSFER' as RecordableEventType],
    effectiveDate: ['', [Validators.required, (c: AbstractControl) => this.dateInRange(c)]],
    departmentId: [''],
    positionId: [''],
    decisionNo: ['', [Validators.maxLength(50)]],
    note: ['', [Validators.maxLength(1000)]],
  });
  protected readonly type = toSignal(this.form.controls.type.valueChanges, {
    initialValue: this.form.controls.type.value,
  });

  private requestSeq = 0;

  constructor() {
    effect(() => {
      this.employeeId();
      untracked(() => {
        this.entries.set([]);
        this.error.set(null);
        this.notice.set(null);
        this.reload();
      });
    });
  }

  private reload(): void {
    const seq = ++this.requestSeq;
    this.loading.set(true);
    this.api.list(this.employeeId()).subscribe({
      next: (list) => {
        if (seq === this.requestSeq) {
          this.entries.set(list);
          this.loading.set(false);
        }
      },
      error: (err: unknown) => {
        if (seq === this.requestSeq) {
          this.error.set(this.errors.describe(err, ERROR_PREFIXES));
          this.loading.set(false);
        }
      },
    });
  }

  private dateInRange(control: AbstractControl): ValidationErrors | null {
    const value: string = control.value;
    if (!value) {
      return null;
    }
    // Chuỗi yyyy-MM-dd so sánh được theo thứ tự từ điển
    if (value > todayIso()) {
      return { future: true };
    }
    return value < this.employee().hireDate ? { beforeHire: true } : null;
  }

  protected open(): void {
    this.form.reset({ type: 'TRANSFER', effectiveDate: this.today });
    this.submitted.set(false);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    this.dialogOpen.set(true);
    this.dialog().nativeElement.showModal();
  }

  protected close(): void {
    this.dialog().nativeElement.close();
    this.dialogOpen.set(false);
  }

  /** Phòng ban bắt buộc khi điều chuyển, chức danh bắt buộc khi bổ nhiệm. */
  private missing(field: Field): boolean {
    const type = this.form.controls.type.value;
    return (
      (field === 'departmentId' && type === 'TRANSFER' && !this.form.value.departmentId) ||
      (field === 'positionId' && type === 'PROMOTION' && !this.form.value.positionId)
    );
  }

  protected fieldError(field: Field): string | null {
    const control = this.form.controls[field];
    if (control.touched || this.submitted()) {
      const key = this.missing(field) ? 'required' : Object.keys(control.errors ?? {})[0];
      if (key) {
        return this.transloco.translate(
          `employees.history.validation.${key === 'required' || key === 'maxlength' ? `${field}.${key}` : key}`,
          { date: formatDate(this.employee().hireDate) },
        );
      }
    }
    return this.serverFieldErrors()[field] ?? null;
  }

  protected save(): void {
    this.submitted.set(true);
    if (
      this.form.invalid ||
      this.missing('departmentId') ||
      this.missing('positionId') ||
      this.busy()
    ) {
      return;
    }
    const raw = this.form.getRawValue();
    const input: EmploymentEventInput = {
      type: raw.type,
      effectiveDate: raw.effectiveDate,
      departmentId:
        raw.type !== 'SALARY_CHANGE' && raw.departmentId ? Number(raw.departmentId) : null,
      positionId: raw.type === 'PROMOTION' ? Number(raw.positionId) : null,
      decisionNo: raw.decisionNo.trim() || null,
      note: raw.note.trim() || null,
    };
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    this.api.record(this.employeeId(), input, this.employee().version).subscribe({
      next: ({ profileUpdated }) => {
        this.busy.set(false);
        this.close();
        const done =
          raw.type === 'SALARY_CHANGE'
            ? 'recordedSalary'
            : profileUpdated
              ? 'recordedAndUpdated'
              : 'recordedOnly';
        this.notice.set(this.transloco.translate(`employees.history.${done}`));
        this.reload();
        this.recorded.emit();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.dialogError.set(this.errors.describe(err, ERROR_PREFIXES));
        this.serverFieldErrors.set(this.errors.fieldErrors(err));
      },
    });
  }
}
