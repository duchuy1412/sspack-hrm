import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslocoTestingModule } from '@jsverse/transloco';

import vi_ from '../../../../public/i18n/vi.json';
import { DashboardPage } from './dashboard-page';
import { WorkforceStructure, WorkforceTrend } from './dashboard.api';
import { structure, trend } from './testing-data';

describe('DashboardPage (DSH-01, DSH-02)', () => {
  let fixture: ComponentFixture<DashboardPage>;
  let host: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [
        DashboardPage,
        TranslocoTestingModule.forRoot({
          langs: { vi: vi_ },
          translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
          preloadLangs: true,
        }),
      ],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(DashboardPage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  const trendRequest = () => http.expectOne((r) => r.url === '/api/v1/dashboard/workforce-trend');
  const structureRequest = () => http.expectOne('/api/v1/dashboard/workforce-structure');
  const show = (t: WorkforceTrend = trend(), s: WorkforceStructure = structure()) => {
    trendRequest().flush(t);
    structureRequest().flush(s);
    fixture.detectChanges();
  };
  /** Chữ của từng nút, cách nhau một dấu cách (template đã bỏ khoảng trắng giữa các thẻ). */
  const clean = (el: Element | null) => {
    const walker = document.createTreeWalker(el!, NodeFilter.SHOW_TEXT);
    const texts: string[] = [];
    while (walker.nextNode()) {
      texts.push(walker.currentNode.textContent!);
    }
    return texts.join(' ').replace(/\s+/g, ' ').trim();
  };
  const all = (selector: string, root: Element = host) =>
    Array.from(root.querySelectorAll(selector));

  it('báo đang tải, hỏi 12 tháng; thẻ số liệu lấy tháng hiện tại, kèm tháng trước', () => {
    expect(clean(host.querySelector('[role=status]'))).toBe('Đang tải số liệu…');
    const request = trendRequest();
    expect(request.request.params.get('months')).toBe('12');
    request.flush(trend());
    structureRequest().flush(structure());
    fixture.detectChanges();

    expect(all('.tile').map(clean)).toEqual([
      'Tổng nhân viên 25 Tháng trước: 24',
      'Tuyển mới trong tháng 2 Tháng trước: 4',
      'Nghỉ việc trong tháng 1 Tháng trước: 0',
      'Tỷ lệ nghỉ việc trong tháng 4,1% Tháng trước: 0,0%',
    ]);
    expect(host.textContent).toContain('đến ngày 09/11/2026');
    expect(host.querySelector('.notice')).toBeNull();
  });

  it('bảng số liệu thay thế có đủ 12 tháng, mới nhất trước; có chú thích định nghĩa', () => {
    show();
    const rows = all('details tbody tr');
    expect(rows.length).toBe(12);
    expect(all('td', rows[0]).map(clean)).toEqual(['11/2026', '25', '2', '1', '4,1%']);
    expect(clean(rows[11])).toContain('12/2025');
    expect(clean(host.querySelector('.notes'))).toContain('phòng ban hiện tại');
  });

  it('mỗi cơ cấu hiện nhãn, số người, tỷ trọng; nhóm thiếu thông tin có nhãn riêng', () => {
    show();
    const tables = all('hrm-breakdown-table');
    expect(tables.map((t) => clean(t.querySelector('caption')))).toEqual([
      'Phòng ban',
      'Giới tính',
      'Độ tuổi',
      'Thâm niên',
      'Loại hợp đồng',
    ]);
    expect(clean(all('tbody tr', tables[0])[0])).toBe('Xưởng In 12 48,0%');
    expect(clean(all('tbody tr', tables[1])[3])).toBe('Chưa có thông tin 1 4,0%');
    expect(clean(all('tbody tr', tables[2])[1])).toBe('25–34 tuổi 11 44,0%');
    expect(clean(all('tbody tr', tables[4])[3])).toBe('Chưa có hợp đồng hiệu lực 2 8,0%');
    expect(host.textContent).not.toContain('dashboard.');
  });

  it('phím mũi tên đọc từng tháng trên biểu đồ; rời đi thì ẩn', () => {
    show();
    const plot = host.querySelector<HTMLElement>('hrm-trend-chart .plot')!;
    const tooltip = plot.querySelector('.tooltip')!;
    plot.dispatchEvent(new Event('focus'));
    fixture.detectChanges();
    expect(clean(tooltip)).toBe('25 11/2026');
    plot.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    fixture.detectChanges();
    expect(clean(tooltip)).toBe('24 10/2026');
    plot.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
    expect(clean(tooltip)).toBe('');
  });

  it('tỷ lệ null hiện "Chưa đủ số liệu" thay vì 0%; hồ sơ nghỉ thiếu ngày được cảnh báo', () => {
    const t = trend({ unresolvedLeavers: 3 });
    t.months[11] = { ...t.months[11], turnoverRate: null };
    show(t);
    expect(clean(all('.tile')[3])).toContain('Chưa đủ số liệu');
    expect(clean(host.querySelector('.notice'))).toContain('3 hồ sơ');
  });

  it('không có ai trong phạm vi: báo rỗng, không vẽ biểu đồ', () => {
    const months = trend().months.map((m) => ({
      ...m,
      headcount: 0,
      hires: 0,
      leavers: 0,
      turnoverRate: null,
    }));
    show(trend({ months }), structure({ total: 0, byDepartment: [] }));
    expect(clean(host.querySelector('[role=status]'))).toContain('Chưa có nhân viên nào');
    expect(host.querySelector('svg')).toBeNull();
  });

  it('lỗi tải hiện thông báo; Thử lại nạp lại cả hai', () => {
    structureRequest();
    trendRequest().flush({ code: 'FORBIDDEN' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(clean(host.querySelector('[role=alert]'))).toContain('Bạn không có quyền');

    host.querySelector<HTMLButtonElement>('[role=alert] button')!.click();
    show();
    expect(host.querySelector('[role=alert]')).toBeNull();
    expect(all('.tile').length).toBe(4);
  });
});
