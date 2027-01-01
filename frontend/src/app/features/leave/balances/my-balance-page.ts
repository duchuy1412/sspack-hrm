import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { TranslocoPipe } from '@jsverse/transloco';

import { formatDate } from '../../../shared/format/date';
import { RbacErrorMessages } from '../../admin/rbac.api';
import { LEAVE_ERROR_PREFIXES, LeaveApi, LeaveBalance } from '../leave.api';
import { currentYear, formatDays, yearOptions } from '../leave.format';

/** Quỹ phép của chính người đang đăng nhập. */
@Component({
  selector: 'hrm-my-balance-page',
  imports: [TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../../shared/ui/page-shared.scss', '../leave.scss'],
  template: `
    <div class="toolbar">
      <div class="field year">
        <label class="field-label" for="my-balance-year">{{ 'leave.year' | transloco }}</label>
        <select id="my-balance-year" (change)="selectYear($any($event.target).value)">
          @for (y of years; track y) {
            <option [value]="y" [selected]="y === year()">{{ y }}</option>
          }
        </select>
      </div>
    </div>
    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }
    @if (loading()) {
      <p class="muted">{{ 'admin.loading' | transloco }}</p>
    }
    @if (balance(); as b) {
      <dl class="stats">
        <div class="card stat main" data-stat="available">
          <dt>{{ 'leave.balances.available' | transloco }}</dt>
          <dd>{{ formatDays(b.availableDays) }}</dd>
          <dd class="muted">
            {{ 'leave.balances.availableAt' | transloco: { date: formatDate(b.availableAt) } }}
          </dd>
        </div>
        <div class="card stat" data-stat="entitled">
          <dt>{{ 'leave.balances.entitled' | transloco }}</dt>
          <dd>{{ formatDays(b.entitledDays) }}</dd>
        </div>
        <div class="card stat" data-stat="carried">
          <dt>{{ 'leave.balances.carried' | transloco }}</dt>
          <dd>{{ formatDays(b.carriedDays) }}</dd>
        </div>
        <div class="card stat" data-stat="used">
          <dt>{{ 'leave.balances.used' | transloco }}</dt>
          <dd>{{ formatDays(b.usedDays) }}</dd>
        </div>
        <div class="card stat" data-stat="pending">
          <dt>{{ 'leave.balances.pending' | transloco }}</dt>
          <dd>{{ formatDays(b.pendingDays) }}</dd>
        </div>
      </dl>
      @if (b.carriedRemainingDays > 0) {
        <p class="notice">
          {{
            (b.availableAt <= b.carryExpireOn!
              ? 'leave.balances.carryNote'
              : 'leave.balances.carryExpired'
            )
              | transloco
                : { days: formatDays(b.carriedRemainingDays), date: formatDate(b.carryExpireOn) }
          }}
        </p>
      }
      @if (b.carriedOutDays > 0) {
        <p class="muted">
          {{
            'leave.balances.carriedOutNote'
              | transloco: { days: formatDays(b.carriedOutDays), year: b.year + 1 }
          }}
        </p>
      }
      @if (!b.opened) {
        <p class="muted">{{ 'leave.balances.projectedNote' | transloco }}</p>
      }
    }
  `,
})
export class MyBalancePage {
  private readonly api = inject(LeaveApi);
  private readonly errors = inject(RbacErrorMessages);

  protected readonly formatDays = formatDays;
  protected readonly formatDate = formatDate;
  protected readonly years = yearOptions(currentYear());

  protected readonly year = signal(currentYear());
  protected readonly balance = signal<LeaveBalance | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.reload();
  }

  protected selectYear(value: string): void {
    this.year.set(Number(value));
    this.reload();
  }

  private reload(): void {
    const year = this.year();
    this.loading.set(true);
    this.error.set(null);
    this.balance.set(null);
    this.api.myBalance(year).subscribe({
      next: (balance) => {
        if (year === this.year()) {
          this.balance.set(balance);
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
