package vn.sspack.hrm.platform.api.notification;

import java.time.OffsetDateTime;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.platform.application.notification.NotificationInboxService;
import vn.sspack.hrm.shared.api.PageResponse;

/** PLT-05: hộp thông báo của chính người đang đăng nhập; không cần mã quyền riêng, phạm vi luôn là bản thân. */
@Tag(name = "Thông báo", description = "PLT-05: thông báo của người đang đăng nhập")
@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize("isAuthenticated()")
public class NotificationController {

    private final NotificationInboxService inbox;
    private final NotificationApiMapper mapper;

    public NotificationController(NotificationInboxService inbox, NotificationApiMapper mapper) {
        this.inbox = inbox;
        this.mapper = mapper;
    }

    @Schema(description = "Một thông báo")
    public record NotificationResponse(
            long id,
            @Schema(example = "LEAVE_PENDING") String type,
            String title,
            String body,
            @Schema(description = "Đường dẫn trong ứng dụng; null nếu không có trang chi tiết",
                    example = "/approvals") String link,
            @Schema(description = "null = chưa đọc") OffsetDateTime readAt,
            OffsetDateTime createdAt) {
    }

    public record UnreadCountResponse(long count) {
    }

    @Operation(summary = "Danh sách thông báo", description = "Mới nhất trước. `unread=true` chỉ lấy chưa đọc.")
    @GetMapping
    public PageResponse<NotificationResponse> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Boolean unread,
            @Parameter(hidden = true) @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.of(inbox.list(userId(jwt), Boolean.TRUE.equals(unread), pageable), mapper::toResponse);
    }

    @Operation(summary = "Số thông báo chưa đọc")
    @GetMapping("/unread-count")
    public UnreadCountResponse unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return new UnreadCountResponse(inbox.unreadCount(userId(jwt)));
    }

    @Operation(summary = "Đánh dấu một thông báo đã đọc", description = "Thông báo của người khác trả 404.")
    @PutMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        inbox.markRead(userId(jwt), id);
    }

    @Operation(summary = "Đánh dấu tất cả đã đọc")
    @PutMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead(@AuthenticationPrincipal Jwt jwt) {
        inbox.markAllRead(userId(jwt));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
