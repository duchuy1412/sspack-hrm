import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { Subscription, filter, fromEvent, interval, merge } from 'rxjs';

import { AuthService } from '../auth/auth.service';
import { AppNotification, NotificationsApi } from './notifications.api';

export const REFRESH_INTERVAL_MS = 60_000;
/** Số thông báo gần nhất trong bảng thả xuống. */
export const LATEST_SIZE = 20;

/**
 * Thông báo của phiên hiện tại (PLT-05). Tự làm mới số chưa đọc mỗi phút khi tab đang hiện, khi tab hiện trở lại
 * và khi đổi trang. Gắn với người đang đăng nhập: đăng xuất hoặc đổi tài khoản thì dừng và xóa dữ liệu cũ.
 */
@Injectable({ providedIn: 'root' })
export class NotificationStore {
  private readonly api = inject(NotificationsApi);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);

  private readonly count = signal(0);
  private readonly list = signal<AppNotification[] | null>(null);
  private readonly listFailed = signal(false);

  readonly unreadCount = this.count.asReadonly();
  /** null = chưa tải. */
  readonly items = this.list.asReadonly();
  readonly failed = this.listFailed.asReadonly();

  /** /me được nạp lại sau mỗi lần làm mới token; chỉ khởi động lại khi thật sự đổi người. */
  private readonly userId = computed(() => this.auth.user()?.id ?? null);

  private session: Subscription | null = null;
  private countRequest: Subscription | null = null;
  private listRequest: Subscription | null = null;

  constructor() {
    effect(() => {
      const userId = this.userId();
      untracked(() => {
        this.stop();
        if (userId !== null) {
          this.start();
        }
      });
    });
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  refreshCount(): void {
    if (!this.session) {
      return;
    }
    this.countRequest?.unsubscribe();
    // Lỗi khi làm mới ngầm: giữ số cũ, lần sau thử lại
    this.countRequest = this.api.unreadCount().subscribe({
      next: (count) => {
        const hasNew = count > this.count();
        this.count.set(count);
        // Bảng đang mở (hoặc từng mở): có thông báo mới thì danh sách cũng phải mới theo
        if (hasNew && this.list() !== null) {
          this.loadLatest();
        }
      },
      error: () => undefined,
    });
  }

  loadLatest(): void {
    if (!this.session) {
      return;
    }
    this.listRequest?.unsubscribe();
    this.listFailed.set(false);
    this.listRequest = this.api.latest(LATEST_SIZE).subscribe({
      next: (items) => this.list.set(items),
      error: () => this.listFailed.set(true),
    });
  }

  markRead(item: AppNotification): void {
    if (item.readAt !== null) {
      return;
    }
    this.cancelReads();
    const readAt = new Date().toISOString();
    this.list.update(
      (items) => items?.map((n) => (n.id === item.id ? { ...n, readAt } : n)) ?? null,
    );
    this.count.update((count) => Math.max(0, count - 1));
    this.api.markRead(item.id).subscribe(this.syncAfterWrite());
  }

  markAllRead(): void {
    this.cancelReads();
    const readAt = new Date().toISOString();
    this.list.update(
      (items) => items?.map((n) => (n.readAt === null ? { ...n, readAt } : n)) ?? null,
    );
    this.count.set(0);
    this.api.markAllRead().subscribe(this.syncAfterWrite());
  }

  /** Giao diện đổi trước khi server trả lời; server mới là số đúng, và khi lỗi thì danh sách cần tải lại. */
  private syncAfterWrite() {
    const session = this.session;
    const ifSameSession = (action: () => void) => () => {
      if (session && session === this.session) {
        action();
      }
    };
    return {
      next: ifSameSession(() => this.refreshCount()),
      error: ifSameSession(() => {
        this.refreshCount();
        this.loadLatest();
      }),
    };
  }

  private start(): void {
    const visible = () => !this.document.hidden;
    this.session = merge(
      interval(REFRESH_INTERVAL_MS),
      fromEvent(this.document, 'visibilitychange'),
      this.router.events.pipe(filter((e) => e instanceof NavigationEnd)),
    )
      .pipe(filter(visible))
      .subscribe(() => this.refreshCount());
    this.refreshCount();
  }

  private stop(): void {
    this.session?.unsubscribe();
    this.session = null;
    this.cancelReads();
    this.count.set(0);
    this.list.set(null);
    this.listFailed.set(false);
  }

  /** Câu trả lời của lần đọc gửi trước khi ghi có thể mang trạng thái cũ: bỏ. */
  private cancelReads(): void {
    this.countRequest?.unsubscribe();
    this.listRequest?.unsubscribe();
  }
}
