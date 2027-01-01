import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import {
  AbstractControl,
  FormArray,
  FormBuilder,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { forkJoin } from 'rxjs';

import { RbacErrorMessages } from '../rbac.api';
import { ApprovalWorkflowsApi } from './approval-workflows.api';
import {
  APPROVER_TYPES,
  ApprovalWorkflow,
  ApproverOptions,
  ApproverType,
  MAX_STEPS,
  WorkflowStep,
} from './approval-workflows.models';

const NAME_MAX = 150;

type StepForm = FormGroup<{
  approverType: FormControl<ApproverType>;
  roleId: FormControl<number | null>;
  userId: FormControl<number | null>;
}>;

/** Cấp theo vai trò phải chọn vai trò, cấp chỉ định phải chọn tài khoản. */
function targetRequired(group: AbstractControl): ValidationErrors | null {
  const { approverType, roleId, userId } = (group as StepForm).getRawValue();
  if (approverType === 'ROLE' && roleId === null) {
    return { roleRequired: true };
  }
  return approverType === 'USER' && userId === null ? { userRequired: true } : null;
}

/**
 * PLT-06: HR cấu hình luồng phê duyệt cho từng loại đơn, 1–3 cấp. Đổi thứ tự cấp bằng nút Lên/Xuống (dùng được
 * bằng bàn phím); tiêu điểm đi theo cấp vừa chuyển và thay đổi được đọc cho trình đọc màn hình.
 */
@Component({
  selector: 'hrm-approval-workflows-page',
  imports: [ReactiveFormsModule, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', './approval-workflows-page.scss'],
  templateUrl: './approval-workflows-page.html',
})
export class ApprovalWorkflowsPage {
  private readonly api = inject(ApprovalWorkflowsApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly fb = inject(FormBuilder);
  private readonly injector = inject(Injector);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly approverTypes = APPROVER_TYPES;
  protected readonly maxSteps = MAX_STEPS;
  protected readonly nameMax = NAME_MAX;

  protected readonly workflows = signal<ApprovalWorkflow[]>([]);
  protected readonly options = signal<ApproverOptions>({ roles: [], users: [] });
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly savedType = signal<string | null>(null);

  protected readonly editing = signal<ApprovalWorkflow | null>(null);
  protected readonly saving = signal(false);
  protected readonly dialogError = signal<string | null>(null);
  /** Câu đọc cho trình đọc màn hình sau khi thêm, bớt, đổi thứ tự cấp. */
  protected readonly announcement = signal('');

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.pattern(/\S/), Validators.maxLength(NAME_MAX)]],
    active: [true],
    steps: new FormArray<StepForm>([]),
  });

  constructor() {
    forkJoin({ workflows: this.api.list(), options: this.api.approverOptions() }).subscribe({
      next: ({ workflows, options }) => {
        this.workflows.set(workflows);
        this.options.set(options);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(this.errors.describe(err));
        this.loading.set(false);
      },
    });
  }

  protected get steps(): FormArray<StepForm> {
    return this.form.controls.steps;
  }

  protected summary(step: WorkflowStep): string {
    if (step.approverType === 'ROLE' || step.approverType === 'USER') {
      const name = step.approverType === 'ROLE' ? step.roleName : step.userEmail;
      return this.transloco.translate(`approvalConfig.stepSummary.${step.approverType}`, {
        name: name ?? '—',
      });
    }
    return this.transloco.translate(`approvalConfig.approverTypes.${step.approverType}`);
  }

  protected open(workflow: ApprovalWorkflow): void {
    this.editing.set(workflow);
    this.dialogError.set(null);
    this.savedType.set(null);
    this.announcement.set('');
    this.form.reset({
      name:
        workflow.name ??
        this.transloco.translate(`approvalConfig.requestTypes.${workflow.requestType}`),
      active: workflow.configured ? workflow.active : true,
    });
    this.steps.clear();
    for (const step of workflow.steps) {
      this.steps.push(this.toForm(step));
    }
    if (this.steps.length === 0) {
      this.steps.push(this.newStep('DEPARTMENT_HEAD'));
    }
    this.dialog().nativeElement.showModal();
  }

  protected close(): void {
    this.dialog().nativeElement.close();
    this.editing.set(null);
  }

  protected addStep(): void {
    if (this.steps.length >= MAX_STEPS) {
      return;
    }
    this.steps.push(this.newStep('DEPARTMENT_HEAD'));
    this.announce('added', this.steps.length);
    this.focusAfterRender(`step-type-${this.steps.length - 1}`);
  }

  protected removeStep(index: number): void {
    if (this.steps.length <= 1) {
      return;
    }
    this.steps.removeAt(index);
    this.announce('removed', index + 1);
    this.focusAfterRender('step-add');
  }

  protected moveStep(index: number, offset: -1 | 1): void {
    const target = index + offset;
    if (target < 0 || target >= this.steps.length) {
      return;
    }
    const step = this.steps.at(index);
    this.steps.removeAt(index);
    this.steps.insert(target, step);
    this.announce('moved', target + 1);
    // Tới đầu hoặc cuối danh sách thì nút vừa bấm bị vô hiệu, chuyển sang nút còn lại của cùng cấp
    const atEdge = offset === -1 ? target === 0 : target === this.steps.length - 1;
    const direction = (offset === -1) === atEdge ? 'down' : 'up';
    this.focusAfterRender(`step-${direction}-${target}`);
  }

  protected save(): void {
    const workflow = this.editing();
    if (!workflow || this.saving()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.focusAfterRender(null);
      return;
    }
    const { name, active, steps } = this.form.getRawValue();
    this.saving.set(true);
    this.dialogError.set(null);
    this.api
      .save(workflow.requestType, {
        name: name.trim(),
        active,
        steps: steps.map((step, i) => ({
          stepOrder: i + 1,
          approverType: step.approverType,
          roleId: step.approverType === 'ROLE' ? step.roleId : null,
          userId: step.approverType === 'USER' ? step.userId : null,
        })),
        version: workflow.version,
      })
      .subscribe({
        next: (saved) => {
          this.saving.set(false);
          this.workflows.update((list) =>
            list.map((w) => (w.requestType === saved.requestType ? saved : w)),
          );
          this.savedType.set(saved.requestType);
          this.close();
        },
        error: (err: unknown) => {
          this.saving.set(false);
          this.dialogError.set(
            this.errors.describe(err, ['approvalConfig.errors', 'admin.errors']),
          );
        },
      });
  }

  private newStep(approverType: ApproverType): StepForm {
    return new FormGroup(
      {
        approverType: new FormControl(approverType, { nonNullable: true }),
        roleId: new FormControl<number | null>(null),
        userId: new FormControl<number | null>(null),
      },
      { validators: targetRequired },
    );
  }

  /** Vai trò, tài khoản không còn trong danh sách chọn (vd tài khoản bị khóa) thành ô trống kèm báo lỗi ngay. */
  private toForm(step: WorkflowStep): StepForm {
    const form = this.newStep(step.approverType);
    const { roles, users } = this.options();
    form.patchValue({
      roleId: roles.some((r) => r.id === step.roleId) ? step.roleId : null,
      userId: users.some((u) => u.id === step.userId) ? step.userId : null,
    });
    if (form.invalid) {
      form.markAllAsTouched();
    }
    return form;
  }

  private announce(key: 'added' | 'moved' | 'removed', step: number): void {
    this.announcement.set(this.transloco.translate(`approvalConfig.dialog.${key}`, { step }));
  }

  /** @param id phần tử nhận tiêu điểm; null = ô lỗi đầu tiên của form */
  private focusAfterRender(id: string | null): void {
    afterNextRender(
      () => {
        const selector = id === null ? '[aria-invalid="true"]' : `#${id}`;
        this.dialog().nativeElement.querySelector<HTMLElement>(selector)?.focus();
      },
      { injector: this.injector },
    );
  }
}
