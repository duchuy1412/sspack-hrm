-- =====================================================================
-- EMP-02: hợp đồng lao động. Bảng contracts đã có từ V1; ở đây thêm ngày chấm dứt và ràng buộc.
-- =====================================================================

-- Ngày chấm dứt (ngày cuối cùng hợp đồng còn hiệu lực), có khi và chỉ khi trạng thái là TERMINATED.
ALTER TABLE hrm.contracts ADD COLUMN terminated_on DATE;
ALTER TABLE hrm.contracts ADD CONSTRAINT contracts_terminated_on_matches_status
    CHECK ((status = 'TERMINATED') = (terminated_on IS NOT NULL));

-- Hợp đồng không xác định thời hạn không có ngày kết thúc (chiều ngược lại đã có ở V1).
ALTER TABLE hrm.contracts ADD CONSTRAINT contracts_indefinite_has_no_end
    CHECK (contract_type <> 'INDEFINITE' OR end_date IS NULL);

-- Một nhân viên không có hai hợp đồng ACTIVE chồng thời gian. end_date NULL là khoảng mở.
-- Hợp đồng đã hết hạn vẫn lưu ACTIVE (trạng thái hết hạn suy ra khi đọc) nên vẫn được tính.
ALTER TABLE hrm.contracts ADD CONSTRAINT ex_contracts_no_overlap
    EXCLUDE USING gist (employee_id WITH =, daterange(start_date, end_date, '[]') WITH &&)
    WHERE (status = 'ACTIVE');

-- Danh sách hợp đồng của một nhân viên, mới nhất trước.
CREATE INDEX idx_contracts_employee ON hrm.contracts (employee_id, start_date DESC);
