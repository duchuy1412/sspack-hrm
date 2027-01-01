import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslocoPipe } from '@jsverse/transloco';

import { formatDate } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import { ContractsApi, EXPIRY_WARNING_DAYS, ExpiringContract } from './contracts.api';

export const EXPIRING_PAGE_SIZE = 5;

/**
 * EMP-02: vùng cảnh báo hợp đồng hết hạn trong 30 ngày, đặt trên danh sách nhân viên cho người có
 * `employee:manage`. Không có hợp đồng nào thì không hiện gì.
 */
@Component({
  selector: 'hrm-expiring-contracts',
  imports: [RouterLink, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', './expiring-contracts.scss'],
  template: `
    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }
    @if (total() > 0) {
      <section class="card warning" aria-labelledby="expiring-title" [attr.aria-busy]="loading()">
        <h2 id="expiring-title" class="subheading">
          {{ 'employees.contracts.expiring.title' | transloco: { count: total(), days } }}
        </h2>
        <ul>
          @for (c of rows(); track c.contractId) {
            <li>
              <a [routerLink]="['/employees', c.employeeId]" [queryParams]="{ tab: 'contracts' }">{{
                c.employeeName
              }}</a>
              <span class="muted">{{ c.employeeCode }} · {{ c.departmentName }}</span>
              <span class="detail">
                {{ 'employees.contracts.types.' + c.type | transloco }},
                {{
                  'employees.contracts.expiring.endsOn' | transloco: { date: formatDate(c.endDate) }
                }}
                <strong>{{
                  (c.daysLeft === 0
                    ? 'employees.contracts.endsToday'
                    : 'employees.contracts.daysLeft'
                  ) | transloco: { days: c.daysLeft }
                }}</strong>
              </span>
            </li>
          }
        </ul>
        @if (hasMore()) {
          <button type="button" class="link-button" [disabled]="loading()" (click)="more()">
            {{ 'employees.contracts.expiring.more' | transloco }}
          </button>
        }
      </section>
    }
  `,
})
export class ExpiringContracts {
  private readonly api = inject(ContractsApi);
  private readonly errors = inject(RbacErrorMessages);

  protected readonly days = EXPIRY_WARNING_DAYS;
  protected readonly formatDate = formatDate;
  protected readonly rows = signal<ExpiringContract[]>([]);
  protected readonly total = signal(0);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly hasMore = computed(() => this.rows().length < this.total());

  private nextPage = 0;

  constructor() {
    this.more();
  }

  protected more(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.expiring(EXPIRY_WARNING_DAYS, this.nextPage, EXPIRING_PAGE_SIZE).subscribe({
      next: (page) => {
        this.nextPage++;
        this.rows.update((rows) => [...rows, ...page.content]);
        this.total.set(page.totalElements);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(this.errors.describe(err, ['employees.contracts.errors', 'admin.errors']));
        this.loading.set(false);
      },
    });
  }
}
