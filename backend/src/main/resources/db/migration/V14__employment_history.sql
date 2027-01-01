-- =====================================================================
-- EMP-03: quá trình công tác. Bảng employment_histories đã có từ V1; ở đây bổ sung dòng vào làm còn thiếu,
-- ràng buộc theo loại sự kiện và chặn sửa/xóa (chỉ thêm dòng, như audit_logs ở V5).
-- =====================================================================

-- Nhân viên có hồ sơ trước EMP-03 chưa có dòng vào làm. Phòng ban và chức danh lúc vào làm không có dữ liệu chắc
-- chắn (hồ sơ chỉ giữ giá trị hiện tại) nên để trống, không suy đoán.
INSERT INTO hrm.employment_histories (employee_id, event_type, effective_date, note)
SELECT e.id, 'HIRE', e.hire_date,
       'Ghi bổ sung từ ngày vào làm trong hồ sơ; không có dữ liệu phòng ban, chức danh lúc vào làm.'
FROM hrm.employees e
WHERE NOT EXISTS (
    SELECT 1 FROM hrm.employment_histories h WHERE h.employee_id = e.id AND h.event_type = 'HIRE');

-- Mỗi loại sự kiện chỉ mang giá trị mới của thứ nó thay đổi. Tăng lương không lưu số tiền: lương ở hợp đồng.
ALTER TABLE hrm.employment_histories ADD CONSTRAINT employment_histories_event_fields CHECK (
    CASE event_type
        WHEN 'TRANSFER'      THEN department_id IS NOT NULL AND position_id IS NULL
        WHEN 'PROMOTION'     THEN position_id IS NOT NULL
        WHEN 'SALARY_CHANGE' THEN department_id IS NULL AND position_id IS NULL
        ELSE TRUE
    END);

CREATE FUNCTION hrm.employment_histories_append_only() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'employment_histories chỉ cho phép thêm dòng (% bị chặn)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER employment_histories_no_update_delete
    BEFORE UPDATE OR DELETE ON hrm.employment_histories
    FOR EACH ROW EXECUTE FUNCTION hrm.employment_histories_append_only();

-- TRUNCATE không đi qua trigger FOR EACH ROW
CREATE TRIGGER employment_histories_no_truncate
    BEFORE TRUNCATE ON hrm.employment_histories
    FOR EACH STATEMENT EXECUTE FUNCTION hrm.employment_histories_append_only();
