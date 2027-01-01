import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';
import { TranslocoPipe } from '@jsverse/transloco';

import { NotificationStore } from '../../core/notifications/notification-store';
import { AppNotification } from '../../core/notifications/notifications.api';

/** Chỉ đường dẫn trong ứng dụng: bắt đầu bằng đúng một dấu "/", không phải "//host" hay "/\host". */
export function isInternalLink(link: string | null): link is string {
  return link !== null && /^\/(?![/\\])/.test(link);
}

/**
 * Chuông thông báo (PLT-05): số chưa đọc và bảng thả xuống các thông báo gần nhất. Nút và bảng theo mẫu disclosure:
 * bảng đứng ngay sau nút trong DOM nên Tab đi thẳng vào danh sách; Escape đóng và trả focus về nút.
 */
@Component({
  selector: 'hrm-notification-bell',
  imports: [DatePipe, TranslocoPipe],
  templateUrl: './notification-bell.html',
  styleUrl: './notification-bell.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(keydown.escape)': 'onEscape($event)',
    '(focusout)': 'onFocusOut($event)',
    '(document:click)': 'onDocumentClick($event)',
  },
})
export class NotificationBell {
  private readonly router = inject(Router);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly store = inject(NotificationStore);

  /** Shell có hai chuông (thanh bên và thanh trên của màn hình hẹp): mỗi bảng cần id riêng. */
  readonly panelId = input.required<string>();

  private readonly button = viewChild.required<ElementRef<HTMLButtonElement>>('button');
  protected readonly open = signal(false);
  protected readonly badge = computed(() => {
    const count = this.store.unreadCount();
    return count > 99 ? '99+' : String(count);
  });

  protected toggle(): void {
    this.open.update((open) => !open);
    if (this.open()) {
      this.store.loadLatest();
      this.store.refreshCount();
    }
  }

  protected select(item: AppNotification): void {
    this.store.markRead(item);
    if (isInternalLink(item.link)) {
      this.close();
      void this.router.navigateByUrl(item.link);
    }
  }

  protected markAllRead(): void {
    // Nút biến mất sau khi bấm: đưa focus về chuông để người dùng bàn phím không bị mất chỗ
    this.button().nativeElement.focus();
    this.store.markAllRead();
  }

  protected retry(): void {
    this.button().nativeElement.focus();
    this.store.loadLatest();
  }

  protected onEscape(event: Event): void {
    if (this.open()) {
      event.stopPropagation();
      this.close();
    }
  }

  protected onFocusOut(event: FocusEvent): void {
    // relatedTarget null: bấm vào vùng không nhận focus hoặc chuyển cửa sổ, không phải Tab ra ngoài
    const next = event.relatedTarget as Node | null;
    if (next && !this.host.nativeElement.contains(next)) {
      this.open.set(false);
    }
  }

  protected onDocumentClick(event: Event): void {
    if (this.open() && !event.composedPath().includes(this.host.nativeElement)) {
      this.open.set(false);
    }
  }

  private close(): void {
    this.open.set(false);
    this.button().nativeElement.focus();
  }
}
