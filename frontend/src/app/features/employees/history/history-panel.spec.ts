import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslocoTestingModule } from '@jsverse/transloco';

import vi_ from '../../../../../public/i18n/vi.json';
import { todayIso } from '../../../shared/format/date';
import { Employee } from '../employees.api';
import { departmentOptions } from '../list/employees-page';
import { DEPARTMENTS, POSITIONS, employee, historyEntry } from '../testing-data';
import { HistoryPanel } from './history-panel';
import { EmploymentHistory } from './history.api';

const URL = '/api/v1/employees/11/employment-histories';

describe('HistoryPanel (EMP-03)', () => {
  let fixture: ComponentFixture<HistoryPanel>;
  let host: HTMLElement;
  let http: HttpTestingController;
  let recorded: number;

  async function open(list: EmploymentHistory[], who: Employee = employee()) {
    HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
      this.open = true;
    };
    HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
      this.open = false;
    };
    await TestBed.configureTestingModule({
      imports: [
        HistoryPanel,
        TranslocoTestingModule.forRoot({
          langs: { vi: vi_ },
          translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
          preloadLangs: true,
        }),
      ],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(HistoryPanel);
    fixture.componentRef.setInput('employee', who);
    fixture.componentRef.setInput('departments', departmentOptions(DEPARTMENTS));
    fixture.componentRef.setInput('positions', POSITIONS);
    recorded = 0;
    fixture.componentInstance.recorded.subscribe(() => recorded++);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    http.expectOne(URL).flush(list);
    fixture.detectChanges();
  }

  afterEach(() => http.verify());

  const clean = (el: Element | null) => el?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  function openForm() {
    host.querySelector<HTMLButtonElement>('.toolbar .btn-primary')!.click();
    fixture.detectChanges();
  }

  function set(id: string, v: string) {
    const el = host.querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
    el.value = v;
    el.dispatchEvent(new Event(el instanceof HTMLSelectElement ? 'change' : 'input'));
    el.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
  }

  function submit() {
    host.querySelector('.history-form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  const errorOf = (id: string) =>
    clean(host.querySelector(`#${id}`)!.parentElement!.querySelector('.field-error'));

  it('dòng thời gian: ngày dd/MM/yyyy, giá trị mới, số quyết định, ghi chú; dòng lương dẫn sang hợp đồng', async () => {
    await open([
      historyEntry(3, { type: 'SALARY_CHANGE', departmentId: null, departmentName: null }),
      historyEntry(2, {
        type: 'PROMOTION',
        positionId: 12,
        positionName: 'Chức danh cũ',
        decisionNo: 'QĐ-7',
        note: 'Bổ nhiệm lại',
      }),
      historyEntry(1, { type: 'HIRE', effectiveDate: '2021-08-15', departmentId: null }),
    ]);
    const rows = Array.from(host.querySelectorAll('.timeline li'));
    const parts = (row: Element) =>
      Array.from(row.querySelectorAll('time, .event, dt, dd, .entry > p:not(.event)'), clean);
    expect(parts(rows[0])).toEqual([
      '01/03/2023',
      'Điều chỉnh lương',
      'Mức lương nằm ở hợp đồng. Xem hợp đồng',
    ]);
    expect(rows[0].querySelector('a')!.getAttribute('href')).toBe('/employees/11?tab=contracts');
    expect(parts(rows[1])).toEqual([
      '01/03/2023',
      'Bổ nhiệm',
      'Chức danh',
      'Chức danh cũ',
      'Phòng ban',
      'Xưởng In',
      'Bổ nhiệm lại',
      'Quyết định số QĐ-7',
    ]);
    expect(parts(rows[2])).toEqual(['15/08/2021', 'Vào làm']);
  });

  it('chỉ nhân sự ghi được, và không ghi cho người đã nghỉ việc', async () => {
    await open([], employee({ editable: false }));
    expect(host.querySelector('.toolbar button')).toBeNull();
    expect(clean(host.querySelector('.panel'))).toBe('Chưa có sự kiện nào.');

    TestBed.resetTestingModule();
    await open([], employee({ status: 'RESIGNED' }));
    expect(host.querySelector('.toolbar button')).toBeNull();
  });

  it('điều chuyển: bắt buộc phòng ban, chặn ngày tương lai và trước ngày vào làm', async () => {
    await open([]);
    openForm();
    expect(host.querySelector<HTMLInputElement>('#history-date')!.value).toBe(todayIso());
    expect(host.querySelector('#history-position')).toBeNull();
    submit();
    expect(errorOf('history-department')).toBe('Vui lòng chọn phòng ban mới');
    set('history-date', '2999-01-01');
    expect(errorOf('history-date')).toBe('Chưa hỗ trợ ngày hiệu lực trong tương lai');
    set('history-date', '2021-08-14');
    expect(errorOf('history-date')).toContain('ngày vào làm (15/08/2021)');
    set('history-decision', 'x'.repeat(51));
    expect(errorOf('history-decision')).toBe('Số quyết định tối đa 50 ký tự');
    submit();
  });

  it('bổ nhiệm: bắt buộc chức danh, phòng ban tùy chọn; gửi kèm phiên bản; báo trang cha tải lại hồ sơ', async () => {
    await open([]);
    openForm();
    set('history-type', 'PROMOTION');
    submit();
    expect(errorOf('history-position')).toBe('Vui lòng chọn chức danh mới');
    expect(errorOf('history-department')).toBe('');
    set('history-position', '11');
    set('history-date', '2023-03-01');
    set('history-decision', ' QĐ-9 ');
    submit();

    const req = http.expectOne({ method: 'POST', url: URL });
    expect(req.request.body).toEqual({
      type: 'PROMOTION',
      effectiveDate: '2023-03-01',
      departmentId: null,
      positionId: 11,
      decisionNo: 'QĐ-9',
      note: null,
      version: 2,
    });
    req.flush({ entry: historyEntry(5), profileUpdated: false });
    http.expectOne(URL).flush([historyEntry(5)]);
    fixture.detectChanges();
    expect(clean(host.querySelector('.notice'))).toContain('hiện tại của hồ sơ không đổi');
    expect(host.querySelector('.history-form')).toBeNull();
    expect(recorded).toBe(1);
  });

  it('điều chỉnh lương: không có ô tiền hay phòng ban, bỏ giá trị đã chọn trước đó, nhắc lập hợp đồng', async () => {
    await open([]);
    openForm();
    set('history-department', '1');
    set('history-type', 'SALARY_CHANGE');
    expect(host.querySelector('#history-department')).toBeNull();
    expect(clean(host.querySelector('.type-hint'))).toContain('không nhập số tiền');
    submit();
    const req = http.expectOne({ method: 'POST', url: URL });
    expect(req.request.body).toMatchObject({ type: 'SALARY_CHANGE', departmentId: null });
    req.flush({ entry: historyEntry(5), profileUpdated: false });
    http.expectOne(URL).flush([]);
    fixture.detectChanges();
    expect(clean(host.querySelector('.notice'))).toContain('lập hợp đồng với mức lương mới');
  });

  it('lỗi từ server hiện trong hộp thoại, giữ nội dung đã nhập', async () => {
    await open([]);
    openForm();
    set('history-department', '3');
    submit();
    http
      .expectOne({ method: 'POST', url: URL })
      .flush({ code: 'EMPLOYEE_DEPARTMENT_INACTIVE' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(clean(host.querySelector('.history-form .alert'))).toContain('đã ngừng hoạt động');
    expect(host.querySelector<HTMLSelectElement>('#history-department')!.value).toBe('3');
    expect(recorded).toBe(0);
  });

  it('lỗi tải danh sách: báo lỗi, không hiện "chưa có sự kiện"', async () => {
    await open([historyEntry(1)]);
    fixture.componentRef.setInput('employee', employee({ id: 12 }));
    fixture.detectChanges();
    http
      .expectOne('/api/v1/employees/12/employment-histories')
      .flush({ code: 'EMPLOYEE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(clean(host.querySelector('.alert'))).toContain('Không tìm thấy nhân viên');
    expect(clean(host.querySelector('.panel'))).toBe('');
  });
});
