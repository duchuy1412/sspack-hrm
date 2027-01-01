import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { Holiday } from '../leave.api';
import { currentYear } from '../leave.format';
import { setUpLeavePage, submitDialog, typeInto } from '../testing-data';
import { HolidaysPage } from './holidays-page';

const YEAR = currentYear();
const NATIONAL: Holiday = {
  id: 1,
  date: '2026-09-02',
  name: 'Quốc khánh',
  fixedSolar: true,
  version: 0,
};

describe('HolidaysPage (LEV-06)', () => {
  let fixture: ComponentFixture<HolidaysPage>;
  let host: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    await setUpLeavePage(HolidaysPage, 'HR');
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(HolidaysPage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    flushList(YEAR, [NATIONAL]);
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  function flushList(year = YEAR, list: Holiday[] = [NATIONAL]) {
    http.expectOne(`/api/v1/holidays?year=${year}`).flush(list);
    fixture.detectChanges();
  }

  function button(text: string): HTMLButtonElement {
    return Array.from(host.querySelectorAll('button')).find((b) => b.textContent!.includes(text))!;
  }

  it('hiện ngày dd/MM/yyyy kèm thứ và nói rõ lễ âm lịch phải nhập tay', () => {
    const row = host.querySelector('tr[data-id="1"]')!;
    expect(row.querySelector('.date')!.textContent).toBe('02/09/2026');
    expect(row.textContent).toContain('Thứ Tư');
    expect(host.querySelector('.intro')!.textContent).toContain(
      'Tết Nguyên đán, Giỗ Tổ Hùng Vương (theo âm lịch)',
    );
  });

  it('đổi năm thì tải danh mục của năm đó', () => {
    const select = host.querySelector<HTMLSelectElement>('#holiday-year')!;
    select.value = String(YEAR - 1);
    select.dispatchEvent(new Event('change'));
    flushList(YEAR - 1, []);

    expect(host.querySelector('tbody')!.textContent).toContain('Năm này chưa có ngày lễ nào');
  });

  it('thêm ngày lễ; trùng ngày thì báo lỗi trong hộp thoại', () => {
    button('Thêm ngày lễ').click();
    fixture.detectChanges();
    submitDialog(host);
    fixture.detectChanges();
    expect(host.querySelector('dialog')!.textContent).toContain('Vui lòng chọn ngày');

    typeInto(host, '#holiday-date', '2026-04-30');
    typeInto(host, '#holiday-name', 'Giải phóng miền Nam');
    host.querySelector<HTMLInputElement>('dialog input[type="checkbox"]')!.click();
    submitDialog(host);
    const req = http.expectOne({ method: 'POST', url: '/api/v1/holidays' });
    expect(req.request.body).toEqual({
      date: '2026-04-30',
      name: 'Giải phóng miền Nam',
      fixedSolar: true,
    });
    req.flush({ code: 'HOLIDAY_DATE_EXISTS' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(host.querySelector('dialog .alert')!.textContent).toContain('đã có trong danh mục');
  });

  it('sửa gửi kèm version', () => {
    button('Sửa').click();
    fixture.detectChanges();
    typeInto(host, '#holiday-name', 'Quốc khánh 2/9');
    submitDialog(host);
    const req = http.expectOne({ method: 'PUT', url: '/api/v1/holidays/1' });
    expect(req.request.body).toEqual({
      date: '2026-09-02',
      name: 'Quốc khánh 2/9',
      fixedSolar: true,
      version: 0,
    });
    req.flush({ ...NATIONAL, name: 'Quốc khánh 2/9' });
    flushList();
  });

  it('sao chép từ năm trước: báo số ngày và tên các ngày phải nhập tay', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    button(`Sao chép từ năm ${YEAR - 1}`).click();
    const req = http.expectOne('/api/v1/holidays/copy');
    expect(req.request.body).toEqual({ year: YEAR });
    req.flush({ copied: [NATIONAL], existing: 2, manual: ['Mùng 1 Tết', 'Giỗ Tổ'] });
    flushList();

    expect(host.querySelector('.notice')!.textContent).toContain(
      'Đã sao chép 1 ngày, 2 ngày đã có sẵn. Cần nhập tay: Mùng 1 Tết; Giỗ Tổ.',
    );
  });

  it('xóa: hỏi xác nhận trước', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    button('Xóa').click();
    http.expectNone('/api/v1/holidays/1');

    confirm.mockReturnValue(true);
    button('Xóa').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/holidays/1' }).flush(null);
    flushList(YEAR, []);
    expect(host.querySelector('.notice')!.textContent).toContain('Đã xóa ngày lễ Quốc khánh');
  });
});
