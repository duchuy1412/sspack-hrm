import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TranslocoPipe } from '@jsverse/transloco';

import { groupThousands } from '../../shared/format/money';
import { formatPercent } from './chart-math';

export interface BreakdownRow {
  key: string;
  label: string;
  employees: number;
  /** Nhóm chưa có thông tin: thanh màu xám để không lẫn với nhóm thật. */
  unknown?: boolean;
}

/** Cơ cấu nhân sự (DSH-02): biểu đồ thanh ngang đặt ngay trong bảng, nên trình đọc màn hình đọc được đủ số. */
@Component({
  selector: 'hrm-breakdown-table',
  imports: [TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './breakdown-table.scss',
  template: `
    <table>
      <caption class="subheading">
        {{
          heading()
        }}
      </caption>
      <thead class="visually-hidden">
        <tr>
          <th scope="col">{{ 'dashboard.structure.group' | transloco }}</th>
          <th scope="col">{{ 'dashboard.structure.employees' | transloco }}</th>
          <th scope="col">{{ 'dashboard.structure.share' | transloco }}</th>
        </tr>
      </thead>
      <tbody>
        @for (row of view(); track row.key) {
          <tr>
            <th scope="row">
              {{ row.label }}
              <span class="track" aria-hidden="true">
                <span class="bar" [class.unknown]="row.unknown" [style.width.%]="row.width"></span>
              </span>
            </th>
            <td class="count">{{ row.count }}</td>
            <td class="share">{{ row.share }}</td>
          </tr>
        }
      </tbody>
    </table>
  `,
})
export class BreakdownTable {
  readonly heading = input.required<string>();
  readonly rows = input.required<BreakdownRow[]>();

  protected readonly view = computed(() => {
    const rows = this.rows();
    const total = rows.reduce((sum, r) => sum + r.employees, 0);
    const max = Math.max(1, ...rows.map((r) => r.employees));
    return rows.map((r) => ({
      ...r,
      count: groupThousands(r.employees),
      width: (r.employees / max) * 100,
      share: formatPercent(total === 0 ? 0 : (r.employees / total) * 100),
    }));
  });
}
