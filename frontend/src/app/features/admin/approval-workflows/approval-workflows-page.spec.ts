import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslocoTestingModule } from '@jsverse/transloco';

import vi_ from '../../../../../public/i18n/vi.json';
import { ApprovalWorkflowsPage } from './approval-workflows-page';
import { ApprovalWorkflow, ApproverOptions } from './approval-workflows.models';

const URL = '/api/v1/approval-workflows';

const LEAVE: ApprovalWorkflow = {
  requestType: 'LEAVE',
  configured: true,
  name: 'Duyệt đơn nghỉ phép',
  active: true,
  steps: [
    {
      stepOrder: 1,
      approverType: 'DEPARTMENT_HEAD',
      roleId: null,
      roleName: null,
      userId: null,
      userEmail: null,
    },
    {
      stepOrder: 2,
      approverType: 'ROLE',
      roleId: 2,
      roleName: 'Nhân sự',
      userId: null,
      userEmail: null,
    },
  ],
  version: 4,
  updatedAt: '2027-01-01T08:00:00+07:00',
};

const REQUISITION: ApprovalWorkflow = {
  requestType: 'REQUISITION',
  configured: false,
  name: null,
  active: false,
  steps: [],
  version: null,
  updatedAt: null,
};

const OPTIONS: ApproverOptions = {
  roles: [
    { id: 1, code: 'ADMIN', name: 'Quản trị hệ thống' },
    { id: 2, code: 'HR', name: 'Nhân sự' },
  ],
  users: [{ id: 7, email: 'giamdoc@sspack.vn' }],
};

