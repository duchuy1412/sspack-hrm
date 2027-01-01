import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { forkJoin } from 'rxjs';
import { toSignal } from '@angular/core/rxjs-interop';

import { formatDate } from '../../shared/format/date';
import { groupThousands } from '../../shared/format/money';
import { RbacErrorMessages } from '../admin/rbac.api';
import { BreakdownRow, BreakdownTable } from './breakdown-table';
import { formatMonth, formatPercent } from './chart-math';
import {
  DashboardApi,
  GroupCount,
  TrendMonth,
  WorkforceStructure,
  WorkforceTrend,
} from './dashboard.api';
import { TrendChart, TrendPoint } from './trend-chart';

/** DSH-01, DSH-02: chỉ số, xu hướng 12 tháng và cơ cấu nhân sự trong phạm vi dữ liệu của người xem. */
@Component({
  selector: 'hrm-dashboard-page',
  imports: [BreakdownTable, TranslocoPipe, TrendChart],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../shared/ui/page-shared.scss', './dashboard-page.scss'],
  templateUrl: './dashboard-page.html',
})
export class DashboardPage {
  private readonly api = inject(DashboardApi);
  private readonly errors = inject(RbacErrorMessages);
  private readonly transloco = inject(TranslocoService);
  private readonly lang = toSignal(this.transloco.langChanges$);

  protected readonly formatDate = formatDate;
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly data = signal<{
    trend: WorkforceTrend;
    structure: WorkforceStructure;
  } | null>(null);

  /** Không có nhân viên nào trong phạm vi, cả hiện tại lẫn trong 12 tháng qua. */
  protected readonly empty = computed(() => {
    const data = this.data();
    return (
      data !== null &&
      data.structure.total === 0 &&
      data.trend.unresolvedLeavers === 0 &&
      data.trend.months.every((m) => m.headcount === 0 && m.hires === 0 && m.leavers === 0)
    );
  });

  protected readonly tiles = computed(() => {
    const months = this.data()?.trend.months ?? [];
    const current = months.at(-1);
    const previous = months.at(-2);
    if (!current) {
      return [];
    }
    const count = (key: 'headcount' | 'hires' | 'leavers') => ({
      key,
      value: groupThousands(current[key]),
      previous: previous ? groupThousands(previous[key]) : null,
    });
    return [
      count('headcount'),
      count('hires'),
      count('leavers'),
      {
        key: 'turnoverRate' as const,
        value: this.rate(current.turnoverRate),
        previous: previous ? this.rate(previous.turnoverRate) : null,
      },
    ];
  });

  protected readonly charts = computed(() => {
    const months = this.data()?.trend.months ?? [];
    return {
      headcount: this.points(months, 'headcount'),
      hires: this.points(months, 'hires'),
      leavers: this.points(months, 'leavers'),
      turnoverRate: months.map((m) => ({
        label: formatMonth(m.month),
        value: m.turnoverRate,
        text: this.rate(m.turnoverRate),
      })),
      // Tuyển mới và nghỉ việc dùng chung thang đo để so được với nhau
      movementMax: Math.max(0, ...months.flatMap((m) => [m.hires, m.leavers])),
    };
  });

  /** Mới nhất trước. */
  protected readonly tableRows = computed(() =>
    (this.data()?.trend.months ?? [])
      .map((m) => ({
        month: formatMonth(m.month),
        headcount: groupThousands(m.headcount),
        hires: groupThousands(m.hires),
        leavers: groupThousands(m.leavers),
        turnoverRate: this.rate(m.turnoverRate),
      }))
      .reverse(),
  );

  protected readonly breakdowns = computed(() => {
    this.lang();
    const s = this.data()?.structure;
    if (!s) {
      return [];
    }
    return [
      {
        key: 'department',
        rows: s.byDepartment.map((d) => ({
          key: String(d.departmentId),
          label: d.name,
          employees: d.employees,
        })),
      },
      { key: 'gender', rows: this.groups('gender', s.byGender) },
      { key: 'age', rows: this.groups('age', s.byAge) },
      { key: 'tenure', rows: this.groups('tenure', s.byTenure) },
      { key: 'contractType', rows: this.groups('contractType', s.byContractType) },
    ] satisfies { key: string; rows: BreakdownRow[] }[];
  });

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    forkJoin({ trend: this.api.trend(), structure: this.api.structure() }).subscribe({
      next: (data) => {
        this.data.set(data);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.error.set(this.errors.describe(err));
        this.loading.set(false);
      },
    });
  }

  private points(months: TrendMonth[], key: 'headcount' | 'hires' | 'leavers'): TrendPoint[] {
    return months.map((m) => ({
      label: formatMonth(m.month),
      value: m[key],
      text: groupThousands(m[key]),
    }));
  }

  private rate(value: number | null): string {
    this.lang();
    return value === null ? this.transloco.translate('dashboard.noRate') : formatPercent(value);
  }

  private groups(kind: string, groups: GroupCount[]): BreakdownRow[] {
    return groups.map((g) => ({
      key: g.key,
      label: this.transloco.translate(
        g.key === 'UNKNOWN' && kind !== 'contractType'
          ? 'dashboard.groups.unknown'
          : `dashboard.groups.${kind}.${g.key}`,
      ),
      employees: g.employees,
      unknown: g.key === 'UNKNOWN',
    }));
  }
}
