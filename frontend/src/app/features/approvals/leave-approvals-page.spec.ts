import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { SystemRole } from '../../../testing/fake-auth';
import { leaveRequest, setUpLeavePage, submitDialog, typeInto } from '../leave/testing-data';
import { PendingLeave } from './approvals.api';
import { LeaveApprovalsPage } from './leave-approvals-page';

const API = '/api/v1/leave-requests';
const DUC: PendingLeave = { request: leaveRequest(5), currentStep: 1, totalSteps: 2 };
const SON: PendingLeave = {
  request: leaveRequest(6, { employeeName: 'Trịnh Công Sơn', employeeCode: 'SP0015' }),
  currentStep: 2,
  totalSteps: 2,
};

describe('LeaveApprovalsPage (LEV-03)', () => {
  let fixture: ComponentFixture<LeaveApprovalsPage>;
  let host: HTMLElement;
  let http: HttpTestingController;

  async function open(role: SystemRole, ...items: PendingLeave[]) {
    await setUpLeavePage(LeaveApprovalsPage, role);
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(LeaveApprovalsPage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    if (role !== 'EMPLOYEE') {
      flushPending(...items);
    }
  }

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  function flushPending(...items: PendingLeave[]) {
    http.expectOne(`${API}/pending-approvals`).flush(items);
    fixture.detectChanges();
  }

  function click(text: string, within: Element = host) {
    Array.from(within.querySelectorAll('button'))
      .find((b) => b.textContent!.includes(text))!
      .click();
    fixture.detectChanges();
  }

  const row = (id: number) => host.querySelector(`tr[data-id="${id}"]`)!;

  function conflict(code: string) {
    return [{ code }, { status: 409, statusText: 'Conflict' }] as const;
  }

  it('hiện đơn chờ duyệt đủ thông tin để quyết định', async () => {
    await open('MANAGER', DUC);

    const text = row(5).textContent!;
    for (const part of ['Phạm Văn Đức', 'Phép năm', '13/03/2026 (Buổi chiều)', 'Lý do: Việc nhà']) {
      expect(text).toContain(part);
    }
    expect(row(5).querySelector('.step')!.textContent).toBe('Cấp 1/2');
    expect(row(5).querySelector('.num')!.textContent).toBe('1,5');
  });

  it('duyệt gửi đúng cấp đang hiển thị, khóa nút khi đang gửi, xong thì tải lại', async () => {
    await open('HR', SON);
    click('Duyệt', row(6));

    const req = http.expectOne(`${API}/6/approve`);
    expect(req.request.body).toEqual({ step: 2 });
    expect(Array.from(host.querySelectorAll('button')).every((b) => b.disabled)).toBe(true);
    req.flush({});
    flushPending();

    expect(host.querySelector('.notice')!.textContent).toContain(
      'Đã duyệt đơn nghỉ của Trịnh Công Sơn',
    );
    expect(host.textContent).toContain('Không có đơn nào chờ bạn duyệt');
  });

  it('đơn đã sang cấp khác: báo rõ và tải lại danh sách', async () => {
    await open('MANAGER', DUC);
    click('Duyệt', row(5));
    http.expectOne(`${API}/5/approve`).flush(...conflict('APPROVAL_STEP_CHANGED'));
    flushPending();

    expect(host.querySelector('.alert')!.textContent).toContain('Đơn đã sang cấp duyệt khác');
    expect(row(5)).toBeNull();
  });

  it('từ chối: bắt buộc lý do, khoảng trắng không tính', async () => {
    await open('MANAGER', DUC);
    click('Từ chối', row(5));
    const dialog = host.querySelector('dialog')!;
    expect(dialog.textContent).toContain('Phạm Văn Đức: Phép năm');
    typeInto(host, '#reject-reason', '   ');
    submitDialog(host);
    fixture.detectChanges();
    expect(dialog.textContent).toContain('Vui lòng nhập lý do từ chối');

    typeInto(host, '#reject-reason', ' Trùng lịch giao hàng ');
    submitDialog(host);
    const req = http.expectOne(`${API}/5/reject`);
    expect(req.request.body).toEqual({ step: 1, reason: 'Trùng lịch giao hàng' });
    req.flush({});
    flushPending();

    expect(dialog.open).toBe(false);
    expect(host.querySelector('.notice')!.textContent).toContain('Đã từ chối đơn nghỉ');
  });

  it('từ chối gặp lỗi máy chủ thì giữ hộp thoại và lý do; đơn đã xong thì đóng và tải lại', async () => {
    await open('MANAGER', DUC);
    click('Từ chối', row(5));
    typeInto(host, '#reject-reason', 'Trùng lịch');
    submitDialog(host);
    http.expectOne(`${API}/5/reject`).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(host.querySelector('dialog .alert')).not.toBeNull();
    expect(host.querySelector<HTMLTextAreaElement>('#reject-reason')!.value).toBe('Trùng lịch');

    submitDialog(host);
    http.expectOne(`${API}/5/reject`).flush(...conflict('APPROVAL_ALREADY_DECIDED'));
    flushPending();
    expect(host.querySelector('dialog')!.open).toBe(false);
    expect(host.querySelector('.alert')!.textContent).toContain('đã được rút');
  });

  it('duyệt loạt: gửi cấp của từng đơn và hiện kết quả từng đơn', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    await open('HR', DUC, SON);
    host.querySelector<HTMLInputElement>('thead input')!.click();
    fixture.detectChanges();
    click('Duyệt 2 đơn đã chọn');

    expect(confirm).toHaveBeenCalledWith('Duyệt 2 đơn đã chọn?');
    const req = http.expectOne(`${API}/approve-batch`);
    expect(req.request.body).toEqual({
      items: [
        { id: 5, step: 1 },
        { id: 6, step: 2 },
      ],
    });
    req.flush({
      results: [
        { id: 5, approved: false, errorCode: 'APPROVAL_STEP_CHANGED', errorMessage: 'x' },
        { id: 6, approved: true, errorCode: null, errorMessage: null },
      ],
    });
    flushPending(DUC);

    expect(host.querySelector('.batch')!.textContent).toContain('Đã duyệt 1/2 đơn');
    expect(host.querySelector('[data-result="5"]')!.textContent).toContain(
      'Đơn đã sang cấp duyệt khác',
    );
    expect(host.querySelector('[data-result="6"]')!.textContent).toContain('Trịnh Công Sơn');
    expect(host.textContent).toContain('Duyệt 0 đơn đã chọn');
  });

  it('chọn từng đơn; không xác nhận thì không gửi', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    await open('HR', DUC, SON);
    row(6).querySelector<HTMLInputElement>('input')!.click();
    fixture.detectChanges();
    click('Duyệt 1 đơn đã chọn');
    http.expectNone(`${API}/approve-batch`);
    row(6).querySelector<HTMLInputElement>('input')!.click();
    fixture.detectChanges();
    expect(host.textContent).toContain('Duyệt 0 đơn đã chọn');
  });

  it('người không có quyền duyệt đơn nghỉ: không gọi API', async () => {
    await open('EMPLOYEE');
    expect(host.textContent).toContain('bạn không có quyền duyệt đơn nghỉ');
  });
});
