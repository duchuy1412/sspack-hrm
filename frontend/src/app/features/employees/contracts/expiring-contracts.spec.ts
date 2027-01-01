import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslocoTestingModule } from '@jsverse/transloco';

import vi_ from '../../../../../public/i18n/vi.json';
import { expiringContract } from '../testing-data';
import { ExpiringContracts } from './expiring-contracts';

describe('ExpiringContracts (EMP-02)', () => {
  let fixture: ComponentFixture<ExpiringContracts>;
  let host: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [
        ExpiringContracts,
        TranslocoTestingModule.forRoot({
          langs: { vi: vi_ },
          translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
          preloadLangs: true,
        }),
      ],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ExpiringContracts);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  const request = () => http.expectOne((r) => r.url === '/api/v1/contracts/expiring');
  const page = (content: unknown[], totalElements: number) => ({
    content,
    page: 0,
    size: 5,
    totalElements,
    totalPages: Math.ceil(totalElements / 5),
  });
  const clean = (el: Element) => el.textContent!.replace(/\s+/g, ' ').trim();

  it('hỏi 30 ngày tới; hiện tên, loại, ngày dd/MM/yyyy, số ngày còn lại, liên kết tới tab Hợp đồng', () => {
    const req = request();
    expect(req.request.params.get('days')).toBe('30');
    req.flush(page([expiringContract(1, { daysLeft: 0 }), expiringContract(2)], 2));
    fixture.detectChanges();

    expect(clean(host.querySelector('h2')!)).toBe('2 hợp đồng hết hạn trong 30 ngày tới');
    const items = Array.from(host.querySelectorAll('li'));
    expect(clean(items[0])).toContain('Hết hạn hôm nay');
    expect(clean(items[1])).toContain('Xác định thời hạn, kết thúc 21/11/2026. Còn 12 ngày');
    expect(items[1].querySelector('a')!.getAttribute('href')).toBe('/employees/102?tab=contracts');
    expect(host.querySelector('button')).toBeNull();
  });

  it('nhiều hơn một trang: Xem thêm nạp tiếp trang sau', () => {
    request().flush(
      page(
        [1, 2, 3, 4, 5].map((i) => expiringContract(i)),
        6,
      ),
    );
    fixture.detectChanges();
    host.querySelector('button')!.click();
    const next = request();
    expect(next.request.params.get('page')).toBe('1');
    next.flush(page([expiringContract(6)], 6));
    fixture.detectChanges();

    expect(host.querySelectorAll('li').length).toBe(6);
    expect(host.querySelector('button')).toBeNull();
  });

  it('không có hợp đồng nào thì không hiện vùng cảnh báo', () => {
    request().flush(page([], 0));
    fixture.detectChanges();
    expect(host.children.length).toBe(0);
  });

  it('lỗi tải hiện thông báo', () => {
    request().flush({ code: 'FORBIDDEN' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(host.querySelector('.alert')!.textContent).toContain('Bạn không có quyền');
  });
});
