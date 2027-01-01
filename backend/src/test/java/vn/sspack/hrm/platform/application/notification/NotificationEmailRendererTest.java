package vn.sspack.hrm.platform.application.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import vn.sspack.hrm.platform.application.notification.MailGateway.EmailContent;

class NotificationEmailRendererTest {

    final NotificationEmailRenderer renderer =
            new NotificationEmailRenderer(new AppProperties("https://hrm.example.com/"));

    @Test
    void rendersVietnameseTextAndHtmlWithAbsoluteLink() {
        EmailContent email = renderer.render("a@sspack.vn", "Có đơn nghỉ chờ duyệt",
                "Phạm Văn Đức xin nghỉ 2 ngày.\nTừ 10/11/2026.", "/approvals?tab=leave&id=5");

        assertThat(email.to()).isEqualTo("a@sspack.vn");
        assertThat(email.subject()).isEqualTo("Có đơn nghỉ chờ duyệt");
        assertThat(email.text())
                .contains("Phạm Văn Đức xin nghỉ 2 ngày.\nTừ 10/11/2026.")
                .contains("Xem chi tiết: https://hrm.example.com/approvals?tab=leave&id=5");
        assertThat(email.html())
                .contains("Phạm Văn Đức xin nghỉ 2 ngày.<br>Từ 10/11/2026.")
                .contains("href=\"https://hrm.example.com/approvals?tab=leave&amp;id=5\"");
    }

    @Test
    void escapesEveryDynamicPart() {
        EmailContent email = renderer.render("a@sspack.vn", "<b>Tiêu đề</b> 100%s",
                "<script>alert('x')</script>", "/x\"onclick=\"y");

        assertThat(email.html())
                .doesNotContain("<script>").doesNotContain("<b>").doesNotContain("\"onclick")
                .contains("&lt;b&gt;Tiêu đề&lt;/b&gt; 100%s")
                .contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;")
                .contains("/x&quot;onclick=&quot;y");
    }

    @Test
    void omitsMissingBodyAndLink() {
        EmailContent email = renderer.render("a@sspack.vn", "Tiêu đề", " ", null);

        assertThat(email.html()).doesNotContain("href").doesNotContain("null");
        assertThat(email.text()).doesNotContain("Xem chi tiết").doesNotContain("null");
    }
}
