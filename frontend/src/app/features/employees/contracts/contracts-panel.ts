import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { Observable } from 'rxjs';

import { formatDate, todayIso } from '../../../shared/format/date';
import { formatVnd, groupThousands, parseVnd } from '../../../shared/format/money';
import { RbacErrorMessages } from '../../admin/rbac.api';
import {
  CONTRACT_TYPES,
  Contract,
  ContractInput,
  ContractType,
  ContractsApi,
  EXPIRY_WARNING_DAYS,
} from './contracts.api';

const ERROR_PREFIXES = ['employees.contracts.errors', 'employees.errors', 'admin.errors'];

/** Giới hạn cột NUMERIC(15,0). */
const MAX_DIGITS = 15;

/** Số đồng nguyên, tối đa 15 chữ số, không nhỏ hơn `min`. Rỗng thì để `required` lo. */
export function moneyValidator(min: number): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const raw = String(control.value ?? '').trim();
    if (raw === '') {
      return null;
    }
    const value = parseVnd(raw);
    return value === null || value < min || String(value).length > MAX_DIGITS
      ? { money: true }
      : null;
  };
}

/** Loại có thời hạn cần ngày kết thúc, không trước ngày bắt đầu; khớp quy tắc ở backend. */
export const endDateValidator: ValidatorFn = (group: AbstractControl): ValidationErrors | null => {
  if (group.get('type')?.value === 'INDEFINITE') {
    return null;
  }
  const end: string = group.get('endDate')?.value ?? '';
  const start: string = group.get('startDate')?.value ?? '';
  if (!end) {
    return { endDateRequired: true };
  }
  // Chuỗi yyyy-MM-dd so sánh được theo thứ tự từ điển
  return start && end < start ? { endBeforeStart: true } : null;
};

type Field =
  'contractNo' | 'type' | 'startDate' | 'endDate' | 'baseSalary' | 'insuranceSalary' | 'signedDate';

/**
 * EMP-02: tab Hợp đồng trong hồ sơ nhân viên. Nhân sự lập, sửa nháp, kích hoạt, chấm dứt; chính nhân viên chỉ
 * xem. Nút của từng hợp đồng theo cờ `editable`, `terminable` do server trả.
 */
