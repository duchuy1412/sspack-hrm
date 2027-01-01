import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { SystemRole } from '../../../../testing/fake-auth';
import { currentYear } from '../leave.format';
import { leaveBalance, setUpLeavePage } from '../testing-data';
import { EmployeeBalancesPage } from './employee-balances-page';
import { MyBalancePage } from './my-balance-page';

const YEAR = currentYear();

describe('MyBalancePage', () => {
  async function open() {
    await setUpLeavePage(MyBalancePage, 'EMPLOYEE');
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(MyBalancePage);
    fixture.detectChanges();
    return { http, fixture, host: fixture.nativeElement as HTMLElement };
  }

  it('hiện số ngày dấu phẩy và hạn dùng phép năm trước', async () => {
    const { http, fixture, host } = await open();
    http.expectOne(`/api/v1/leave-balances/me?year=${YEAR}`).flush(
      leaveBalance(YEAR, {
        carriedDays: 3,
        carriedRemainingDays: 2.5,
        carryExpireOn: `${YEAR}-03-31`,
        usedDays: 0.5,
        availableDays: 14.5,
      }),
    );
    fixture.detectChanges();

    expect(host.querySelector('[data-stat="available"] dd')!.textContent).toBe('14,5');
    expect(host.querySelector('[data-stat="used"] dd')!.textContent).toBe('0,5');
    expect(host.querySelector('.notice')!.textContent).toContain(
      `Còn 2,5 ngày phép năm trước, dùng được đến hết 31/03/${YEAR}`,
    );
    expect(host.textContent).not.toContain('Số tạm tính');
  });

  it('phép năm trước quá hạn và quỹ tạm tính được nói rõ', async () => {
    const { http, fixture, host } = await open();
    http.expectOne(`/api/v1/leave-balances/me?year=${YEAR}`).flush(
      leaveBalance(YEAR, {
        opened: false,
        carriedRemainingDays: 1,
        carryExpireOn: `${YEAR}-03-31`,
        availableAt: `${YEAR}-04-01`,
      }),
    );
    fixture.detectChanges();

    expect(host.querySelector('.notice')!.textContent).toContain('đã hết hạn');
    expect(host.textContent).toContain('Số tạm tính theo chính sách phép');
  });

  it('tài khoản chưa gắn hồ sơ: báo lỗi dễ hiểu', async () => {
    const { http, fixture, host } = await open();
    http
      .expectOne(`/api/v1/leave-balances/me?year=${YEAR}`)
      .flush({ code: 'LEAVE_EMPLOYEE_NOT_LINKED' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();

    expect(host.querySelector('.alert')!.textContent).toContain('chưa gắn với hồ sơ nhân viên');
  });
});

describe('EmployeeBalancesPage', () => {
  async function open(...roles: SystemRole[]) {
    await setUpLeavePage(EmployeeBalancesPage, ...roles);
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(EmployeeBalancesPage);
    const host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    const flush = (year = YEAR, page = 0) => {
      http.expectOne(`/api/v1/leave-balances?year=${year}&page=${page}&size=20`).flush({
        content: [
          {
            employeeId: 7,
            employeeCode: 'SP0011',
            fullName: 'Phạm Văn Đức',
            departmentName: 'Tổ In offset',
            balance: leaveBalance(year, { entitledDays: 13, availableDays: 10.5 }),
          },
        ],
        page,
        size: 20,
        totalElements: 25,
        totalPages: 2,
      });
      fixture.detectChanges();
    };
    flush();
    return { http, fixture, host, flush };
  }

  afterEach(() => vi.restoreAllMocks());

  it('hiện quỹ từng người và phân trang', async () => {
    const { host, flush } = await open('HR');
    const cells = Array.from(host.querySelectorAll('tr[data-id="7"] td'), (td) =>
      td.textContent!.trim(),
    );
    expect(cells[0]).toContain('Phạm Văn Đức');
    expect(cells[2]).toBe('13');
    expect(cells[6]).toBe('10,5');

    host.querySelectorAll<HTMLButtonElement>('.pager button')[1].click();
    flush(YEAR, 1);
    expect(host.querySelector('.pager')!.textContent).toContain('Trang 2/2');
  });

  it('chốt quỹ: xác nhận, gửi năm hiện tại, báo kết quả rồi tải lại', async () => {
    const { http, host, flush } = await open('HR');
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    host.querySelector<HTMLButtonElement>('.btn-primary')!.click();
    const req = http.expectOne('/api/v1/leave-balances/close');
    expect(req.request.body).toEqual({ year: YEAR });
    req.flush({
      year: YEAR,
      employees: 24,
      opened: 24,
      carriedEmployees: 3,
      carriedDays: 7.5,
      withoutPrevious: 2,
    });
    flush();

    const notice = host.querySelector('.notice')!.textContent;
    expect(notice).toContain(
      `tạo 24 quỹ mới, chuyển 7,5 ngày phép năm ${YEAR - 1} cho 3 nhân viên`,
    );
    expect(notice).toContain('2 nhân viên chưa có quỹ');
  });

  it('không có nút chốt ở năm khác và với người không có quyền cấu hình', async () => {
    const { host, flush } = await open('HR');
    const select = host.querySelector<HTMLSelectElement>('#balance-year')!;
    select.value = String(YEAR - 1);
    select.dispatchEvent(new Event('change'));
    flush(YEAR - 1);
    expect(host.querySelector('.btn-primary')).toBeNull();

    TestBed.resetTestingModule();
    const manager = await open('MANAGER');
    expect(manager.host.querySelector('.btn-primary')).toBeNull();
  });
});
