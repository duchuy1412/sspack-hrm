import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';

import { RbacErrorMessages } from '../../admin/rbac.api';
import { LEAVE_ERROR_PREFIXES, LeaveApi, LeaveType } from '../leave.api';
import { formatDays, parseDays } from '../leave.format';

/** Loại Phép năm là nguồn của quỹ phép: luôn trừ quỹ và luôn bật. */
const ANNUAL = 'ANNUAL';

/** Bỏ trống, hoặc bội của 0,5 từ 0,5 đến 999,5. */
function maxDaysValidator(control: AbstractControl): ValidationErrors | null {
  const raw = String(control.value ?? '').trim();
  if (raw === '') {
    return null;
  }
  const value = parseDays(raw);
  return value !== null && value > 0 && value <= 999.5 && Number.isInteger(value * 2)
    ? null
    : { maxDays: true };
}

/** LEV-01: danh mục loại nghỉ. Mã không đổi sau khi tạo; không có xóa, chỉ tắt. */
@Component({
  selector: 'hrm-leave-types-page',
  imports: [ReactiveFormsModule, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', '../leave.scss'],
  templateUrl: './leave-types-page.html',
})
export class LeaveTypesPage {
  private readonly api = inject(LeaveApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('editDialog');

  protected readonly formatDays = formatDays;

  protected readonly types = signal<LeaveType[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  /** null = đóng; 'new' = thêm; còn lại là loại đang sửa. */
  protected readonly editing = signal<LeaveType | 'new' | null>(null);
  protected readonly dialogError = signal<string | null>(null);
  protected readonly serverFieldErrors = signal<Record<string, string>>({});
  protected readonly form = inject(FormBuilder).nonNullable.group({
    code: ['', [Validators.required, Validators.pattern(/^[A-Za-z][A-Za-z0-9_]{1,29}$/)]],
    name: ['', [Validators.required, Validators.maxLength(100)]],
    deductBalance: false,
    paid: true,
    maxDaysPerRequest: ['', maxDaysValidator],
  });

  constructor() {
    this.reload();
  }

  protected isAnnual(type: LeaveType): boolean {
    return type.code === ANNUAL;
  }

  protected openCreate(): void {
    this.form.reset();
    this.form.controls.code.enable();
    this.form.controls.deductBalance.enable();
    this.openDialog('new');
  }

  protected openEdit(type: LeaveType): void {
    this.form.reset({
      code: type.code,
      name: type.name,
      deductBalance: type.deductBalance,
      paid: type.paid,
      maxDaysPerRequest: formatDays(type.maxDaysPerRequest),
    });
    this.form.controls.code.disable();
    if (this.isAnnual(type)) {
      this.form.controls.deductBalance.disable();
    } else {
      this.form.controls.deductBalance.enable();
    }
    this.openDialog(type);
  }

  protected fieldError(field: 'code' | 'name' | 'maxDaysPerRequest'): string | null {
    const control = this.form.controls[field];
    if (control.invalid && control.touched) {
      const rule = Object.keys(control.errors ?? {})[0];
      return this.transloco.translate(`leave.types.validation.${field}.${rule}`);
    }
    return this.serverFieldErrors()[field] ?? null;
  }

  protected save(): void {
    const editing = this.editing();
    this.form.markAllAsTouched();
    if (!editing || this.form.invalid) {
      return;
    }
    const raw = this.form.getRawValue();
    const input = {
      name: raw.name.trim(),
      deductBalance: raw.deductBalance,
      paid: raw.paid,
      maxDaysPerRequest: parseDays(raw.maxDaysPerRequest),
    };
    const request =
      editing === 'new'
        ? this.api.createType(raw.code.trim().toUpperCase(), input)
        : this.api.updateType(editing.id, input, editing.version);
    this.busy.set(true);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    request.subscribe({
      next: (saved) => {
        this.busy.set(false);
        this.closeDialog();
        this.succeed(editing === 'new' ? 'created' : 'updated', saved.name);
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.dialogError.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
        this.serverFieldErrors.set(this.errors.fieldErrors(err));
      },
    });
  }

  protected setActive(type: LeaveType, active: boolean): void {
    if (
      !active &&
      !confirm(this.transloco.translate('leave.types.confirmDeactivate', { name: type.name }))
    ) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.api.setTypeActive(type.id, active, type.version).subscribe({
      next: () => {
        this.busy.set(false);
        this.succeed(active ? 'activated' : 'deactivated', type.name);
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.error.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
        this.reload();
      },
    });
  }

  protected closeDialog(): void {
    this.dialog().nativeElement.close();
    this.editing.set(null);
  }

  private openDialog(target: LeaveType | 'new'): void {
    this.editing.set(target);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    this.dialog().nativeElement.showModal();
  }

  private succeed(key: string, name: string): void {
    this.error.set(null);
    this.notice.set(this.transloco.translate(`leave.types.${key}`, { name }));
    this.reload();
  }

  private reload(): void {
    this.loading.set(true);
    this.api.listTypes(true).subscribe({
      next: (list) => {
        this.types.set(list);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
        this.loading.set(false);
      },
    });
  }
}
