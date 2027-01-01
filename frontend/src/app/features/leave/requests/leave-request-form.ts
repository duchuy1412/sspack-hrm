import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslocoPipe } from '@jsverse/transloco';
import { EMPTY, catchError, map, merge, switchMap, tap, timer } from 'rxjs';

import { formatDate } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import {
  DayPart,
  LEAVE_REQUEST_ERROR_PREFIXES,
  LeaveApi,
  LeavePreview,
  LeaveRequest,
  LeaveRequestQuery,
  LeaveType,
} from '../leave.api';
import { formatDays } from '../leave.format';

const PREVIEW_DELAY_MS = 300;

/** Nhiều ngày phải liên tục: ngày đầu không nghỉ riêng buổi sáng, ngày cuối không nghỉ riêng buổi chiều. */
const ONE_DAY_PARTS: readonly DayPart[] = ['FULL', 'MORNING', 'AFTERNOON'];
const START_PARTS: readonly DayPart[] = ['FULL', 'AFTERNOON'];
const END_PARTS: readonly DayPart[] = ['FULL', 'MORNING'];

/**
 * LEV-02: form tạo đơn. Mỗi lần đổi loại nghỉ hoặc ngày, kết quả cũ bị bỏ ngay (nút gửi khóa lại) và yêu cầu đang
 * chạy bị hủy; sau một nhịp nghỉ mới hỏi lại máy chủ số ngày và quỹ phép.
 */
@Component({
  selector: 'hrm-leave-request-form',
  imports: [ReactiveFormsModule, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', '../leave.scss', './requests.scss'],
  templateUrl: './leave-request-form.html',
})
export class LeaveRequestForm {
  private readonly api = inject(LeaveApi);
  private readonly errors = inject(RbacErrorMessages);

  readonly types = input.required<readonly LeaveType[]>();
  readonly sent = output<LeaveRequest>();
  readonly closed = output<void>();

  protected readonly formatDays = formatDays;
  protected readonly endParts = END_PARTS;

  protected readonly preview = signal<LeavePreview | null>(null);
  protected readonly previewing = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    leaveTypeId: [null as number | null, Validators.required],
    startDate: ['', Validators.required],
    startHalf: 'FULL' as DayPart,
    endDate: ['', Validators.required],
    endHalf: 'FULL' as DayPart,
    reason: ['', Validators.maxLength(1000)],
  });
  private readonly value = toSignal(
    this.form.valueChanges.pipe(map(() => this.form.getRawValue())),
    { initialValue: this.form.getRawValue() },
  );

  protected readonly multiDay = computed(() => this.value().endDate > this.value().startDate);
  protected readonly startParts = computed(() => (this.multiDay() ? START_PARTS : ONE_DAY_PARTS));
  protected readonly rangeInvalid = computed(() => {
    const { startDate, endDate } = this.value();
    return endDate !== '' && endDate < startDate;
  });
  protected readonly selectedType = computed(() =>
    this.types().find((t) => t.id === this.value().leaveTypeId),
  );
  protected readonly weekends = computed(
    () => this.preview()?.excludedDays.filter((d) => d.reason === 'WEEKEND').length ?? 0,
  );
  protected readonly holidays = computed(() =>
    (this.preview()?.excludedDays ?? [])
      .filter((d) => d.reason === 'HOLIDAY')
      .map((d) => formatDate(d.date))
      .join(', '),
  );
  protected readonly canSubmit = computed(() => {
    const preview = this.preview();
    return !this.busy() && !!preview && preview.totalDays > 0 && preview.shortageDays === 0;
  });

  constructor() {
    const c = this.form.controls;
    merge(
      c.leaveTypeId.valueChanges,
      c.startDate.valueChanges,
      c.startHalf.valueChanges,
      c.endDate.valueChanges,
      c.endHalf.valueChanges,
    )
      .pipe(
        tap(() => {
          this.normalize();
          this.preview.set(null);
          this.error.set(null);
          this.previewing.set(this.query() !== null);
        }),
        switchMap(() => timer(PREVIEW_DELAY_MS).pipe(switchMap(() => this.askPreview()))),
        takeUntilDestroyed(),
      )
      .subscribe((preview) => {
        this.preview.set(preview);
        this.previewing.set(false);
      });
  }

  protected invalid(field: 'leaveTypeId' | 'startDate' | 'endDate' | 'reason'): boolean {
    const control = this.form.controls[field];
    return control.invalid && (control.touched || field === 'reason');
  }

  protected submit(): void {
    this.form.markAllAsTouched();
    const query = this.query();
    if (!query || this.form.invalid || !this.canSubmit()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.submitRequest(query, this.form.getRawValue().reason.trim() || null).subscribe({
      next: (request) => {
        this.busy.set(false);
        this.sent.emit(request);
      },
      error: (err: unknown) => {
        this.busy.set(false);
        this.error.set(this.errors.describe(err, LEAVE_REQUEST_ERROR_PREFIXES));
      },
    });
  }

  private askPreview() {
    const query = this.query();
    if (!query) {
      return EMPTY;
    }
    return this.api.previewRequest(query).pipe(
      catchError((err: unknown) => {
        this.previewing.set(false);
        this.error.set(this.errors.describe(err, LEAVE_REQUEST_ERROR_PREFIXES));
        return EMPTY;
      }),
    );
  }

  /** null khi chưa đủ thông tin để hỏi máy chủ. Đơn một ngày: buổi của ngày cuối theo ngày đầu. */
  private query(): LeaveRequestQuery | null {
    const { leaveTypeId, startDate, startHalf, endDate, endHalf } = this.form.getRawValue();
    if (leaveTypeId === null || !startDate || !endDate || endDate < startDate) {
      return null;
    }
    return {
      leaveTypeId,
      startDate,
      startHalf,
      endDate,
      endHalf: startDate === endDate ? startHalf : endHalf,
    };
  }

  /** Điền ngày kết thúc khi còn trống (phần lớn đơn nghỉ một ngày) và bỏ buổi không hợp với khoảng nhiều ngày. */
  private normalize(): void {
    const { startDate, startHalf, endDate } = this.form.getRawValue();
    if (startDate && !endDate) {
      this.form.controls.endDate.setValue(startDate, { emitEvent: false });
    } else if (endDate > startDate && startHalf === 'MORNING') {
      this.form.controls.startHalf.setValue('FULL', { emitEvent: false });
    }
  }
}
