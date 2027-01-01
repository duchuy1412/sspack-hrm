import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { LeavePreview, LeaveRequest, LeaveType } from '../leave.api';
import { currentYear } from '../leave.format';
import { leaveBalance, leaveRequest, setUpLeavePage, typeInto } from '../testing-data';
import { MyRequestsPage } from './my-requests-page';

const YEAR = currentYear();
const REQUESTS = '/api/v1/leave-requests';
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
const WEDDING: LeaveType = {
  ...ANNUAL,
  id: 2,
  code: 'WEDDING',
  name: 'Cưới',
  maxDaysPerRequest: 2.5,
};
const OK: LeavePreview = { totalDays: 1, excludedDays: [], deductBalance: true, shortageDays: 0 };

describe('MyRequestsPage (LEV-02)', () => {
  let fixture: ComponentFixture<MyRequestsPage>;
  let host: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    vi.useFakeTimers();
    await setUpLeavePage(MyRequestsPage, 'EMPLOYEE');
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(MyRequestsPage);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    http.expectOne('/api/v1/leave-types?includeInactive=false').flush([ANNUAL, WEDDING]);
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  function flushPage(...rows: LeaveRequest[]) {
    http
      .expectOne(`/api/v1/leave-balances/me?year=${YEAR}`)
      .flush(leaveBalance(YEAR, { availableDays: 10.5, pendingDays: 1.5 }));
    http
      .expectOne(`${REQUESTS}/me?page=0&size=10`)
      .flush({ content: rows, page: 0, size: 10, totalElements: rows.length, totalPages: 1 });
    fixture.detectChanges();
  }

  function button(text: string): HTMLButtonElement {
    return Array.from(host.querySelectorAll('button')).find((b) => b.textContent!.includes(text))!;
  }

  function click(text: string) {
    button(text).click();
    fixture.detectChanges();
  }

  function choose(selector: string, index: number) {
    const select = host.querySelector<HTMLSelectElement>(selector)!;
    select.selectedIndex = index;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  function pickDate(selector: string, value: string) {
    typeInto(host, selector, value);
    fixture.detectChanges();
  }

  /** Chờ hết nhịp nghỉ rồi lấy yêu cầu xem trước. */
  function previewRequest() {
    vi.advanceTimersByTime(300);
    return http.expectOne(`${REQUESTS}/preview`);
  }

  function openForm() {
    flushPage();
    click('Tạo đơn nghỉ');
  }

  it('hiện phép còn lại, khoảng nghỉ có buổi, số ngày dấu phẩy và trạng thái', () => {
    flushPage(leaveRequest(5), leaveRequest(6, { status: 'APPROVED' }));

    expect(host.querySelector('[data-stat="available"] dd')!.textContent).toBe('10,5');
    const row = host.querySelector('tr[data-id="5"]')!;
    expect(row.querySelector('.period')!.textContent).toBe('13/03/2026 (Buổi chiều) – 16/03/2026');
    expect(row.querySelector('.num')!.textContent).toBe('1,5');
    expect(row.textContent).toContain('Chờ duyệt');
    expect(row.textContent).toContain('Gửi lúc 02/03/2026 09:30');
    expect(row.textContent).toContain('Rút đơn');
    expect(host.querySelector('tr[data-id="6"]')!.textContent).not.toContain('Rút đơn');
  });

  it('xem trước tự động: chờ nhịp nghỉ, hủy yêu cầu cũ, giải thích ngày không tính', () => {
    openForm();
    choose('#leave-type', 1);
    pickDate('#leave-start', '2026-03-13');
    expect(host.querySelector<HTMLInputElement>('#leave-end')!.value).toBe('2026-03-13');
    vi.advanceTimersByTime(299);
    http.expectNone(`${REQUESTS}/preview`);

    const first = previewRequest();
    pickDate('#leave-end', '2026-03-18');
    expect(first.cancelled).toBe(true);
    expect(button('Gửi đơn').disabled).toBe(true);

    choose('#leave-start-half', 1);
    const second = previewRequest();
    expect(second.request.body).toEqual({
      leaveTypeId: 1,
      startDate: '2026-03-13',
      startHalf: 'AFTERNOON',
      endDate: '2026-03-18',
      endHalf: 'FULL',
    });
    second.flush({
      ...OK,
      totalDays: 2.5,
      excludedDays: [
        { date: '2026-03-14', reason: 'WEEKEND' },
        { date: '2026-03-15', reason: 'WEEKEND' },
        { date: '2026-03-17', reason: 'HOLIDAY' },
      ],
    });
    fixture.detectChanges();

    const preview = host.querySelector('.preview')!.textContent!;
    expect(preview).toContain('Số ngày nghỉ: 2,5 ngày');
    expect(preview).toContain('Không tính 2 ngày cuối tuần');
    expect(preview).toContain('Không tính ngày lễ: 17/03/2026');
    expect(button('Gửi đơn').disabled).toBe(false);
  });

  it('nửa ngày trong đơn một ngày: hai đầu cùng buổi; đổi sang nhiều ngày thì bỏ buổi sáng ngày đầu', () => {
    openForm();
    choose('#leave-type', 1);
    pickDate('#leave-start', '2026-03-13');
    choose('#leave-start-half', 1);
    const morning = previewRequest();
    expect(morning.request.body).toMatchObject({ startHalf: 'MORNING', endHalf: 'MORNING' });
    morning.flush({ ...OK, totalDays: 0.5 });

    pickDate('#leave-end', '2026-03-16');
    const multi = previewRequest();
    expect(multi.request.body).toMatchObject({ startHalf: 'FULL', endHalf: 'FULL' });
    multi.flush(OK);
  });

  it('vượt quỹ hoặc không có ngày làm việc: báo ngay và khóa nút gửi', () => {
    openForm();
    choose('#leave-type', 1);
    pickDate('#leave-start', '2026-03-13');
    previewRequest().flush({ ...OK, totalDays: 15, shortageDays: 2.5 });
    fixture.detectChanges();
    expect(host.querySelector('.preview .alert')!.textContent).toContain('còn thiếu 2,5 ngày');
    expect(button('Gửi đơn').disabled).toBe(true);

    pickDate('#leave-end', '2026-03-14');
    previewRequest().flush({ ...OK, totalDays: 0 });
    fixture.detectChanges();
    expect(host.querySelector('.preview .alert')!.textContent).toContain('không cần gửi đơn');
    expect(button('Gửi đơn').disabled).toBe(true);
  });

  it('khoảng ngày ngược không hỏi máy chủ; lỗi từ máy chủ hiện trong form', () => {
    openForm();
    choose('#leave-type', 2);
    expect(host.textContent).toContain('Tối đa 2,5 ngày mỗi đơn');
    pickDate('#leave-start', '2026-03-13');
    pickDate('#leave-end', '2026-03-12');
    vi.advanceTimersByTime(300);
    http.expectNone(`${REQUESTS}/preview`);
    expect(host.textContent).toContain('Ngày kết thúc phải sau hoặc trùng ngày bắt đầu');

    pickDate('#leave-end', '2026-03-13');
    previewRequest().flush(
      { code: 'LEAVE_REQUEST_OVERLAP' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(host.querySelector('form .alert')!.textContent).toContain('Bạn đã có đơn nghỉ');
    expect(button('Gửi đơn').disabled).toBe(true);
  });

  it('gửi đơn: khóa nút khi đang gửi, xong thì đóng form, báo và tải lại', () => {
    openForm();
    choose('#leave-type', 1);
    pickDate('#leave-start', '2026-03-13');
    previewRequest().flush(OK);
    typeInto(host, '#leave-reason', '  Việc nhà ');
    fixture.detectChanges();
    click('Gửi đơn');

    const req = http.expectOne({ method: 'POST', url: REQUESTS });
    expect(req.request.body).toMatchObject({ leaveTypeId: 1, reason: 'Việc nhà' });
    expect(button('Đang gửi').disabled).toBe(true);
    req.flush(
      leaveRequest(9, { startHalf: 'FULL', endDate: '2026-03-13', endHalf: 'FULL', totalDays: 1 }),
    );
    fixture.detectChanges();
    flushPage(leaveRequest(9));

    expect(host.querySelector('form')).toBeNull();
    expect(host.querySelector('.notice')!.textContent).toContain(
      'Đã gửi đơn nghỉ 13/03/2026 (1 ngày)',
    );
  });

  it('tiến trình: cấp đã duyệt, đang chờ và ghi chú', () => {
    flushPage(leaveRequest(5));
    click('Tiến trình');
    http.expectOne(`${REQUESTS}/5`).flush({
      request: leaveRequest(5),
      steps: [
        {
          step: 1,
          approverNames: ['Trần Minh Anh'],
          decision: 'APPROVE',
          decidedByName: 'Trần Minh Anh',
          comment: 'Đồng ý',
          decidedAt: '2026-03-02T10:00:00+07:00',
        },
        {
          step: 2,
          approverNames: ['Lê Thu Hà'],
          decision: null,
          decidedByName: null,
          comment: null,
          decidedAt: null,
        },
        {
          step: 3,
          approverNames: [],
          decision: null,
          decidedByName: null,
          comment: null,
          decidedAt: null,
        },
      ],
    });
    fixture.detectChanges();

    const step = (n: number) =>
      host.querySelector(`[data-step="${n}"]`)!.textContent!.replace(/\s+/g, ' ').trim();
    expect(step(1)).toContain('Cấp 1 Đã duyệt');
    expect(step(1)).toContain('Trần Minh Anh 02/03/2026 10:00');
    expect(step(1)).toContain('Ghi chú: Đồng ý');
    expect(step(2)).toContain('Cấp 2 Đang chờ');
    expect(step(2)).toContain('Người duyệt: Lê Thu Hà');
    expect(step(3)).toBe('Cấp 3 Chưa tới lượt');
    expect(host.querySelector('.detail')!.textContent).toContain('Lý do nghỉ: Việc nhà');

    click('Ẩn tiến trình');
    expect(host.querySelector('.detail')).toBeNull();
  });

  it('rút đơn: hỏi trước; đơn vừa được duyệt thì báo lỗi và tải lại', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    flushPage(leaveRequest(5));
    click('Rút đơn');
    http.expectNone(`${REQUESTS}/5/cancel`);

    confirm.mockReturnValue(true);
    click('Rút đơn');
    http
      .expectOne(`${REQUESTS}/5/cancel`)
      .flush({ code: 'APPROVAL_ALREADY_DECIDED' }, { status: 409, statusText: 'Conflict' });
    flushPage(leaveRequest(5, { status: 'APPROVED' }));
    expect(host.querySelector('.alert')!.textContent).toContain('Đơn đã có kết quả');

    click('Tiến trình');
    http
      .expectOne(`${REQUESTS}/5`)
      .flush({ code: 'LEAVE_REQUEST_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
  });
});
