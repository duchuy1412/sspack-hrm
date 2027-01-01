import { AppNotification } from './notifications.api';

/** Dữ liệu mẫu cho các spec của thông báo. */
export function notification(id: number, over: Partial<AppNotification> = {}): AppNotification {
  return {
    id,
    type: 'LEAVE_PENDING',
    title: `Thông báo ${id}`,
    body: null,
    link: '/approvals',
    readAt: null,
    createdAt: '2026-11-09T01:05:00Z',
    ...over,
  };
}
