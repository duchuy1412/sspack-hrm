-- =====================================================================
-- LEV-01, LEV-06 và nền quỹ phép:
--   * 5 loại nghỉ mặc định, cột phiên bản cho loại nghỉ và ngày lễ
--   * leave_policies: tham số chính sách phép năm theo năm hiệu lực (không hardcode trong code)
--   * tách phần dùng từ phép năm cũ trong quỹ phép, để biết còn bao nhiêu sau ngày hết hạn
-- Ngày lễ không seed ở đây: HR nhập theo thông báo hằng năm (dữ liệu demo ở db/dev).
-- =====================================================================

-- ---------------------------------------------------------------------
-- Loại nghỉ (LEV-01)
-- ---------------------------------------------------------------------
ALTER TABLE leave_types
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN version    INT         NOT NULL DEFAULT 0,
    ADD CONSTRAINT leave_types_max_days_positive
        CHECK (max_days_per_request IS NULL OR max_days_per_request > 0);

-- is_paid: công ty trả lương cho ngày nghỉ. Nghỉ ốm và thai sản để FALSE vì hưởng chế độ bảo hiểm xã hội,
-- không phải lương công ty; HR đổi được nếu chính sách công ty khác.
INSERT INTO leave_types (company_id, code, name, deduct_balance, is_paid)
SELECT c.id, t.code, t.name, t.deduct_balance, t.is_paid
FROM companies c
CROSS JOIN (VALUES
    ('ANNUAL',        'Phép năm',             TRUE,  TRUE),
    ('SICK',          'Nghỉ ốm',              FALSE, FALSE),
    ('PERSONAL_PAID', 'Việc riêng có lương',  FALSE, TRUE),
    ('UNPAID',        'Nghỉ không lương',     FALSE, FALSE),
    ('MATERNITY',     'Thai sản',             FALSE, FALSE)
) AS t(code, name, deduct_balance, is_paid)
WHERE c.code = 'SSPACK'
ON CONFLICT (company_id, code) DO NOTHING;

-- ---------------------------------------------------------------------
-- Ngày lễ (LEV-06)
-- ---------------------------------------------------------------------
ALTER TABLE holidays
    ADD COLUMN is_fixed_solar BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN version        INT         NOT NULL DEFAULT 0;
COMMENT ON COLUMN holidays.is_fixed_solar IS
    'Cùng ngày dương lịch mỗi năm (vd 30/04): được sao chép sang năm sau. Lễ âm lịch và ngày nghỉ bù thì không.';

-- ---------------------------------------------------------------------
-- Tham số chính sách phép năm. Năm N dùng dòng có effective_from_year lớn nhất mà <= N.
-- ---------------------------------------------------------------------
CREATE TABLE leave_policies (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    company_id           BIGINT       NOT NULL REFERENCES companies(id),
    effective_from_year  SMALLINT     NOT NULL,
    base_days            NUMERIC(4,1) NOT NULL CHECK (base_days >= 0),
    seniority_step_years SMALLINT     NOT NULL CHECK (seniority_step_years > 0),
    seniority_bonus_days NUMERIC(4,1) NOT NULL CHECK (seniority_bonus_days >= 0),
    join_cutoff_day      SMALLINT     NOT NULL CHECK (join_cutoff_day BETWEEN 1 AND 31),
    carry_expire_month   SMALLINT     NOT NULL CHECK (carry_expire_month BETWEEN 1 AND 12),
    carry_expire_day     SMALLINT     NOT NULL CHECK (carry_expire_day BETWEEN 1 AND 31),
    UNIQUE (company_id, effective_from_year)
);
COMMENT ON COLUMN leave_policies.join_cutoff_day IS
    'Vào làm từ ngày này trở về trước thì tháng vào làm được tính đủ khi cấp phép theo tỷ lệ';

INSERT INTO leave_policies (company_id, effective_from_year, base_days, seniority_step_years,
                            seniority_bonus_days, join_cutoff_day, carry_expire_month, carry_expire_day)
SELECT id, 2000, 12, 5, 1, 15, 3, 31 FROM companies WHERE code = 'SSPACK';

-- ---------------------------------------------------------------------
-- Quỹ phép: used_days/pending_days là tổng; carried_* là phần trong đó lấy từ phép năm cũ
-- ---------------------------------------------------------------------
ALTER TABLE leave_balances
    ADD COLUMN carried_used_days    NUMERIC(5,1) NOT NULL DEFAULT 0,
    ADD COLUMN carried_pending_days NUMERIC(5,1) NOT NULL DEFAULT 0,
    ADD COLUMN carried_out_days     NUMERIC(5,1) NOT NULL DEFAULT 0,
    ADD CONSTRAINT leave_balances_carried_valid
        CHECK (carried_used_days BETWEEN 0 AND used_days
           AND carried_pending_days BETWEEN 0 AND pending_days
           AND carried_used_days + carried_pending_days <= carried_days),
    ADD CONSTRAINT leave_balances_not_negative
        CHECK (carried_out_days >= 0
           AND entitled_days - carried_out_days
               - (used_days - carried_used_days) - (pending_days - carried_pending_days) >= 0);
COMMENT ON COLUMN leave_balances.carried_out_days IS
    'Đã chuyển sang năm sau khi chốt quỹ; không dùng được ở năm này nữa nên không bị tính hai lần';

ALTER TABLE leave_balance_transactions
    ADD COLUMN carried_days NUMERIC(5,1) NOT NULL DEFAULT 0;
COMMENT ON COLUMN leave_balance_transactions.carried_days IS 'Phần của days lấy từ phép năm cũ (HOLD/RELEASE/DEDUCT)';
COMMENT ON COLUMN leave_balance_transactions.days IS
    'Số dương; riêng CARRY_OVER âm ở quỹ năm cũ (chuyển đi) và dương ở quỹ năm mới (nhận)';

CREATE INDEX idx_lbt_balance ON leave_balance_transactions (leave_balance_id);
CREATE INDEX idx_lbt_request ON leave_balance_transactions (leave_request_id) WHERE leave_request_id IS NOT NULL;
