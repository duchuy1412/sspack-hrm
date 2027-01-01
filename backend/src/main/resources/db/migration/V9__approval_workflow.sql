-- =====================================================================
-- V9: Luồng phê duyệt (PLT-06)
--   * approval_workflows: version, updated_at cho màn cấu hình (hai HR sửa cùng lúc)
--   * approval_requests.steps: bản chụp các cấp tại thời điểm gửi. Đơn đang chạy chỉ đọc bản chụp này, nên đổi
--     cấu hình không ảnh hưởng đơn đã gửi. Dạng mảng JSON theo thứ tự cấp, chỉ ghi một lần lúc gửi:
--     [{"type": "DEPARTMENT_HEAD", "roleId": null, "userId": null}, {"type": "ROLE", "roleId": 2, "userId": null}]
--   * approval_request_approvers: người duyệt được chốt khi một cấp bắt đầu
--   * Luồng mặc định cho đơn nghỉ và yêu cầu hủy đơn nghỉ: trưởng đơn vị rồi HR
-- =====================================================================

ALTER TABLE hrm.approval_workflows
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN version    INT NOT NULL DEFAULT 0;

ALTER TABLE hrm.approval_workflow_steps
    ADD CONSTRAINT ck_approval_step_target CHECK (
        (approver_type = 'ROLE') = (approver_role_id IS NOT NULL)
        AND (approver_type = 'USER') = (approver_user_id IS NOT NULL));

-- Trước V9 chưa có chức năng nào ghi approval_requests nên cột NOT NULL không cần giá trị mặc định.
ALTER TABLE hrm.approval_requests
    ADD COLUMN steps JSONB NOT NULL
        CONSTRAINT ck_approval_request_steps
        CHECK (jsonb_typeof(steps) = 'array' AND jsonb_array_length(steps) BETWEEN 1 AND 3);

-- Một đối tượng được gửi duyệt lại sau khi bị từ chối hoặc rút (vd yêu cầu hủy đơn nghỉ lần hai), nhưng
-- không bao giờ có hai phiếu cùng đang chờ hoặc đã duyệt.
ALTER TABLE hrm.approval_requests
    DROP CONSTRAINT approval_requests_request_type_reference_id_key;
CREATE UNIQUE INDEX uq_approval_requests_open ON hrm.approval_requests (request_type, reference_id)
    WHERE status IN ('PENDING', 'APPROVED');
CREATE INDEX idx_approval_requests_reference ON hrm.approval_requests (request_type, reference_id);

CREATE TABLE hrm.approval_request_approvers (
    approval_request_id BIGINT   NOT NULL REFERENCES hrm.approval_requests(id) ON DELETE CASCADE,
    step_order          SMALLINT NOT NULL CHECK (step_order BETWEEN 1 AND 3),
    user_id             BIGINT   NOT NULL REFERENCES hrm.users(id),
    PRIMARY KEY (approval_request_id, step_order, user_id)
);
-- "Đang chờ tôi duyệt": từ tài khoản tới phiếu và cấp
CREATE INDEX idx_approval_request_approvers_user
    ON hrm.approval_request_approvers (user_id, approval_request_id, step_order);

-- Mỗi cấp chỉ có một quyết định
ALTER TABLE hrm.approval_actions
    ADD CONSTRAINT uq_approval_actions_step UNIQUE (approval_request_id, step_order);

-- ---------------------------------------------------------------------
-- Luồng mặc định: cấp 1 trưởng đơn vị (ORG-04), cấp 2 vai trò Nhân sự
-- ---------------------------------------------------------------------
INSERT INTO hrm.approval_workflows (company_id, request_type, name)
SELECT c.id, w.request_type, w.name
FROM hrm.companies c
CROSS JOIN (VALUES
    ('LEAVE',        'Duyệt đơn nghỉ phép'),
    ('LEAVE_CANCEL', 'Duyệt yêu cầu hủy đơn nghỉ')
) AS w(request_type, name);

INSERT INTO hrm.approval_workflow_steps (workflow_id, step_order, approver_type)
SELECT id, 1, 'DEPARTMENT_HEAD' FROM hrm.approval_workflows;

INSERT INTO hrm.approval_workflow_steps (workflow_id, step_order, approver_type, approver_role_id)
SELECT w.id, 2, 'ROLE', r.id
FROM hrm.approval_workflows w
JOIN hrm.roles r ON r.company_id = w.company_id AND r.code = 'HR';
