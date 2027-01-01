import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { FakeAuth } from '../../../testing/fake-auth';
import { AuthService } from '../auth/auth.service';
import { NotificationStore, REFRESH_INTERVAL_MS } from './notification-store';
import { NOTIFICATIONS_API } from './notifications.api';
import { notification } from './testing-data';

const COUNT_URL = `${NOTIFICATIONS_API}/unread-count`;

@Component({ template: '' })
class Blank {}

describe('NotificationStore', () => {
  let auth: FakeAuth;
  let http: HttpTestingController;
  let store: NotificationStore;
  let hidden: boolean;

  beforeEach(() => {
    vi.useFakeTimers();
    hidden = false;
    vi.spyOn(document, 'hidden', 'get').mockImplementation(() => hidden);
    auth = new FakeAuth().signInAs('EMPLOYEE');
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'leave', component: Blank }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(NotificationStore);
    TestBed.tick();
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  const flushCount = (count: number) => http.expectOne(COUNT_URL).flush({ count });
  const flushList = (...items: ReturnType<typeof notification>[]) =>
    http.expectOne((r) => r.url === NOTIFICATIONS_API).flush({ content: items });

  it('tải số chưa đọc ngay khi có phiên và lặp lại mỗi phút', () => {
    flushCount(2);
    expect(store.unreadCount()).toBe(2);

    vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
    flushCount(5);
    expect(store.unreadCount()).toBe(5);
  });

  it('tab ẩn thì không gọi; hiện lại thì làm mới ngay', () => {
    flushCount(0);
    hidden = true;
    vi.advanceTimersByTime(REFRESH_INTERVAL_MS * 3);
    http.expectNone(COUNT_URL);

    hidden = false;
    document.dispatchEvent(new Event('visibilitychange'));
    flushCount(1);
    expect(store.unreadCount()).toBe(1);
  });

  it('làm mới khi đổi trang', async () => {
    flushCount(0);
    await TestBed.inject(Router).navigateByUrl('/leave');
    flushCount(4);
    expect(store.unreadCount()).toBe(4);
  });

  it('đăng xuất: dừng làm mới, hủy request đang chờ, xóa dữ liệu của người cũ', () => {
    flushCount(3);
    store.loadLatest();
    flushList(notification(1));
    store.refreshCount();
    const pending = http.expectOne(COUNT_URL);

    auth.signOut();
    TestBed.tick();

    expect(pending.cancelled).toBe(true);
    expect(store.unreadCount()).toBe(0);
    expect(store.items()).toBeNull();
    vi.advanceTimersByTime(REFRESH_INTERVAL_MS * 2);
    document.dispatchEvent(new Event('visibilitychange'));
    http.expectNone(COUNT_URL);
  });

  it('nạp lại /me của cùng một người không khởi động lại việc làm mới', () => {
    flushCount(3);
    auth.signInAs('EMPLOYEE', 'MANAGER');
    TestBed.tick();
    http.expectNone(COUNT_URL);
    expect(store.unreadCount()).toBe(3);
  });

  it('lỗi khi làm mới ngầm giữ số cũ và vẫn tiếp tục', () => {
    flushCount(3);
    vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
    http.expectOne(COUNT_URL).flush(null, { status: 500, statusText: 'Lỗi' });
    expect(store.unreadCount()).toBe(3);

    vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
    flushCount(1);
    expect(store.unreadCount()).toBe(1);
  });

  it('có thông báo mới thì danh sách đã tải cũng được tải lại', () => {
    flushCount(1);
    store.loadLatest();
    flushList(notification(1));

    vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
    flushCount(2);
    flushList(notification(2), notification(1));
    expect(store.items()?.map((n) => n.id)).toEqual([2, 1]);
  });

  it('đánh dấu đã đọc: đổi ngay, bỏ câu trả lời cũ, rồi đồng bộ với server', () => {
    flushCount(2);
    store.loadLatest();
    flushList(notification(1), notification(2));
    store.refreshCount();
    const stale = http.expectOne(COUNT_URL);

    store.markRead(store.items()![0]);

    expect(stale.cancelled).toBe(true);
    expect(store.unreadCount()).toBe(1);
    expect(store.items()![0].readAt).not.toBeNull();
    const put = http.expectOne(`${NOTIFICATIONS_API}/1/read`);
    expect(put.request.method).toBe('PUT');
    put.flush(null);
    flushCount(1);

    store.markRead(store.items()![0]);
    http.expectNone(`${NOTIFICATIONS_API}/1/read`);
  });

  it('đánh dấu tất cả lỗi: lấy lại trạng thái thật', () => {
    flushCount(1);
    store.loadLatest();
    flushList(notification(1));

    store.markAllRead();
    expect(store.unreadCount()).toBe(0);
    http.expectOne(`${NOTIFICATIONS_API}/read-all`).flush(null, { status: 500, statusText: 'Lỗi' });
    flushList(notification(1));
    flushCount(1);
    // số tăng trở lại nên danh sách được tải lại lần nữa
    flushList(notification(1));

    expect(store.unreadCount()).toBe(1);
    expect(store.items()![0].readAt).toBeNull();
  });
});
