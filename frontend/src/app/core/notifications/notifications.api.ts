import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

/** Thông báo của người đang đăng nhập (PLT-05), khớp `NotificationController.NotificationResponse`. */
export interface AppNotification {
  id: number;
  type: string;
  title: string;
  body: string | null;
  /** Đường dẫn trong ứng dụng, bắt đầu bằng "/"; null nếu không có trang chi tiết. */
  link: string | null;
  /** null = chưa đọc. */
  readAt: string | null;
  createdAt: string;
}

export const NOTIFICATIONS_API = '/api/v1/notifications';

@Injectable({ providedIn: 'root' })
export class NotificationsApi {
  private readonly http = inject(HttpClient);

  latest(size: number): Observable<AppNotification[]> {
    return this.http
      .get<{ content: AppNotification[] }>(NOTIFICATIONS_API, { params: { page: 0, size } })
      .pipe(map((page) => page.content));
  }

  unreadCount(): Observable<number> {
    return this.http
      .get<{ count: number }>(`${NOTIFICATIONS_API}/unread-count`)
      .pipe(map((res) => res.count));
  }

  markRead(id: number): Observable<void> {
    return this.http.put<void>(`${NOTIFICATIONS_API}/${id}/read`, null);
  }

  markAllRead(): Observable<void> {
    return this.http.put<void>(`${NOTIFICATIONS_API}/read-all`, null);
  }
}
