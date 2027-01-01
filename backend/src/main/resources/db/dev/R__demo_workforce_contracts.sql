-- =====================================================================
-- CHỈ DÙNG CHO PROFILE dev: hợp đồng lao động mẫu (EMP-02). Dữ liệu hư cấu, mức lương tự đặt.
-- Tên file đặt sau R__demo_workforce để Flyway chạy sau khi có 25 nhân viên demo.
-- Chạy lại an toàn: chỉ thêm cho nhân viên chưa có hợp đồng nào, không sửa hợp đồng đã có.
-- Ngày tính theo current_date lúc nạp: SP0008, SP0013, SP0015 sắp hết hạn trong 30 ngày.
-- =====================================================================

WITH demo(code, kind, base_salary, insurance_salary, days_left) AS (VALUES
    -- IND: một năm xác định thời hạn từ ngày vào làm (đã hết hạn), sau đó không xác định thời hạn
    ('SP0001', 'IND',   65000000, 46800000, NULL),
    ('SP0002', 'IND',   48000000, 40000000, NULL),
    ('SP0003', 'IND',   32000000, 28000000, NULL),
    ('SP0004', 'IND',   18450000, 16000000, NULL),
    ('SP0005', 'IND',   30000000, 26000000, NULL),
    ('SP0007', 'IND',   34000000, 28000000, NULL),
    ('SP0009', 'IND',   14500000, 12000000, NULL),
    ('SP0010', 'IND',   27000000, 23000000, NULL),
    ('SP0011', 'IND',   12800000, 10500000, NULL),
    ('SP0012', 'IND',   17200000, 14500000, NULL),
    ('SP0014', 'IND',   12200000, 10000000, NULL),
    ('SP0016', 'IND',   16800000, 14000000, NULL),
    ('SP0019', 'IND',   19500000, 16500000, NULL),
    ('SP0020', 'IND',   11800000,  9800000, NULL),
    ('SP0022', 'IND',   16200000, 13500000, NULL),
    -- FIX: xác định thời hạn hai năm, còn days_left ngày
    ('SP0008', 'FIX',   13600000, 11000000, 20),
    ('SP0013', 'FIX',    9800000,  8200000, 28),
    ('SP0018', 'FIX',   10900000,  9000000, 210),
    ('SP0021', 'FIX',   11500000,  9500000, 320),
    ('SP0025', 'FIX',   11200000,  9300000, 400),
    -- PROB: thử việc từ ngày vào làm, còn days_left ngày
    ('SP0006', 'PROB',  10500000,     NULL, 45),
    ('SP0015', 'PROB',   8600000,     NULL, 12),
    ('SP0023', 'PROB',   9200000,     NULL, 40),
    -- DRAFT: mới lập nháp, chưa kích hoạt nên tính là "chưa có hợp đồng"
    ('SP0017', 'DRAFT',  8800000,     NULL, 40),
    -- LEFT: đã nghỉ việc, hợp đồng chấm dứt đúng ngày nghỉ
    ('SP0024', 'LEFT',  11000000,  9000000, NULL)
),
staff AS (
    SELECT e.id, e.company_id, e.employee_code, e.hire_date, e.termination_date, d.kind, d.base_salary,
           d.insurance_salary, d.days_left
    FROM demo d
    JOIN companies c ON c.code = 'SSPACK'
    JOIN employees e ON e.company_id = c.id AND e.employee_code = d.code
    WHERE NOT EXISTS (SELECT 1 FROM contracts x WHERE x.employee_id = e.id)
),
terms AS (
    SELECT s.*, '1' AS seq, 'FIXED_TERM' AS contract_type, s.hire_date AS start_date,
           (s.hire_date + INTERVAL '1 year')::date - 1 AS end_date, 'ACTIVE' AS status, NULL::date AS terminated_on,
           round(s.base_salary * 0.8, -5) AS salary, round(s.insurance_salary * 0.8, -5) AS insurance
    FROM staff s WHERE s.kind = 'IND'
    UNION ALL
    SELECT s.*, '2', 'INDEFINITE', (s.hire_date + INTERVAL '1 year')::date, NULL, 'ACTIVE', NULL,
           s.base_salary, s.insurance_salary
    FROM staff s WHERE s.kind = 'IND'
    UNION ALL
    SELECT s.*, '1', 'FIXED_TERM',
           greatest(s.hire_date, (current_date + s.days_left + 1 - INTERVAL '2 years')::date),
           current_date + s.days_left, 'ACTIVE', NULL, s.base_salary, s.insurance_salary
    FROM staff s WHERE s.kind = 'FIX'
    UNION ALL
    SELECT s.*, '1', 'PROBATION', s.hire_date, greatest(s.hire_date, current_date) + s.days_left,
           CASE s.kind WHEN 'DRAFT' THEN 'DRAFT' ELSE 'ACTIVE' END, NULL, s.base_salary, s.insurance_salary
    FROM staff s WHERE s.kind IN ('PROB', 'DRAFT')
    UNION ALL
    SELECT s.*, '1', 'INDEFINITE', s.hire_date, NULL, 'TERMINATED', s.termination_date, s.base_salary,
           s.insurance_salary
    FROM staff s WHERE s.kind = 'LEFT' AND s.termination_date IS NOT NULL
)
INSERT INTO contracts (company_id, employee_id, contract_no, contract_type, start_date, end_date, base_salary,
                       insurance_salary, status, signed_date, terminated_on)
SELECT company_id, id, 'HD-' || employee_code || '-0' || seq, contract_type, start_date, end_date, salary, insurance,
       status, CASE WHEN status = 'DRAFT' THEN NULL ELSE least(start_date, current_date) END, terminated_on
FROM terms
ON CONFLICT DO NOTHING;
