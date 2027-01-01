-- =====================================================================
-- CHỈ DÙNG CHO PROFILE dev: quá trình công tác mẫu (EMP-03). Dữ liệu hư cấu.
-- Tên file đặt sau R__demo_workforce để Flyway chạy sau khi có 25 nhân viên demo.
-- Chạy lại an toàn: bảng chỉ thêm dòng nên chỉ chèn dòng chưa có. Sự kiện cuối của mỗi người khớp phòng ban, chức
-- danh trong R__demo_workforce. Tăng lương chỉ ghi ngày và số quyết định (lương ở hợp đồng).
-- =====================================================================

-- Vào làm: người có sự kiện về sau thì lúc vào làm ở đơn vị/chức danh khác, còn lại như hồ sơ hiện tại.
INSERT INTO employment_histories (employee_id, event_type, effective_date, department_id, position_id)
SELECT e.id, 'HIRE', e.hire_date, coalesce(d.id, e.department_id), coalesce(p.id, e.position_id)
FROM employees e
JOIN companies c ON c.id = e.company_id AND c.code = 'SSPACK'
LEFT JOIN (VALUES
    ('SP0009', 'KD-MB',     'NV-KD'),
    ('SP0010', 'XI-OFFSET', 'TO-TRUONG'),
    ('SP0011', 'XI-FLEXO',  'CN-IN'),
    ('SP0012', 'XI-OFFSET', 'CN-IN'),
    ('SP0022', 'KHO',       'NV-KHO')
) AS h(code, department_code, position_code) ON h.code = e.employee_code
LEFT JOIN departments d ON d.company_id = c.id AND d.code = h.department_code
LEFT JOIN positions p ON p.company_id = c.id AND p.code = h.position_code
WHERE e.employee_code ~ '^SP00(0[1-9]|1[0-9]|2[0-5])$'
  AND NOT EXISTS (SELECT 1 FROM employment_histories x WHERE x.employee_id = e.id AND x.event_type = 'HIRE');

INSERT INTO employment_histories (employee_id, event_type, effective_date, department_id, position_id, decision_no,
                                  note)
SELECT e.id, h.event_type, h.effective_date::date, d.id, p.id, h.decision_no, h.note
FROM (VALUES
    ('SP0004', 'SALARY_CHANGE', '2018-03-01', NULL,        NULL,        'QĐ-2018/012', 'Điều chỉnh khi ký hợp đồng không xác định thời hạn'),
    ('SP0009', 'TRANSFER',      '2022-10-03', 'KD-MN',     NULL,        'QĐ-2022/031', 'Bổ sung nhân sự cho khu vực miền Nam'),
    ('SP0010', 'SALARY_CHANGE', '2020-04-03', NULL,        NULL,        'QĐ-2020/009', 'Điều chỉnh khi ký hợp đồng không xác định thời hạn'),
    ('SP0010', 'PROMOTION',     '2021-07-01', 'XI',        'QUAN-DOC',  'QĐ-2021/018', 'Bổ nhiệm quản đốc xưởng in'),
    ('SP0011', 'SALARY_CHANGE', '2022-08-15', NULL,        NULL,        'QĐ-2022/024', 'Điều chỉnh khi ký hợp đồng không xác định thời hạn'),
    ('SP0011', 'TRANSFER',      '2023-03-01', 'XI-OFFSET', NULL,        'QĐ-2023/007', NULL),
    ('SP0012', 'PROMOTION',     '2021-01-04', NULL,        'TO-TRUONG', 'QĐ-2021/002', 'Bổ nhiệm tổ trưởng tổ in offset'),
    ('SP0022', 'PROMOTION',     '2024-06-01', NULL,        'TO-TRUONG', 'QĐ-2024/015', 'Bổ nhiệm tổ trưởng kho')
) AS h(code, event_type, effective_date, department_code, position_code, decision_no, note)
JOIN companies c ON c.code = 'SSPACK'
JOIN employees e ON e.company_id = c.id AND e.employee_code = h.code
LEFT JOIN departments d ON d.company_id = c.id AND d.code = h.department_code
LEFT JOIN positions p ON p.company_id = c.id AND p.code = h.position_code
WHERE NOT EXISTS (
    SELECT 1 FROM employment_histories x
    WHERE x.employee_id = e.id AND x.event_type = h.event_type AND x.effective_date = h.effective_date::date)
ORDER BY h.effective_date;
