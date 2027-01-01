package vn.sspack.hrm.platform.application.notification;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import vn.sspack.hrm.platform.application.notification.MailGateway.EmailContent;

/**
 * Dựng email tiếng Việt từ thông báo: bản HTML đơn giản kèm bản text. Mọi nội dung động đều được escape trong
 * HTML. Link chỉ mở trang trong ứng dụng (người nhận vẫn phải đăng nhập), không mang token duyệt.
 */
@Component
public class NotificationEmailRenderer {

    private static final String FOOTER =
            "Email này được gửi tự động từ hệ thống nhân sự SS Pack. Vui lòng không trả lời.";

    // Trình đọc email không hỗ trợ biến CSS: các mã màu chép từ tokens.css (ink, ink-muted, brand-strong)
    private static final String HTML = """
            <!DOCTYPE html>
            <html lang="vi">
            <head><meta charset="UTF-8"><title>%1$s</title></head>
            <body style="margin:0;padding:24px;background:#f4f6f5;\
            font-family:'Be Vietnam Pro','Segoe UI',Arial,sans-serif;font-size:14px;line-height:22px;color:#18211d">
            <div style="max-width:560px;margin:0 auto;padding:24px;background:#ffffff;border-radius:8px">
            <h1 style="margin:0 0 16px;font-size:20px;line-height:28px">%1$s</h1>
            %2$s%3$s<p style="margin:24px 0 0;font-size:12px;line-height:16px;color:#56625c">%4$s</p>
            </div>
            </body>
            </html>
            """;

    private final AppProperties app;

    public NotificationEmailRenderer(AppProperties app) {
        this.app = app;
    }

    public EmailContent render(String to, String title, String body, String link) {
        boolean hasBody = body != null && !body.isBlank();
        String url = link == null ? null : app.absoluteUrl(link);

        StringBuilder text = new StringBuilder(title).append("\n\n");
        if (hasBody) {
            text.append(body.strip()).append("\n\n");
        }
        if (url != null) {
            text.append("Xem chi tiết: ").append(url).append("\n\n");
        }
        text.append(FOOTER).append('\n');

        String bodyHtml = hasBody
                ? "<p style=\"margin:0 0 16px\">" + escape(body.strip()).replaceAll("\\R", "<br>") + "</p>\n"
                : "";
        String linkHtml = url == null ? "" : """
                <p style="margin:0"><a href="%s" style="display:inline-block;padding:8px 16px;\
                background:#0b6f9e;color:#ffffff;border-radius:8px;text-decoration:none">Xem chi tiết</a></p>
                """.formatted(escape(url));

        return new EmailContent(to, title, text.toString(),
                HTML.formatted(escape(title), bodyHtml, linkHtml, escape(FOOTER)));
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
