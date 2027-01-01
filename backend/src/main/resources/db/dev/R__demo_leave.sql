-- =====================================================================
-- CHỈ DÙNG CHO PROFILE dev: ngày lễ năm 2026 (LEV-06) để thử tính ngày nghỉ.
-- KHÔNG PHẢI NGUỒN PHÁP LÝ: HR phải kiểm tra lại từng ngày theo thông báo nghỉ lễ chính thức và quy định
-- mới nhất trước khi dùng. Chỉ seed 2026; năm khác dùng "Sao chép từ năm trước" rồi nhập tay lễ âm lịch.
-- Chạy lại an toàn: bỏ qua ngày đã có.
-- =====================================================================

INSERT INTO holidays (company_id, holiday_date, name, is_fixed_solar)
SELECT c.id, h.holiday_date::date, h.name, h.fixed
FROM companies c
CROSS JOIN (VALUES
    ('2026-01-01', 'Tết Dương lịch',                          TRUE),
    ('2026-02-16', 'Tết Nguyên đán (29 tháng Chạp)',          FALSE),
    ('2026-02-17', 'Tết Nguyên đán (mùng 1)',                 FALSE),
    ('2026-02-18', 'Tết Nguyên đán (mùng 2)',                 FALSE),
    ('2026-02-19', 'Tết Nguyên đán (mùng 3)',                 FALSE),
    ('2026-02-20', 'Tết Nguyên đán (mùng 4)',                 FALSE),
    ('2026-04-26', 'Giỗ Tổ Hùng Vương (10/3 âm lịch)',        FALSE),
    ('2026-04-27', 'Nghỉ bù Giỗ Tổ Hùng Vương',               FALSE),
    ('2026-04-30', 'Ngày Giải phóng miền Nam',                TRUE),
    ('2026-05-01', 'Ngày Quốc tế Lao động',                   TRUE),
    ('2026-09-01', 'Quốc khánh (ngày liền kề)',               FALSE),
    ('2026-09-02', 'Quốc khánh',                              TRUE)
) AS h(holiday_date, name, fixed)
WHERE c.code = 'SSPACK'
ON CONFLICT (company_id, holiday_date) DO NOTHING;
