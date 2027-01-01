import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, FormGroup } from '@angular/forms';
import { provideRouter } from '@angular/router';
import { TranslocoTestingModule } from '@jsverse/transloco';
import { vi } from 'vitest';

import vi_ from '../../../../../public/i18n/vi.json';
import { formatDate, todayIso } from '../../../shared/format/date';
import { contract } from '../testing-data';
import { Contract } from './contracts.api';
import { ContractsPanel, endDateValidator, moneyValidator } from './contracts-panel';

const LIST = '/api/v1/employees/11/contracts';

describe('ContractsPanel (EMP-02)', () => {
  let fixture: ComponentFixture<ContractsPanel>;
  let host: HTMLElement;
  let http: HttpTestingController;

  async function open(list: Contract[], canManage = true) {
    HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
      this.open = true;
    };
    HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
      this.open = false;
    };
    await TestBed.configureTestingModule({
      imports: [
        ContractsPanel,
        TranslocoTestingModule.forRoot({
          langs: { vi: vi_ },
          translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
          preloadLangs: true,
        }),
      ],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ContractsPanel);
    fixture.componentRef.setInput('employeeId', 11);
    fixture.componentRef.setInput('hireDate', '2021-08-15');
    fixture.componentRef.setInput('canManage', canManage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    http.expectOne(LIST).flush(list);
    fixture.detectChanges();
  }

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  const clean = (el: Element | null) => el?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  function button(label: string, root: Element = host): HTMLButtonElement {
    return Array.from(root.querySelectorAll('button')).find((b) => clean(b).startsWith(label))!;
  }

  function click(label: string) {
    button(label).click();
    fixture.detectChanges();
  }

  function set(id: string, v: string) {
    const el = host.querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
    el.value = v;
    el.dispatchEvent(new Event(el instanceof HTMLSelectElement ? 'change' : 'input'));
    el.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
  }

  function submit(form: string) {
    host.querySelector(form)!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  const errorOf = (id: string) =>
    clean(host.querySelector(`#${id}`)!.parentElement!.querySelector('.field-error'));

  it('hiện loại, thời hạn dd/MM/yyyy, tiền 18.450.000 ₫, trạng thái và cảnh báo sắp hết hạn', async () => {
    await open([
      contract(1, { daysLeft: 12, insuranceSalary: 12000000, signedDate: '2025-08-10' }),
      contract(2, { type: 'INDEFINITE', endDate: null, daysLeft: null }),
      contract(3, { status: 'TERMINATED', terminatedOn: '2026-01-31', daysLeft: null }),
      contract(4),
    ]);
    const rows = Array.from(host.querySelectorAll('tbody tr')).map(clean);

    expect(rows[0]).toContain('Ký ngày 10/08/2025');
    expect(rows[0]).toContain('15/08/2025 – 14/08/2027');
    const cells = Array.from(host.querySelectorAll('tbody tr')[0].querySelectorAll('td'), clean);
    expect(cells.slice(3, 5)).toEqual(['18.450.000 ₫', '12.000.000 ₫']);
    expect(rows[0]).toContain('Đang hiệu lực');
    expect(rows[0]).toContain('Còn 12 ngày');
    expect(rows[1]).toContain('15/08/2025 – không thời hạn');
    expect(rows[2]).toContain('Chấm dứt ngày 31/01/2026');
    expect(rows[3]).not.toContain('Còn 200 ngày');
  });

  it('nút theo cờ của server: nháp sửa và kích hoạt, đang hiệu lực chấm dứt; người chỉ xem không có nút', async () => {
    const list = [
      contract(1, { status: 'DRAFT', editable: true, terminable: false }),
      contract(2),
      contract(3, { status: 'EXPIRED', terminable: false }),
    ];
    await open(list);
    const labels = Array.from(host.querySelectorAll('.actions')).map((a) =>
      Array.from(a.querySelectorAll('button')).map(clean),
    );
    expect(labels).toEqual([['Sửa HD-1', 'Kích hoạt HD-1'], ['Chấm dứt HD-2'], []]);

    TestBed.resetTestingModule();
    await open(list, false);
    expect(host.querySelectorAll('.card button').length).toBe(0);
    expect(button('Thêm hợp đồng')).toBeUndefined();
  });

  it('thêm: báo lỗi trường bắt buộc và quy tắc ngày, không gọi API khi sai', async () => {
    await open([]);
    expect(clean(host.querySelector('tbody'))).toBe('Chưa có hợp đồng nào.');
    click('Thêm hợp đồng');
    submit('.contract-form');
    expect(errorOf('contract-no')).toBe('Vui lòng nhập số hợp đồng');
    expect(errorOf('contract-start')).toBe('Vui lòng nhập ngày bắt đầu');
    expect(errorOf('contract-end')).toBe('Vui lòng nhập ngày kết thúc');
    expect(errorOf('contract-base')).toBe('Vui lòng nhập lương cơ bản');

    set('contract-start', '2021-08-14');
    set('contract-end', '2021-08-13');
    set('contract-base', '12,5');
    set('contract-signed', '2999-01-01');
    expect(errorOf('contract-start')).toContain('ngày vào làm (15/08/2021)');
    expect(errorOf('contract-end')).toBe('Ngày kết thúc không được trước ngày bắt đầu');
    expect(errorOf('contract-base')).toContain('số đồng nguyên');
    expect(errorOf('contract-signed')).toBe('Ngày ký không được ở tương lai');
  });

  it('thêm hợp đồng không thời hạn: bỏ ngày kết thúc, tiền gửi dạng số, lưu xong tải lại', async () => {
    await open([]);
    click('Thêm hợp đồng');
    set('contract-no', ' HD-9 ');
    set('contract-start', '2026-01-01');
    set('contract-end', '2026-12-31');
    set('contract-type', 'INDEFINITE');
    expect(host.querySelector('#contract-end')).toBeNull();
    set('contract-base', '18450000');
    expect(host.querySelector<HTMLInputElement>('#contract-base')!.value).toBe('18.450.000');
    submit('.contract-form');

    const req = http.expectOne({ method: 'POST', url: LIST });
    expect(req.request.body).toEqual({
      contractNo: 'HD-9',
      type: 'INDEFINITE',
      startDate: '2026-01-01',
      endDate: null,
      baseSalary: 18450000,
      insuranceSalary: null,
      signedDate: null,
    });
    req.flush(contract(9));
    http.expectOne(LIST).flush([contract(9)]);
    fixture.detectChanges();
    expect(clean(host.querySelector('.notice'))).toBe('Đã lưu hợp đồng nháp HD-9.');
    expect(host.querySelector('.contract-form')).toBeNull();
  });

  it('sửa nháp: điền sẵn, gửi kèm phiên bản; lỗi trùng số hiện trong hộp thoại', async () => {
    await open([contract(1, { status: 'DRAFT', editable: true, terminable: false, version: 3 })]);
    click('Sửa');
    expect(host.querySelector<HTMLInputElement>('#contract-base')!.value).toBe('18.450.000');
    submit('.contract-form');
    const req = http.expectOne({ method: 'PUT', url: '/api/v1/contracts/1' });
    expect(req.request.body).toMatchObject({ version: 3, endDate: '2027-08-14' });
    req.flush({ code: 'CONTRACT_NO_EXISTS' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(clean(host.querySelector('.contract-form .alert'))).toBe('Số hợp đồng đã tồn tại.');
  });

  it('kích hoạt: hỏi xác nhận; chồng thời gian thì báo lỗi trên trang', async () => {
    await open([contract(1, { status: 'DRAFT', editable: true, terminable: false })]);
    const ask = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true);
    click('Kích hoạt');
    expect(ask.mock.calls[0][0]).toContain('Kích hoạt hợp đồng HD-1?');

    click('Kích hoạt');
    const req = http.expectOne('/api/v1/contracts/1/activate');
    expect(req.request.body).toEqual({ version: 1 });
    req.flush({ code: 'CONTRACT_OVERLAP' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(clean(host.querySelector('.alert'))).toContain('đã có hợp đồng hiệu lực');
  });

  it('chấm dứt: mặc định hôm nay, chặn ngày ngoài khoảng, gửi ngày và phiên bản', async () => {
    await open([contract(1)]);
    click('Chấm dứt');
    expect(host.querySelector<HTMLInputElement>('#contract-terminated-on')!.value).toBe(todayIso());

    set('contract-terminated-on', '2025-08-14');
    submit('.terminate-form');
    expect(errorOf('contract-terminated-on')).toBe(
      `Chọn ngày từ 15/08/2025 đến ${formatDate(todayIso())}`,
    );

    set('contract-terminated-on', '2025-08-15');
    submit('.terminate-form');
    const req = http.expectOne('/api/v1/contracts/1/terminate');
    expect(req.request.body).toEqual({ terminatedOn: '2025-08-15', version: 1 });
    req.flush(contract(1, { status: 'TERMINATED' }));
    http.expectOne(LIST).flush([]);
    fixture.detectChanges();
    expect(clean(host.querySelector('.notice'))).toBe('Đã chấm dứt hợp đồng HD-1.');
  });

  it('validator: tiền và ngày kết thúc', () => {
    expect(moneyValidator(1)(new FormControl('0'))).toEqual({ money: true });
    expect(moneyValidator(0)(new FormControl('0'))).toBeNull();
    expect(moneyValidator(1)(new FormControl('1.000.000.000.000.000'))).toEqual({ money: true });
    const group = (type: string, startDate: string, endDate: string) =>
      new FormGroup({
        type: new FormControl(type),
        startDate: new FormControl(startDate),
        endDate: new FormControl(endDate),
      });
    expect(endDateValidator(group('INDEFINITE', '2026-01-01', ''))).toBeNull();
    expect(endDateValidator(group('PROBATION', '2026-01-01', '2026-01-01'))).toBeNull();
    expect(endDateValidator(group('PROBATION', '2026-01-02', '2026-01-01'))).toEqual({
      endBeforeStart: true,
    });
  });
});