@Component({
  selector: 'hrm-contracts-panel',
  imports: [ReactiveFormsModule, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', './contracts-panel.scss'],
  templateUrl: './contracts-panel.html',
})
export class ContractsPanel {
  readonly employeeId = input.required<number>();
  /** Ngày vào làm `yyyy-MM-dd`: mốc sớm nhất của ngày bắt đầu hợp đồng. */
  readonly hireDate = input.required<string>();
  readonly canManage = input(false);

  private readonly api = inject(ContractsApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly editDialog = viewChild.required<ElementRef<HTMLDialogElement>>('editDialog');
  private readonly endDialog = viewChild.required<ElementRef<HTMLDialogElement>>('endDialog');

  protected readonly types = CONTRACT_TYPES;
  protected readonly warningDays = EXPIRY_WARNING_DAYS;
  protected readonly formatDate = formatDate;
  protected readonly formatVnd = formatVnd;
  protected readonly today = todayIso();

  protected readonly contracts = signal<Contract[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  /** null = đóng; 'new' = thêm; còn lại là hợp đồng nháp đang sửa. */
  protected readonly editing = signal<Contract | 'new' | null>(null);
  protected readonly terminating = signal<Contract | null>(null);
  protected readonly dialogError = signal<string | null>(null);
  protected readonly serverFieldErrors = signal<Record<string, string>>({});
  protected readonly submitted = signal(false);

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group(
    {
      contractNo: ['', [Validators.required, Validators.maxLength(50)]],
      type: ['PROBATION' as ContractType, [Validators.required]],
      startDate: ['', [Validators.required, (c: AbstractControl) => this.notBeforeHire(c)]],
      endDate: [''],
      baseSalary: ['', [Validators.required, moneyValidator(1)]],
      insuranceSalary: ['', [moneyValidator(0)]],
      signedDate: [
        '',
        [(c: AbstractControl) => (c.value && c.value > this.today ? { future: true } : null)],
      ],
    },
    { validators: endDateValidator },
  );
  protected readonly endForm = this.fb.group({ terminatedOn: ['', [Validators.required]] });

  private requestSeq = 0;

  constructor() {
    effect(() => {
      this.employeeId();
      untracked(() => {
        this.contracts.set([]);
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
          this.contracts.set(list);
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

  private notBeforeHire(control: AbstractControl): ValidationErrors | null {
    return control.value && control.value < this.hireDate() ? { beforeHire: true } : null;
  }

  // ================================================================= thêm, sửa nháp

  protected openCreate(): void {
    this.editing.set('new');
    this.form.reset({ type: 'PROBATION' });
    this.openDialog(this.editDialog());
  }

  protected openEdit(contract: Contract): void {
    this.editing.set(contract);
    this.form.reset({
      contractNo: contract.contractNo,
      type: contract.type,
      startDate: contract.startDate,
      endDate: contract.endDate ?? '',
      baseSalary: groupThousands(contract.baseSalary),
      insuranceSalary:
        contract.insuranceSalary === null ? '' : groupThousands(contract.insuranceSalary),
      signedDate: contract.signedDate ?? '',
    });
    this.openDialog(this.editDialog());
  }

  /** Rời ô tiền: hiện lại số có dấu chấm ngăn nghìn cho dễ đọc. */
  protected tidyMoney(field: 'baseSalary' | 'insuranceSalary'): void {
    const control = this.form.controls[field];
    const value = parseVnd(control.value);
    if (value !== null) {
      control.setValue(groupThousands(value));
    }
  }

  protected fieldError(field: Field): string | null {
    const control = this.form.controls[field];
    const shown = control.touched || this.submitted();
    const translate = (key: string) =>
      this.transloco.translate(`employees.contracts.validation.${key}`, {
        date: formatDate(this.hireDate()),
      });
    if (shown && control.invalid) {
      const key = Object.keys(control.errors ?? {})[0];
      return translate(key === 'required' ? `${field}Required` : key);
    }
    if (field === 'endDate' && shown && this.form.errors) {
      return translate(Object.keys(this.form.errors)[0]);
    }
    return this.serverFieldErrors()[field] ?? null;
  }

  protected save(): void {
    const editing = this.editing();
    this.submitted.set(true);
    this.form.markAllAsTouched();
    if (!editing || this.form.invalid || this.busy()) {
      return;
    }
    const raw = this.form.getRawValue();
    const data: ContractInput = {
      contractNo: raw.contractNo.trim(),
      type: raw.type,
      startDate: raw.startDate,
      endDate: raw.type === 'INDEFINITE' ? null : raw.endDate,
      baseSalary: parseVnd(raw.baseSalary)!,
      insuranceSalary: parseVnd(raw.insuranceSalary),
      signedDate: raw.signedDate || null,
    };
    this.submit(
      editing === 'new'
        ? this.api.create(this.employeeId(), data)
        : this.api.update(editing.id, data, editing.version),
      editing === 'new' ? 'created' : 'updated',
      this.dialogError.set.bind(this.dialogError),
    );
  }

  // ================================================================= kích hoạt, chấm dứt

  protected activate(contract: Contract): void {
    const message = this.transloco.translate('employees.contracts.confirmActivate', {
      no: contract.contractNo,
    });
    if (!this.busy() && confirm(message)) {
      this.submit(this.api.activate(contract.id, contract.version), 'activated', (m) =>
        this.error.set(m),
      );
    }
  }

  protected openTerminate(contract: Contract): void {
    this.terminating.set(contract);
    this.endForm.reset({ terminatedOn: this.today });
    this.openDialog(this.endDialog());
  }

  /** Sớm nhất là ngày bắt đầu; hợp đồng chưa bắt đầu thì chỉ hủy được trong hôm nay. */
  protected earliestEnd(contract: Contract): string {
    return contract.startDate > this.today ? this.today : contract.startDate;
  }

  protected endDateError(): string | null {
    const contract = this.terminating();
    const value = this.endForm.controls.terminatedOn.value;
    if (!contract || (value && value >= this.earliestEnd(contract) && value <= this.today)) {
      return null;
    }
    return this.transloco.translate('employees.contracts.validation.terminatedOn', {
      from: formatDate(this.earliestEnd(contract)),
      to: formatDate(this.today),
    });
  }

  protected terminate(): void {
    const contract = this.terminating();
    if (!contract || this.endDateError() || this.busy()) {
      return;
    }
    const { terminatedOn } = this.endForm.getRawValue();
    this.submit(
      this.api.terminate(contract.id, terminatedOn, contract.version),
      'terminated',
      this.dialogError.set.bind(this.dialogError),
    );
  }

  protected closeDialogs(): void {
    this.editDialog().nativeElement.close();
    this.endDialog().nativeElement.close();
    this.editing.set(null);
    this.terminating.set(null);
  }

  private openDialog(dialog: ElementRef<HTMLDialogElement>): void {
    this.submitted.set(false);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    dialog.nativeElement.showModal();
  }

  /** Gửi thao tác ghi; xong thì báo `employees.contracts.<done>` và tải lại danh sách. */
  private submit(
    request: Observable<Contract>,
    done: string,
    fail: (message: string) => void,
  ): void {
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    request.subscribe({
      next: (saved) => {
        this.busy.set(false);
        this.closeDialogs();
        this.notice.set(
          this.transloco.translate(`employees.contracts.${done}`, { no: saved.contractNo }),
        );
        this.reload();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        fail(this.errors.describe(err, ERROR_PREFIXES));
        this.serverFieldErrors.set(this.errors.fieldErrors(err));
      },
    });
  }
}
