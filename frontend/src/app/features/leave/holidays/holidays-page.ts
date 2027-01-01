import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { Observable } from 'rxjs';

import { formatDate } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import { Holiday, LEAVE_ERROR_PREFIXES, LeaveApi } from '../leave.api';
import { currentYear, yearOptions } from '../leave.format';

/** LEV-06: ngày lễ theo năm. Lễ âm lịch không tính tự động được nên HR nhập tay. */
@Component({
  selector: 'hrm-holidays-page',
  imports: [ReactiveFormsModule, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', '../leave.scss'],
  templateUrl: './holidays-page.html',
})
export class HolidaysPage {
  private readonly api = inject(LeaveApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('editDialog');

  protected readonly formatDate = formatDate;
  protected readonly years = yearOptions(currentYear());

  protected readonly year = signal(currentYear());
  protected readonly holidays = signal<Holiday[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  protected readonly editing = signal<Holiday | 'new' | null>(null);
  protected readonly dialogError = signal<string | null>(null);
  protected readonly serverFieldErrors = signal<Record<string, string>>({});
  protected readonly form = inject(FormBuilder).nonNullable.group({
    date: ['', Validators.required],
    name: ['', [Validators.required, Validators.maxLength(150)]],
    fixedSolar: false,
  });

  constructor() {
    this.reload();
  }

  protected selectYear(value: string): void {
    this.year.set(Number(value));
    this.error.set(null);
    this.notice.set(null);
    this.reload();
  }

  /** Thứ trong tuần của ngày ISO, tính theo UTC để không lệch vì múi giờ trình duyệt. */
  protected weekday(iso: string): string {
    return this.transloco.translate(`leave.weekdays.${new Date(`${iso}T00:00:00Z`).getUTCDay()}`);
  }

  protected openCreate(): void {
    this.form.reset();
    this.openDialog('new');
  }

  protected openEdit(holiday: Holiday): void {
    this.form.reset({
      date: holiday.date,
      name: holiday.name,
      fixedSolar: holiday.fixedSolar,
    });
    this.openDialog(holiday);
  }

  protected fieldError(field: 'date' | 'name'): string | null {
    const control = this.form.controls[field];
    if (control.invalid && control.touched) {
      const rule = Object.keys(control.errors ?? {})[0];
      return this.transloco.translate(`leave.holidays.validation.${field}.${rule}`);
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
    const input = { ...raw, name: raw.name.trim() };
    const request =
      editing === 'new'
        ? this.api.createHoliday(input)
        : this.api.updateHoliday(editing.id, input, editing.version);
    this.busy.set(true);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    request.subscribe({
      next: (saved) => {
        this.busy.set(false);
        this.closeDialog();
        this.error.set(null);
        this.notice.set(
          this.transloco.translate('leave.holidays.saved', {
            name: saved.name,
            date: formatDate(saved.date),
          }),
        );
        this.reload();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.dialogError.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
        this.serverFieldErrors.set(this.errors.fieldErrors(err));
      },
    });
  }

  protected remove(holiday: Holiday): void {
    const params = { name: holiday.name, date: formatDate(holiday.date) };
    if (confirm(this.transloco.translate('leave.holidays.confirmDelete', params))) {
      this.run(this.api.deleteHoliday(holiday.id), () =>
        this.transloco.translate('leave.holidays.deleted', params),
      );
    }
  }

  protected copy(): void {
    const year = this.year();
    const question = this.transloco.translate('leave.holidays.confirmCopy', {
      year,
      previous: year - 1,
    });
    if (!confirm(question)) {
      return;
    }
    this.run(this.api.copyHolidays(year), (result) => {
      const done = this.transloco.translate('leave.holidays.copied', {
        count: result.copied.length,
        existing: result.existing,
      });
      return result.manual.length === 0
        ? done
        : `${done} ${this.transloco.translate('leave.holidays.manual', { names: result.manual.join('; ') })}`;
    });
  }

  protected closeDialog(): void {
    this.dialog().nativeElement.close();
    this.editing.set(null);
  }

  private openDialog(target: Holiday | 'new'): void {
    this.editing.set(target);
    this.dialogError.set(null);
    this.serverFieldErrors.set({});
    this.dialog().nativeElement.showModal();
  }

  private run<T>(request: Observable<T>, success: (result: T) => string): void {
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    request.subscribe({
      next: (result) => {
        this.busy.set(false);
        this.notice.set(success(result));
        this.reload();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.error.set(this.errors.describe(err, LEAVE_ERROR_PREFIXES));
        this.reload();
      },
    });
  }

  private reload(): void {
    const year = this.year();
    this.loading.set(true);
    this.api.listHolidays(year).subscribe({
      next: (list) => {
        // Bỏ kết quả của năm cũ nếu người dùng đã chọn năm khác
        if (year === this.year()) {
          this.holidays.set(list);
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
