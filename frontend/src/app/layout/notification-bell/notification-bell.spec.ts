import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { TranslocoTestingModule } from '@jsverse/transloco';

import viJson from '../../../../public/i18n/vi.json';
import { FakeAuth } from '../../../testing/fake-auth';
import { AuthService } from '../../core/auth/auth.service';
import { AppNotification, NOTIFICATIONS_API } from '../../core/notifications/notifications.api';
import { notification } from '../../core/notifications/testing-data';
import { NotificationBell, isInternalLink } from './notification-bell';

const COUNT_URL = `${NOTIFICATIONS_API}/unread-count`;

describe('NotificationBell', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<NotificationBell>;
  let host: HTMLElement;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [
        NotificationBell,
        TranslocoTestingModule.forRoot({
          langs: { vi: viJson },
          translocoConfig: { availableLangs: ['vi', 'en'], defaultLang: 'vi' },
          preloadLangs: true,
        }),
      ],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: new FakeAuth().signInAs('EMPLOYEE') },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(NotificationBell);
    fixture.componentRef.setInput('panelId', 'thong-bao');
    host = fixture.nativeElement as HTMLElement;
    document.body.appendChild(host);
    fixture.detectChanges();
  });

  afterEach(() => host.remove());

  const bell = () => host.querySelector<HTMLButtonElement>('.bell')!;
  const panel = () => host.querySelector('.panel');
  const items = () => Array.from(host.querySelectorAll<HTMLButtonElement>('.item'));

  function unread(count: number): void {
    http.match(COUNT_URL).forEach((r) => r.cancelled || r.flush({ count }));
    fixture.detectChanges();
  }

  function openWith(count: number, ...content: AppNotification[]): void {
    unread(count);
    bell().click();
    http.expectOne((r) => r.url === NOTIFICATIONS_API).flush({ content });
    unread(count);
  }

  it('hiện số chưa đọc, đọc được bằng trình đọc màn hình; quá 99 thì rút gọn', () => {
    expect(host.querySelector('.badge')).toBeNull();
    expect(bell().textContent?.trim()).toBe('Thông báo');

    unread(120);
    expect(host.querySelector('.badge')?.textContent).toBe('99+');
    expect(bell().querySelector('.visually-hidden')?.textContent).toBe('Thông báo, 120 chưa đọc');
  });

  it('mở bảng: danh sách gần nhất với giờ Việt Nam, nội dung là chữ thuần', () => {
    openWith(
      1,
      notification(2, { title: '<b>Đơn mới</b>', body: 'Nghỉ 2 ngày' }),
      notification(1, { readAt: '2026-11-09T02:00:00Z' }),
    );

    expect(bell().getAttribute('aria-expanded')).toBe('true');
    expect(bell().getAttribute('aria-controls')).toBe(panel()?.id);
    expect(items()).toHaveLength(2);
    expect(items()[0].querySelector('.item-title')?.textContent).toBe('<b>Đơn mới</b>');
    expect(items()[0].textContent).toContain('Chưa đọc:');
    expect(items()[0].querySelector('time')?.textContent).toBe('09/11/2026 08:05');
    expect(items()[1].textContent).not.toContain('Chưa đọc:');
  });

  it('bấm thông báo: đánh dấu đã đọc, đi tới link và đóng bảng', () => {
    openWith(1, notification(7, { link: '/approvals?tab=leave' }));

    items()[0].click();
    fixture.detectChanges();

    http.expectOne(`${NOTIFICATIONS_API}/7/read`);
    expect(navigate).toHaveBeenCalledWith('/approvals?tab=leave');
    expect(panel()).toBeNull();
    expect(host.querySelector('.badge')).toBeNull();
  });

  it('không có link hoặc link ra ngoài: chỉ đánh dấu đã đọc, không điều hướng', () => {
    openWith(
      2,
      notification(1, { link: null }),
      notification(2, { link: '//example.com/gia-mao' }),
    );

    items().forEach((item) => item.click());
    fixture.detectChanges();

    http.expectOne(`${NOTIFICATIONS_API}/1/read`);
    http.expectOne(`${NOTIFICATIONS_API}/2/read`);
    expect(navigate).not.toHaveBeenCalled();
    expect(panel()).not.toBeNull();
  });

  it('chỉ nhận đường dẫn nội bộ', () => {
    expect(isInternalLink('/leave/5')).toBe(true);
    for (const link of [null, '', 'leave', '//a.vn', '/\\a.vn', 'https://a.vn', 'javascript:x']) {
      expect(isInternalLink(link), String(link)).toBe(false);
    }
  });

  it('đánh dấu tất cả đã đọc; nút biến mất và focus về chuông', () => {
    openWith(2, notification(1), notification(2));
    const button = host.querySelector<HTMLButtonElement>('.mark-all')!;
    button.focus();

    button.click();
    fixture.detectChanges();

    http.expectOne(`${NOTIFICATIONS_API}/read-all`);
    expect(host.querySelector('.mark-all')).toBeNull();
    expect(host.querySelectorAll('.item.unread')).toHaveLength(0);
    expect(document.activeElement).toBe(bell());
    expect(panel()).not.toBeNull();
  });

  it('Escape đóng bảng và trả focus về chuông', () => {
    openWith(1, notification(1));
    items()[0].focus();

    items()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(panel()).toBeNull();
    expect(bell().getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(bell());
  });

  it('bấm ra ngoài hoặc Tab ra ngoài thì đóng; bấm bên trong thì không', () => {
    openWith(1, notification(1));
    panel()!.dispatchEvent(new MouseEvent('click', { bubbles: true, composed: true }));
    fixture.detectChanges();
    expect(panel()).not.toBeNull();

    document.body.click();
    fixture.detectChanges();
    expect(panel()).toBeNull();

    openWith(1, notification(1));
    items()[0].dispatchEvent(
      new FocusEvent('focusout', { bubbles: true, relatedTarget: document.body }),
    );
    fixture.detectChanges();
    expect(panel()).toBeNull();
  });

  it('trạng thái rỗng, lỗi và thử lại', () => {
    unread(0);
    bell().click();
    fixture.detectChanges();
    expect(panel()?.textContent).toContain('Đang tải thông báo');

    http
      .expectOne((r) => r.url === NOTIFICATIONS_API)
      .flush(null, { status: 500, statusText: 'Lỗi' });
    fixture.detectChanges();
    expect(host.querySelector('[role=alert]')?.textContent).toContain('Không tải được thông báo.');

    host.querySelector<HTMLButtonElement>('.retry')!.click();
    http.expectOne((r) => r.url === NOTIFICATIONS_API).flush({ content: [] });
    fixture.detectChanges();
    expect(panel()?.textContent).toContain('Bạn chưa có thông báo nào.');
  });
});
