import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { LeaveType } from '../leave.api';
import { setUpLeavePage, submitDialog, typeInto } from '../testing-data';
import { LeaveTypesPage } from './leave-types-page';

const ANNUAL: LeaveType = {
  id: 1,
  code: 'ANNUAL',
  name: 'Phép năm',
  deductBalance: true,
  paid: true,
  maxDaysPerRequest: null,
  active: true,
  version: 0,
};
const PERSONAL: LeaveType = {
  ...ANNUAL,
  id: 2,
  code: 'PERSONAL_PAID',
  name: 'Việc riêng có lương',
  deductBalance: false,
  maxDaysPerRequest: 2.5,
  version: 3,
};

describe('LeaveTypesPage (LEV-01)', () => {
  let fixture: ComponentFixture<LeaveTypesPage>;
  let host: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    await setUpLeavePage(LeaveTypesPage, 'HR');
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(LeaveTypesPage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    flushList();
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  function flushList() {
    http
      .expectOne('/api/v1/leave-types?includeInactive=true')
      .flush([ANNUAL, PERSONAL, { ...PERSONAL, id: 3, code: 'OLD', active: false }]);
    fixture.detectChanges();
  }

  function row(id: number): HTMLElement {
    return host.querySelector<HTMLElement>(`tr[data-id="${id}"]`)!;
  }

  function click(id: number, index: number) {
    row(id).querySelectorAll<HTMLButtonElement>('button')[index].click();
    fixture.detectChanges();
  }

  it('hiện cờ, số ngày tối đa dấu phẩy; Phép năm không có nút Tắt', () => {
    expect(row(1).textContent).toContain('Không giới hạn');
    expect(row(2).querySelector('.num')!.textContent!.trim()).toBe('2,5');
    expect(row(1).querySelectorAll('button').length).toBe(1);
    expect(row(3).textContent).toContain('Đã tắt');
    expect(row(3).querySelectorAll('button')[1].textContent).toContain('Bật');
  });

  it('thêm: mã in hoa, đọc số ngày có dấu phẩy', () => {
    host.querySelector<HTMLButtonElement>('.btn-primary')!.click();
    fixture.detectChanges();
    typeInto(host, '#type-code', 'wedding');
    typeInto(host, '#type-name', ' Nghỉ cưới ');
    typeInto(host, '#type-max', '3,5');
    submitDialog(host);

    const req = http.expectOne({ method: 'POST', url: '/api/v1/leave-types' });
    expect(req.request.body).toEqual({
      code: 'WEDDING',
      name: 'Nghỉ cưới',
      deductBalance: false,
      paid: true,
      maxDaysPerRequest: 3.5,
    });
    req.flush({ ...PERSONAL, name: 'Nghỉ cưới' });
    flushList();
    expect(host.querySelector('.notice')!.textContent).toContain('Đã thêm loại nghỉ Nghỉ cưới');
  });

  it('thiếu mã hoặc số ngày sai bước 0,5: báo lỗi, không gọi API', () => {
    host.querySelector<HTMLButtonElement>('.btn-primary')!.click();
    fixture.detectChanges();
    typeInto(host, '#type-max', '1,3');
    submitDialog(host);
    fixture.detectChanges();

    const text = host.querySelector('dialog')!.textContent;
    expect(text).toContain('Vui lòng nhập mã loại nghỉ');
    expect(text).toContain('Vui lòng nhập tên loại nghỉ');
    expect(text).toContain('bội của 0,5');
  });

  it('sửa: khóa mã, không gửi mã, gửi kèm version; lỗi loại đã có đơn hiện trong hộp thoại', () => {
    click(2, 0);
    expect(host.querySelector<HTMLInputElement>('#type-code')!.disabled).toBe(true);
    typeInto(host, '#type-max', '');
    submitDialog(host);

    const req = http.expectOne({ method: 'PUT', url: '/api/v1/leave-types/2' });
    expect(req.request.body).toEqual({
      name: 'Việc riêng có lương',
      deductBalance: false,
      paid: true,
      maxDaysPerRequest: null,
      version: 3,
    });
    req.flush({ code: 'LEAVE_TYPE_IN_USE' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(host.querySelector('dialog .alert')!.textContent).toContain('Loại nghỉ đã có đơn');
  });

  it('Phép năm: khóa cờ trừ quỹ phép nhưng vẫn gửi giá trị đang có', () => {
    click(1, 0);
    expect(
      host.querySelector<HTMLInputElement>('input[formControlName="deductBalance"]')!.disabled,
    ).toBe(true);
    submitDialog(host);
    const req = http.expectOne('/api/v1/leave-types/1');
    expect(req.request.body.deductBalance).toBe(true);
    req.flush(ANNUAL);
    flushList();
  });

  it('tắt: hỏi xác nhận rồi gửi trạng thái và version', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    click(2, 1);
    http.expectNone('/api/v1/leave-types/2/status');

    confirm.mockReturnValue(true);
    click(2, 1);
    const req = http.expectOne('/api/v1/leave-types/2/status');
    expect(req.request.body).toEqual({ active: false, version: 3 });
    req.flush({ ...PERSONAL, active: false });
    flushList();
    expect(host.querySelector('.notice')!.textContent).toContain('Đã tắt loại nghỉ');
  });
});