describe('ApprovalWorkflowsPage (PLT-06)', () => {
  let fixture: ComponentFixture<ApprovalWorkflowsPage>;
  let host: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    // jsdom chưa hỗ trợ đầy đủ <dialog>
    HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
      this.open = true;
    };
    HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
      this.open = false;
    };
    await TestBed.configureTestingModule({
      imports: [
        ApprovalWorkflowsPage,
        TranslocoTestingModule.forRoot({
          langs: { vi: vi_ },
          translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
          preloadLangs: true,
        }),
      ],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ApprovalWorkflowsPage);
    host = fixture.nativeElement as HTMLElement;
    document.body.appendChild(host);
    fixture.detectChanges();
  });

  afterEach(() => {
    http.verify();
    host.remove();
  });

  async function load(workflows = [LEAVE, REQUISITION]): Promise<void> {
    http.expectOne(URL).flush(workflows);
    http.expectOne(`${URL}/approver-options`).flush(OPTIONS);
    await fixture.whenStable();
  }

  async function openRow(index: number): Promise<void> {
    host.querySelectorAll<HTMLButtonElement>('tbody .link-button')[index].click();
    await fixture.whenStable();
  }

  async function click(id: string): Promise<void> {
    element<HTMLButtonElement>(id).click();
    await fixture.whenStable();
  }

  async function choose(id: string, label: string): Promise<void> {
    const select = element<HTMLSelectElement>(id);
    select.selectedIndex = Array.from(select.options).findIndex(
      (o) => o.textContent?.trim() === label,
    );
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  }

  async function submit(): Promise<void> {
    host.querySelector<HTMLButtonElement>('dialog button[type="submit"]')!.click();
    await fixture.whenStable();
  }

  function element<T extends HTMLElement>(id: string): T {
    const found = host.querySelector<T>(`#${id}`);
    expect(found, id).not.toBeNull();
    return found!;
  }

  function types(): string[] {
    return Array.from(host.querySelectorAll<HTMLSelectElement>('select[id^="step-type-"]')).map(
      (s) => s.value,
    );
  }

  it('liệt kê loại đơn, các cấp duyệt và trạng thái, kể cả loại chưa cấu hình', async () => {
    await load();

    const rows = host.querySelectorAll('tbody tr');
    expect(rows[0].textContent).toContain('Đơn nghỉ phép');
    expect(Array.from(rows[0].querySelectorAll('li')).map((li) => li.textContent?.trim())).toEqual([
      'Trưởng đơn vị',
      'Vai trò: Nhân sự',
    ]);
    expect(rows[0].textContent).toContain('Đang bật');
    expect(rows[1].textContent).toContain('Chưa cấu hình');
  });

  it('lỗi tải: báo lỗi tiếng Việt', async () => {
    http.expectOne(`${URL}/approver-options`);
    http
      .expectOne(URL)
      .flush({ code: 'FORBIDDEN', detail: 'x' }, { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();

    expect(host.querySelector('[role="alert"]')?.textContent).toContain('không có quyền');
  });

  it('đổi thứ tự bằng nút: tiêu điểm đi theo cấp, có câu đọc, lưu đúng thứ tự mới', async () => {
    await load();
    await openRow(0);
    expect(types()).toEqual(['DEPARTMENT_HEAD', 'ROLE']);
    expect(element<HTMLButtonElement>('step-up-0').disabled).toBe(true);

    await click('step-up-1');

    expect(types()).toEqual(['ROLE', 'DEPARTMENT_HEAD']);
    expect(document.activeElement?.id).toBe('step-down-0');
    expect(host.querySelector('[aria-live]')?.textContent).toContain('cấp 1');

    await submit();
    const req = http.expectOne(`${URL}/LEAVE`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      name: 'Duyệt đơn nghỉ phép',
      active: true,
      version: 4,
      steps: [
        { stepOrder: 1, approverType: 'ROLE', roleId: 2, userId: null },
        { stepOrder: 2, approverType: 'DEPARTMENT_HEAD', roleId: null, userId: null },
      ],
    });
    req.flush({ ...LEAVE, name: 'Tên đã lưu', version: 5 });
    await fixture.whenStable();

    expect(host.querySelector('tbody tr')!.textContent).toContain('Tên đã lưu');
    expect(host.querySelector('[role="status"]')?.textContent).toContain('Đơn nghỉ phép');
    expect(host.querySelector('dialog form')).toBeNull();
  });

  it('chuyển cấp giữa danh sách: tiêu điểm giữ ở nút cùng hướng', async () => {
    await load();
    await openRow(0);
    await click('step-add');

    await click('step-up-2');

    expect(document.activeElement?.id).toBe('step-up-1');
  });

  it('thêm tối đa 3 cấp, bớt tối thiểu còn 1 cấp', async () => {
    await load();
    await openRow(0);

    await click('step-add');
    expect(types()).toHaveLength(3);
    expect(document.activeElement?.id).toBe('step-type-2');
    expect(element<HTMLButtonElement>('step-add').disabled).toBe(true);

    await click('step-remove-0');
    expect(types()).toEqual(['ROLE', 'DEPARTMENT_HEAD']);
    expect(document.activeElement?.id).toBe('step-add');
    await click('step-remove-0');
    expect(element<HTMLButtonElement>('step-remove-0').disabled).toBe(true);
  });

  it('cấu hình lần đầu: chọn tài khoản chỉ định, thiếu thì không gửi', async () => {
    await load();
    await openRow(1);
    expect(element<HTMLInputElement>('workflow-name').value).toBe('Yêu cầu tuyển dụng');

    await choose('step-type-0', 'Tài khoản chỉ định');
    await submit();
    http.expectNone(`${URL}/REQUISITION`);
    expect(host.textContent).toContain('Vui lòng chọn tài khoản đang hoạt động');
    expect(document.activeElement?.id).toBe('step-user-0');

    await choose('step-user-0', 'giamdoc@sspack.vn');
    await submit();
    const req = http.expectOne(`${URL}/REQUISITION`);
    expect(req.request.body).toEqual({
      name: 'Yêu cầu tuyển dụng',
      active: true,
      version: null,
      steps: [{ stepOrder: 1, approverType: 'USER', roleId: null, userId: 7 }],
    });
    req.flush(
      { code: 'APPROVAL_STEP_USER_UNKNOWN', step: 1, detail: 'x' },
      { status: 400, statusText: 'Bad Request' },
    );
    await fixture.whenStable();

    expect(host.querySelector('dialog [role="alert"]')?.textContent).toContain(
      'Cấp 1: tài khoản không tồn tại',
    );
  });

  it('tài khoản chỉ định đã bị khóa: báo ngay khi mở để HR chọn lại', async () => {
    await load([
      {
        ...LEAVE,
        steps: [
          { ...LEAVE.steps[0], approverType: 'USER', userId: 99, userEmail: 'dakhoa@sspack.vn' },
        ],
      },
    ]);
    expect(host.querySelector('tbody li')?.textContent).toContain('dakhoa@sspack.vn');

    await openRow(0);

    expect(element('step-user-0').getAttribute('aria-invalid')).toBe('true');
  });
});
