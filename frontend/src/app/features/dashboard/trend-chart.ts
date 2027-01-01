import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { groupThousands } from '../../shared/format/money';
import { axisTicks } from './chart-math';

export interface TrendPoint {
  /** Tháng dạng `MM/yyyy`. */
  label: string;
  /** null: không có số liệu, khác với 0. */
  value: number | null;
  /** Giá trị đã định dạng, hiện ở chú giải nổi. */
  text: string;
}

const WIDTH = 360;
const HEIGHT = 180;
const LEFT = 34;
const RIGHT = 12;
const TOP = 20;
const BOTTOM = 24;
const MAX_LABELS = 6;
const MAX_COLUMN = 24;
const RADIUS = 4;

/**
 * Biểu đồ một chuỗi số theo tháng, SVG thuần. Di chuột hoặc dùng phím mũi tên để đọc từng tháng; bảng số liệu đầy
 * đủ do trang chứa nó cung cấp.
 */
@Component({
  selector: 'hrm-trend-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './trend-chart.scss',
  template: `
    <h3 class="label" [id]="chartId() + '-title'">{{ heading() }}</h3>
    <div
      class="plot"
      tabindex="0"
      role="group"
      [attr.aria-labelledby]="chartId() + '-title'"
      (focus)="active.set(active() ?? points().length - 1)"
      (blur)="active.set(null)"
      (pointerleave)="active.set(null)"
      (keydown.arrowLeft)="move($event, -1)"
      (keydown.arrowRight)="move($event, 1)"
    >
      <svg [attr.viewBox]="viewBox" aria-hidden="true">
        @for (tick of ticks(); track tick) {
          <line
            class="grid"
            [attr.x1]="left"
            [attr.x2]="right"
            [attr.y1]="y(tick)"
            [attr.y2]="y(tick)"
          />
          <text class="tick" text-anchor="end" [attr.x]="left - 6" [attr.y]="y(tick) + 4">
            {{ groupThousands(tick) }}
          </text>
        }
        @for (mark of marks(); track $index) {
          @if (mark.showLabel) {
            <text class="tick" text-anchor="middle" [attr.x]="mark.x" [attr.y]="labelY">
              {{ mark.shortLabel }}
            </text>
          }
          @if (kind() === 'column' && mark.column) {
            <path
              class="column"
              [class.dim]="active() !== null && active() !== $index"
              [attr.d]="mark.column"
            />
          }
        }
        @if (kind() === 'line') {
          <path class="series" [attr.d]="linePath()" />
          @if (last(); as end) {
            <circle class="dot" r="4" [attr.cx]="end.x" [attr.cy]="end.y" />
            <text class="end-label" text-anchor="end" [attr.x]="end.x + 4" [attr.y]="end.y! - 9">
              {{ end.text }}
            </text>
          }
        }
        @if (current(); as mark) {
          @if (kind() === 'line' && mark.y !== null) {
            <line
              class="crosshair"
              [attr.x1]="mark.x"
              [attr.x2]="mark.x"
              [attr.y1]="top"
              [attr.y2]="bottom"
            />
            <circle class="dot" r="4" [attr.cx]="mark.x" [attr.cy]="mark.y" />
          }
        }
        @for (mark of marks(); track $index) {
          <rect
            class="hit"
            [attr.x]="mark.x - band() / 2"
            [attr.y]="0"
            [attr.width]="band()"
            [attr.height]="height"
            (pointerenter)="active.set($index)"
            (pointerdown)="active.set($index)"
          />
        }
      </svg>
      <div
        class="tooltip"
        role="status"
        [class.shown]="current() !== null"
        [class.flip]="(current()?.x ?? 0) > width / 2"
        [style.left.%]="((current()?.x ?? 0) / width) * 100"
      >
        @if (current(); as mark) {
          <strong>{{ mark.text }}</strong>
          <span>{{ mark.label }}</span>
        }
      </div>
    </div>
  `,
})
export class TrendChart {
  readonly chartId = input.required<string>();
  readonly heading = input.required<string>();
  readonly points = input.required<TrendPoint[]>();
  readonly kind = input<'line' | 'column'>('column');
  /** Giá trị lớn nhất của trục, để hai biểu đồ cạnh nhau dùng chung thang đo. */
  readonly axisMax = input<number | null>(null);

  protected readonly groupThousands = groupThousands;
  protected readonly viewBox = `0 0 ${WIDTH} ${HEIGHT}`;
  protected readonly width = WIDTH;
  protected readonly height = HEIGHT;
  protected readonly left = LEFT;
  protected readonly right = WIDTH - RIGHT;
  protected readonly top = TOP;
  protected readonly bottom = HEIGHT - BOTTOM;
  protected readonly labelY = HEIGHT - 6;

  protected readonly active = signal<number | null>(null);

  protected readonly ticks = computed(() =>
    axisTicks(this.axisMax() ?? Math.max(0, ...this.points().map((p) => p.value ?? 0))),
  );
  protected readonly band = computed(
    () => (WIDTH - LEFT - RIGHT) / Math.max(this.points().length, 1),
  );

  protected readonly marks = computed(() => {
    const points = this.points();
    const every = Math.ceil(points.length / MAX_LABELS);
    return points.map((p, i) => {
      const x = LEFT + this.band() * (i + 0.5);
      return {
        ...p,
        x,
        y: p.value === null ? null : this.y(p.value),
        column: p.value ? this.columnPath(x, this.y(p.value)) : null,
        // Nhãn tính từ tháng cuối để tháng hiện tại luôn có nhãn
        showLabel: (points.length - 1 - i) % every === 0,
        shortLabel: p.label.replace(/\/\d\d(\d\d)$/, '/$1'),
      };
    });
  });
  protected readonly current = computed(() => {
    const index = this.active();
    return index === null ? null : (this.marks()[index] ?? null);
  });
  protected readonly last = computed(
    () =>
      this.marks()
        .filter((m) => m.y !== null)
        .at(-1) ?? null,
  );
  protected readonly linePath = computed(() =>
    this.marks()
      .map((m, i, all) =>
        m.y === null ? '' : `${i === 0 || all[i - 1].y === null ? 'M' : 'L'}${m.x} ${m.y}`,
      )
      .join(''),
  );

  protected y(value: number): number {
    const ticks = this.ticks();
    return this.bottom - (value / ticks[ticks.length - 1]) * (this.bottom - TOP);
  }

  protected move(event: Event, delta: number): void {
    event.preventDefault();
    const last = this.points().length - 1;
    this.active.update((i) => Math.min(Math.max((i ?? last) + delta, 0), last));
  }

  /** Cột vuông ở đáy, bo 4px ở đầu. */
  private columnPath(x: number, y: number): string {
    const half = Math.min(MAX_COLUMN, this.band() * 0.6) / 2;
    const r = Math.min(RADIUS, this.bottom - y, half);
    return (
      `M${x - half} ${this.bottom}V${y + r}Q${x - half} ${y} ${x - half + r} ${y}` +
      `H${x + half - r}Q${x + half} ${y} ${x + half} ${y + r}V${this.bottom}Z`
    );
  }
}
