package vn.sspack.hrm;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Chạy migration cùng dữ liệu demo bằng chính Flyway như profile dev, trên một PostgreSQL trống: bắt lỗi thứ tự file
 * và cách Flyway tách câu lệnh mà test chạy từng file không thấy được.
 */
class DemoMigrationIT {

    @Test
    @DisplayName("Profile dev khởi tạo được từ CSDL trống: có 2 đơn nghỉ chờ trưởng Xưởng In duyệt")
    void demoProfileMigratesFromScratch() throws SQLException {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            Flyway.configure()
                    .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .schemas("hrm").defaultSchema("hrm").createSchemas(true)
                    .locations("classpath:db/migration", "classpath:db/dev")
                    .load().migrate();

            try (Connection connection = postgres.createConnection("");
                 Statement statement = connection.createStatement();
                 ResultSet pending = statement.executeQuery("""
                         SELECT count(*) FROM hrm.approval_requests r
                         JOIN hrm.approval_request_approvers a
                           ON a.approval_request_id = r.id AND a.step_order = r.current_step
                         JOIN hrm.users u ON u.id = a.user_id AND u.email = 'minhanh.tran@sspack.vn'
                         WHERE r.status = 'PENDING' AND r.request_type = 'LEAVE'
                         """)) {
                assertThat(pending.next()).isTrue();
                assertThat(pending.getInt(1)).isEqualTo(2);
            }
        }
    }
}
