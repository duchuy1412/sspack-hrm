# SS Pack HRM

[![CI](https://github.com/duchuy1412/sspack-hrm/actions/workflows/ci.yml/badge.svg)](https://github.com/duchuy1412/sspack-hrm/actions/workflows/ci.yml)

Hệ thống quản lý nhân sự (HRM) web cho **SS Pack**, doanh nghiệp bao bì (công ty hư cấu dùng cho bản demo). Hệ thống bao phủ trọn vòng đời nhân sự: tuyển dụng → tiếp nhận → hồ sơ → chấm công, nghỉ phép → tính lương → nghỉ việc.

Đây là sản phẩm demo cho CV: chạy được trọn luồng, có test và có tài liệu. Yêu cầu chi tiết nằm trong [`docs/SRS.md`](docs/SRS.md), lược đồ CSDL trong [`docs/schema.sql`](docs/schema.sql).

> **Trạng thái:** đã dựng khung dự án. Các phân hệ nghiệp vụ sẽ được làm lần lượt theo mã user story trong SRS (PLT → ORG → EMP → LEV → ATT → PAY → REC → DSH).

## Công nghệ

| Phần | Công nghệ |
| --- | --- |
| Backend | Java 21, Spring Boot 3.5, Spring Data JPA, Spring Security, Flyway, springdoc-openapi, MapStruct |
| Frontend | Angular 21 (standalone, signals), Transloco (vi/en), Vitest |
| Dữ liệu và hạ tầng | PostgreSQL 16, Kafka (KRaft), Redis, MinIO, Mailpit, Docker Compose |
| Kiểm thử | JUnit 5, Testcontainers (PostgreSQL thật), ArchUnit, Vitest |
| CI | GitHub Actions |

## Kiến trúc

### Triển khai

```mermaid
flowchart LR
  U["Người dùng"] --> CF["Cloudflare<br/>DNS · HTTPS · CDN"]
  CF -->|"trang tĩnh"| PG["Cloudflare Pages<br/>Angular SPA"]
  CF -->|"/api"| NG
  subgraph OCI["Máy chủ Docker Compose"]
    NG["Nginx<br/>reverse proxy"] --> API["Spring Boot API<br/>modular monolith"]
    API --> DB[("PostgreSQL 16")]
    API --> RD[("Redis<br/>cache · rate limit")]
    API --> MI[("MinIO<br/>file đính kèm · PDF")]
    API <-->|"tính lương, gửi email"| KF["Kafka KRaft"]
  end
  GH["GitHub Actions"] -->|"build, test"| API
  GH -->|"deploy"| PG
```

### Backend: modular monolith

Mỗi phân hệ là một package dưới `vn.sspack.hrm`, chia bốn tầng `api` → `application` → `domain` ← `infrastructure`.

```mermaid
flowchart TB
  subgraph modules["vn.sspack.hrm"]
    PLT["platform<br/>auth · rbac · audit · approval · notification · file"]
    ORG["org"]
    EMP["employee"]
    LEV["leave"]
    ATT["attendance"]
    PAY["payroll"]
    REC["recruitment"]
    DSH["dashboard"]
    SH["shared"]
  end
  LEV -->|"application service / ApplicationEvent"| EMP
  ATT -->|"đơn nghỉ đã duyệt"| LEV
  PAY -->|"bảng công đã khóa"| ATT
  REC -->|"tạo nhân viên"| EMP
```

Quy tắc ranh giới (được kiểm tra tự động bằng ArchUnit trong `ModuleBoundaryTest`):

- Một module **không** gọi `domain` (entity) hay `infrastructure` (repository) của module khác.
- Module giao tiếp qua service công khai (`api`/`application`) hoặc sự kiện: Spring `ApplicationEvent` trong tiến trình, Kafka cho việc nặng như tính lương hay gửi email.
- `shared` không chứa nghiệp vụ và không phụ thuộc module nghiệp vụ.

## Cấu trúc thư mục

```
.
├── backend/            Spring Boot (Maven Wrapper)
│   └── src/main/resources/db/migration/   Flyway: V1__init.sql = docs/schema.sql
├── frontend/           Angular: layout/shell, features/<phân hệ> (lazy-load), styles/tokens.css
├── infra/              docker-compose.yml, .env.example
├── docs/               SRS.md, schema.sql
└── .github/workflows/  ci.yml
```

## Chạy local

### Yêu cầu

- JDK 21, Node.js 22 (≥ 22.12), Docker Desktop (đang chạy)
- Maven không cần cài riêng: dùng `./mvnw` (Windows: `.\mvnw.cmd`)

### 1. Hạ tầng

```bash
cp infra/.env.example infra/.env      # sửa cổng/mật khẩu nếu cần
docker compose -f infra/docker-compose.yml up -d
```

`infra/.env` được dùng chung bởi Docker Compose và backend. Ví dụ, nếu máy đã có PostgreSQL ở cổng 5432, đặt `DB_PORT=5433` là cả container lẫn backend cùng dùng cổng mới.

### 2. Backend

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Flyway tự tạo schema `hrm` và chạy migration khi khởi động. Profile `dev` mở thêm cổng debug **5005**: trong IntelliJ, tạo cấu hình *Remote JVM Debug* trỏ tới `localhost:5005`, hoặc chạy trực tiếp class `HrmApplication` bằng nút Debug.

Backend cần biến `JWT_SECRET` (tối thiểu 32 byte) để ký access token; `infra/.env.example` có sẵn giá trị cho local. Môi trường thật phải sinh khóa riêng: `openssl rand -base64 48`.

### Tài khoản demo (chỉ profile `dev`)

Profile `dev` nạp thêm tài khoản dùng thử (`db/dev/R__demo_users.sql`), mật khẩu chung **`Demo@2026`**. Các profile khác không có tài khoản này.

| Vai trò | Email |
| --- | --- |
| Quản trị hệ thống | `admin@sspack.vn` |
| Nhân sự | `thuha.le@sspack.vn` |
| Quản lý trực tiếp | `minhanh.tran@sspack.vn` |
| Nhân viên | `vanduc.pham@sspack.vn` |

Đăng nhập (PLT-01): access token JWT 15 phút trả trong body và chỉ giữ trong bộ nhớ trình duyệt; refresh token 7 ngày nằm trong cookie `HttpOnly; SameSite=Strict`, xoay vòng mỗi lần làm mới. Sai mật khẩu 5 lần liên tiếp thì tài khoản bị khóa 15 phút.

Phân quyền (PLT-03): Admin vào **Quản trị → Vai trò** để tạo vai trò, chọn quyền theo chức năng (`module:action`) và phạm vi dữ liệu; tab **Gán vai trò** gán vai trò cho tài khoản. Quyền được kiểm tra ở API (`@PreAuthorize` và chặn theo URL) lẫn giao diện (ẩn menu, chặn route, ẩn nút). Quyền nằm trong access token nên thay đổi có hiệu lực với người đang đăng nhập ở lần làm mới token kế tiếp, **tối đa 15 phút**; khi đó giao diện tự nạp lại quyền. Vai trò hệ thống không xóa được, không đổi phạm vi dữ liệu; vai trò Admin luôn giữ `role:manage`; Admin không tự gỡ quyền quản lý tài khoản của mình.

Nhật ký thao tác (PLT-04): **Quản trị → Nhật ký** (quyền `audit:read`) lọc theo khoảng ngày, người thực hiện, bảng, hành động; mỗi dòng mở ra so sánh giá trị trước/sau. Bảng `audit_logs` chỉ thêm dòng (trigger chặn UPDATE, DELETE, TRUNCATE). Test kiến trúc `AuditCoverageTest` bắt buộc mọi method `@Transactional` ghi dữ liệu trong tầng `application` gọi `AuditLogService.record` hoặc ghi rõ lý do bằng `@NoAudit("…")`; `AuditLogService` từ chối snapshot chứa mật khẩu hay token.

Thông báo (PLT-05): chuông ở thanh bên (thanh trên với màn hình hẹp) hiện số chưa đọc và các thông báo gần nhất, tự làm mới mỗi phút khi tab đang hiện. Module nghiệp vụ gọi `NotificationSender.send` trong transaction của mình; sau khi commit, id thông báo đi qua Kafka (topic `hrm.notification.email`) rồi consumer gửi email, xem ở Mailpit. Kafka hoặc SMTP hỏng không ảnh hưởng nghiệp vụ hay health check: trạng thái gửi nằm ở cột `notifications.email_status`, job quét mỗi phút đưa lại các email tới hạn, SMTP lỗi 5 lần thì chuyển `FAILED` (kèm log cảnh báo). Đặt `NOTIFICATION_EMAIL_ENABLED=false` nếu chỉ cần thông báo trong ứng dụng; `APP_BASE_URL` là địa chỉ ghép vào link trong email.

Cây phòng ban (ORG-01): mục **Cơ cấu tổ chức** hiện cây nhiều cấp cho mọi người dùng (`org:read`); HR (`org:manage`) thêm, sửa, kéo một phòng ban thả lên phòng ban khác để đổi cấp trên (hoặc dùng **Chuyển đến…** bằng bàn phím, trên điện thoại). Cây lưu bằng materialized path (`/1/4/12/`); chuyển một nhánh cập nhật path cả nhánh trong một transaction và không cho chuyển vào chính nó hay cấp dưới của nó. **Xóa** chỉ dành cho phòng ban chưa có cấp dưới và chưa từng có nhân viên; phòng ban giải thể dùng **Ngừng hoạt động** (khi không còn nhân viên đang làm và cấp dưới đang hoạt động) để giữ lịch sử. Profile `dev` nạp cây phòng ban mẫu (`db/dev/R__demo_departments.sql`).

Sơ đồ tổ chức (ORG-03): tab **Cơ cấu tổ chức → Sơ đồ** hiện cây phòng ban đang hoạt động, mỗi phòng ban kèm nhân viên đang làm việc (chữ cái đầu thay ảnh cho đến EMP-07, họ tên, chức danh); trong phòng ban, cấp bậc cao đứng trước. Tìm theo tên không dấu hoặc mã: sơ đồ tự mở các nhánh có người khớp, tô sáng và cuộn tới từng người (Enter/Shift+Enter hoặc nút ‹ ›). Như danh bạ, mọi người có `org:read` xem được cả công ty nhưng API `/api/v1/org-chart` chỉ trả thông tin công việc; thẻ chỉ là liên kết tới hồ sơ khi người xem được mở hồ sơ đó theo phạm vi dữ liệu.

Chức danh và cấp bậc (ORG-02): **Cơ cấu tổ chức → Cấp bậc** (chỉ `org:manage`) khai báo cấp bậc kèm khung lương tối thiểu–tối đa, tính bằng đồng, hiển thị dạng `12.000.000 ₫`. Tab **Chức danh** liệt kê chức danh cho mọi người dùng; mỗi chức danh bắt buộc gắn với một cấp bậc đang hoạt động (cột `job_grade_id` NOT NULL từ migration V6). Khung lương là dữ liệu nhạy cảm: API `/api/v1/job-grades` cần `org:manage` cả khi đọc, còn `/api/v1/positions` chỉ trả mã và tên cấp bậc. Cấp bậc không ngừng hoạt động được khi còn chức danh đang hoạt động, không xóa được khi còn bất kỳ chức danh nào; chức danh đã có nhân viên không xóa được, chỉ ngừng hoạt động. Profile `dev` nạp 7 cấp bậc và 15 chức danh mẫu (`db/dev/R__demo_job_grades_positions.sql`).

Hồ sơ nhân viên (EMP-01, phần lõi): mục **Nhân viên** liệt kê nhân viên, tìm theo tên không dấu, mã hoặc email (extension `unaccent`, migration V7), lọc phòng ban (gồm phòng ban cấp dưới) và trạng thái, phân trang ở server. HR (`employee:manage`) thêm và sửa hồ sơ gồm ba nhóm: công việc (mã gợi ý `SP0026`, phòng ban, chức danh, ngày vào làm, trạng thái), cá nhân và liên hệ. Danh sách và hồ sơ được lọc theo **phạm vi dữ liệu** của vai trò rộng nhất người dùng có: ALL thấy cả công ty, DEPARTMENT_TREE thấy phòng ban trong hồ sơ của mình và các phòng ban cấp dưới (sẽ đổi thành "phòng ban mình làm trưởng" ở ORG-04), SELF chỉ thấy hồ sơ của mình; hồ sơ ngoài phạm vi trả 404. Ngày sinh, email cá nhân, điện thoại, địa chỉ chỉ trả cho người sửa được hồ sơ hoặc chính chủ. Nghỉ việc, chấm dứt chỉ đặt qua EMP-06; giấy tờ tùy thân, ngân hàng, người phụ thuộc, học vấn làm ở đợt sau. Profile `dev` nạp 25 nhân viên mẫu (`db/dev/R__demo_workforce.sql`), gắn sẵn với tài khoản demo HR, Quản lý (Quản đốc Xưởng In) và Nhân viên.

### 3. Frontend

```bash
cd frontend
npm ci
npm start
```

`npm start` proxy mọi request `/api` sang `http://localhost:8080` (xem `proxy.conf.json`).

### Địa chỉ

| Dịch vụ | Địa chỉ |
| --- | --- |
| Giao diện web | http://localhost:4200 |
| API backend | http://localhost:8080/api/v1 |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| Health check | http://localhost:8080/actuator/health |
| PostgreSQL | `localhost:5432` (thông tin trong `infra/.env`) |
| Kafka | `localhost:9092` |
| Redis | `localhost:6379` |
| MinIO console | http://localhost:9001 |
| Mailpit | http://localhost:8025 |
| Debug backend | `localhost:5005` |

## Kiểm thử

```bash
# Backend: unit test + test tích hợp Testcontainers (cần Docker đang chạy)
cd backend && ./mvnw verify

# Frontend
cd frontend && npm test -- --watch=false && npm run build
```

CI chạy cả hai trên mỗi pull request.

Bao phủ backend đo bằng JaCoCo (gộp unit test và test tích hợp). Báo cáo HTML ở `backend/target/site/jacoco/index.html` sau `./mvnw verify`; trên CI tải về từ artifact `backend-coverage`. `verify` sẽ thất bại nếu một package `domain` hoặc `application` có bao phủ dòng dưới 80%.

## Quy ước

Quy ước code, phân quyền, định dạng dữ liệu và cách làm việc theo nhánh/commit nằm trong [`CLAUDE.md`](CLAUDE.md). Toàn bộ dữ liệu mẫu là hư cấu.
