-- =====================================================================
-- CHỈ DÙNG CHO PROFILE dev: đơn nghỉ mẫu (LEV-02, LEV-03). Dữ liệu hư cấu.
-- Tên file đặt sau R__demo_workforce để Flyway chạy sau khi có nhân viên và trưởng đơn vị demo.
--
--   Phạm Văn Đức (SP0011):    1 phép năm đã duyệt, 1 nghỉ ốm đã duyệt, 1 phép năm bị từ chối
--   Trịnh Công Sơn (SP0015):  2 đơn phép năm chờ minhanh.tran@sspack.vn (trưởng Xưởng In) duyệt
--
-- Công Sơn thuộc Tổ In flexo chưa có trưởng nên đơn lên trưởng Xưởng In; file này tạo tài khoản
-- congson.trinh@sspack.vn (mật khẩu chung Demo@2026) cho anh vì người gửi đơn phải có tài khoản.
--
-- Ngày nghỉ tính theo current_date, tránh cuối tuần và ngày lễ đã khai báo. Mỗi đơn ghi đủ các bảng như ứng dụng
-- làm: leave_requests, approval_requests, người duyệt, quyết định, quỹ phép và lịch sử quỹ.
-- Chạy lại an toàn: chỉ thêm cho nhân viên chưa có đơn nghỉ nào. Bỏ qua tất cả nếu HR đã đổi luồng duyệt mặc định;
-- bỏ qua từng đơn nếu quỹ phép không đủ.
-- =====================================================================

INSERT INTO users (company_id, email, password_hash)
SELECT id, 'congson.trinh@sspack.vn', '$2y$10$BhpzFT1nhJifKX6Ydc.HW.BB2JfAFFnzTtr2I.kizuQ7wU0P4Xtay'
FROM companies WHERE code = 'SSPACK'
ON CONFLICT (company_id, email) DO NOTHING;

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id
FROM users u
JOIN companies c ON c.id = u.company_id AND c.code = 'SSPACK'
JOIN roles r ON r.company_id = u.company_id AND r.code = 'EMPLOYEE'
WHERE u.email = 'congson.trinh@sspack.vn'
ON CONFLICT DO NOTHING;

UPDATE employees e
SET user_id = u.id
FROM users u
WHERE u.company_id = e.company_id AND u.email = 'congson.trinh@sspack.vn'
  AND e.employee_code = 'SP0015' AND e.user_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM employees x WHERE x.user_id = u.id);

DO $$
DECLARE
    company       BIGINT;
    workflow      BIGINT;
    snapshot      JSONB;
    hr_role       BIGINT;
    workshop_head BIGINT;   -- trưởng Xưởng In
    team_head     BIGINT;   -- trưởng Tổ In offset; null khi chưa có tài khoản: bỏ qua cấp 1 như ứng dụng
    hr_user       BIGINT;
    annual        BIGINT;
    upcoming      DATE[];   -- các ngày làm việc sắp tới, gần nhất trước
    past          DATE[];   -- các ngày làm việc đã qua, gần nhất trước
    fresh         TEXT[];
    d             RECORD;
    y             RECORD;
    person        RECORD;
    policy        RECORD;
    head_user     BIGINT;
    first_step    SMALLINT;
    request       BIGINT;
    approval      BIGINT;
    balance       BIGINT;
    enough        BOOLEAN;
    decided_at    TIMESTAMPTZ;
BEGIN
    SELECT id INTO company FROM companies WHERE code = 'SSPACK';
    SELECT w.id, jsonb_agg(jsonb_build_object('type', s.approver_type, 'roleId', s.approver_role_id,
                                              'userId', s.approver_user_id) ORDER BY s.step_order)
    INTO workflow, snapshot
    FROM approval_workflows w JOIN approval_workflow_steps s ON s.workflow_id = w.id
    WHERE w.company_id = company AND w.request_type = 'LEAVE' AND w.is_active
    GROUP BY w.id;
    SELECT id INTO hr_role FROM roles WHERE company_id = company AND code = 'HR';
    SELECT id INTO annual FROM leave_types WHERE company_id = company AND code = 'ANNUAL';
    SELECT id INTO workshop_head FROM users WHERE company_id = company AND email = 'minhanh.tran@sspack.vn';
    SELECT id INTO hr_user FROM users WHERE company_id = company AND email = 'thuha.le@sspack.vn';
    SELECT u.id INTO team_head FROM employees e JOIN users u ON u.id = e.user_id AND u.status = 'ACTIVE'
    WHERE e.company_id = company AND e.employee_code = 'SP0012';

    IF snapshot IS NULL OR jsonb_array_length(snapshot) <> 2 OR snapshot -> 0 ->> 'type' <> 'DEPARTMENT_HEAD'
        OR (snapshot -> 1 ->> 'roleId')::bigint IS DISTINCT FROM hr_role
        OR workshop_head IS NULL OR hr_user IS NULL THEN
        RAISE NOTICE 'Bỏ qua đơn nghỉ mẫu: luồng duyệt hoặc tài khoản demo đã khác mặc định';
        RETURN;
    END IF;

    SELECT array_agg(g::date ORDER BY g) INTO upcoming
    FROM generate_series(current_date + 1, current_date + 60, INTERVAL '1 day') g
    WHERE extract(isodow FROM g) < 6
      AND NOT EXISTS (SELECT 1 FROM holidays h WHERE h.company_id = company AND h.holiday_date = g::date);
    SELECT array_agg(g::date ORDER BY g DESC) INTO past
    FROM generate_series(current_date - 60, current_date - 1, INTERVAL '1 day') g
    WHERE extract(isodow FROM g) < 6
      AND NOT EXISTS (SELECT 1 FROM holidays h WHERE h.company_id = company AND h.holiday_date = g::date);
    SELECT array_agg(e.employee_code) INTO fresh FROM employees e
    WHERE e.company_id = company AND e.employee_code IN ('SP0011', 'SP0015') AND e.user_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM leave_requests r WHERE r.employee_id = e.id);

    FOR d IN
        SELECT * FROM (VALUES
            -- mã NV, loại, ngày đầu, ngày cuối, buổi (đơn một ngày), lý do, trạng thái, lý do từ chối, gửi lúc
            (1, 'SP0011', 'ANNUAL', past[11],     past[10],     'FULL',      'Về quê có việc gia đình', 'APPROVED',
                NULL, past[11] - 6 + TIME '09:10'),
            (2, 'SP0011', 'SICK',   past[4],      past[4],      'FULL',      NULL, 'APPROVED',
                NULL, past[4] + TIME '07:20'),
            (3, 'SP0011', 'ANNUAL', upcoming[9],  upcoming[9],  'FULL',      'Việc riêng', 'REJECTED',
                'Hôm đó tổ in chạy đơn gấp, anh chọn giúp ngày khác nhé.', current_date - 3 + TIME '10:05'),
            (4, 'SP0015', 'ANNUAL', upcoming[6],  upcoming[6],  'FULL',      'Đưa em đi nhập học', 'PENDING',
                NULL, current_date - 2 + TIME '08:45'),
            (5, 'SP0015', 'ANNUAL', upcoming[12], upcoming[12], 'AFTERNOON', NULL, 'PENDING',
                NULL, current_date - 1 + TIME '16:30')
        ) AS v(no, code, type, start_date, end_date, half, reason, status, refusal, sent_at)
        WHERE v.code = ANY (fresh)
        ORDER BY v.no
    LOOP
        SELECT e.id, e.user_id, e.hire_date INTO person FROM employees e
        WHERE e.company_id = company AND e.employee_code = d.code;
        CONTINUE WHEN d.start_date < person.hire_date;
        head_user := CASE d.code WHEN 'SP0011' THEN team_head ELSE workshop_head END;
        first_step := CASE WHEN head_user IS NULL THEN 2 ELSE 1 END;
        decided_at := d.sent_at + INTERVAL '3 hours';

        -- Mở quỹ từng năm theo chính sách (như LeavePolicy.entitledDays) và kiểm tra đủ phép trước khi ghi đơn
        enough := TRUE;
        IF d.type = 'ANNUAL' THEN
            FOR y IN
                SELECT extract(year FROM w.day)::int AS year,
                       sum(CASE d.half WHEN 'FULL' THEN 1 ELSE 0.5 END) AS days
                FROM unnest(upcoming || past) AS w(day)
                WHERE w.day BETWEEN d.start_date AND d.end_date GROUP BY 1
            LOOP
                SELECT * INTO policy FROM leave_policies p
                WHERE p.company_id = company AND p.effective_from_year <= y.year
                ORDER BY p.effective_from_year DESC LIMIT 1;
                WITH opened AS (
                    INSERT INTO leave_balances (employee_id, leave_type_id, year, entitled_days)
                    VALUES (person.id, annual, y.year, round(2 * CASE
                        WHEN extract(year FROM person.hire_date) = y.year THEN
                            policy.base_days * (12 - extract(month FROM person.hire_date)
                                + CASE WHEN extract(day FROM person.hire_date) <= policy.join_cutoff_day
                                       THEN 1 ELSE 0 END) / 12
                        ELSE policy.base_days + policy.seniority_bonus_days
                            * div(extract(year FROM age(make_date(y.year, 12, 31), person.hire_date)),
                                  policy.seniority_step_years)
                        END) / 2)
                    ON CONFLICT (employee_id, leave_type_id, year) DO NOTHING
                    RETURNING id, entitled_days
                )
                INSERT INTO leave_balance_transactions (leave_balance_id, txn_type, days, note, created_at)
                SELECT id, 'ACCRUE', entitled_days, 'Cấp phép năm ' || y.year, d.sent_at FROM opened;
                enough := enough AND (
                    SELECT entitled_days - carried_out_days - (used_days - carried_used_days)
                               - (pending_days - carried_pending_days) >= y.days
                    FROM leave_balances
                    WHERE employee_id = person.id AND leave_type_id = annual AND year = y.year);
            END LOOP;
        END IF;
        CONTINUE WHEN NOT enough;

        INSERT INTO leave_requests (company_id, employee_id, leave_type_id, start_date, start_half, end_date, end_half,
                                    total_days, reason, status, created_at, updated_at)
        SELECT company, person.id, t.id, d.start_date, d.half, d.end_date, d.half,
               (SELECT sum(CASE d.half WHEN 'FULL' THEN 1 ELSE 0.5 END) FROM unnest(upcoming || past) AS w(day)
                WHERE w.day BETWEEN d.start_date AND d.end_date),
               d.reason, d.status, d.sent_at, CASE d.status WHEN 'PENDING' THEN d.sent_at ELSE decided_at END
        FROM leave_types t WHERE t.company_id = company AND t.code = d.type
        RETURNING id INTO request;

        -- Từ chối dừng ở cấp đầu tiên; duyệt đi hết tới cấp 2 (nhân sự)
        INSERT INTO approval_requests (company_id, workflow_id, request_type, reference_id, requester_id, steps,
                                       current_step, status, created_at, completed_at)
        VALUES (company, workflow, 'LEAVE', request, person.user_id, snapshot,
                CASE d.status WHEN 'APPROVED' THEN 2 ELSE first_step END, d.status, d.sent_at,
                CASE d.status WHEN 'PENDING' THEN NULL ELSE decided_at END)
        RETURNING id INTO approval;

        IF first_step = 1 THEN
            INSERT INTO approval_request_approvers (approval_request_id, step_order, user_id)
            VALUES (approval, 1, head_user);
        END IF;
        IF first_step = 2 OR d.status = 'APPROVED' THEN
            INSERT INTO approval_request_approvers (approval_request_id, step_order, user_id)
            SELECT approval, 2, u.id FROM users u JOIN user_roles ur ON ur.user_id = u.id AND ur.role_id = hr_role
            WHERE u.company_id = company AND u.status = 'ACTIVE' AND u.id <> person.user_id;
        END IF;

        IF d.status = 'APPROVED' THEN
            INSERT INTO approval_actions (approval_request_id, step_order, approver_id, decision, acted_at)
            SELECT approval, s.step, CASE s.step WHEN 1 THEN head_user ELSE hr_user END, 'APPROVE',
                   CASE s.step WHEN 1 THEN d.sent_at + INTERVAL '1 hour' ELSE decided_at END
            FROM generate_series(first_step::int, 2) AS s(step);
        ELSIF d.status = 'REJECTED' THEN
            INSERT INTO approval_actions (approval_request_id, step_order, approver_id, decision, comment, acted_at)
            VALUES (approval, first_step, coalesce(head_user, hr_user), 'REJECT', d.refusal, decided_at);
        END IF;

        IF d.type = 'ANNUAL' THEN
            FOR y IN
                SELECT extract(year FROM w.day)::int AS year,
                       sum(CASE d.half WHEN 'FULL' THEN 1 ELSE 0.5 END) AS days
                FROM unnest(upcoming || past) AS w(day)
                WHERE w.day BETWEEN d.start_date AND d.end_date GROUP BY 1
            LOOP
                UPDATE leave_balances
                SET pending_days = pending_days + CASE d.status WHEN 'PENDING' THEN y.days ELSE 0 END,
                    used_days = used_days + CASE d.status WHEN 'APPROVED' THEN y.days ELSE 0 END,
                    version = version + 1
                WHERE employee_id = person.id AND leave_type_id = annual AND year = y.year
                RETURNING id INTO balance;
                INSERT INTO leave_balance_transactions (leave_balance_id, txn_type, days, leave_request_id, created_at)
                VALUES (balance, 'HOLD', y.days, request, d.sent_at);
                IF d.status <> 'PENDING' THEN
                    INSERT INTO leave_balance_transactions (leave_balance_id, txn_type, days, leave_request_id,
                                                            created_at)
                    VALUES (balance, CASE d.status WHEN 'APPROVED' THEN 'DEDUCT' ELSE 'RELEASE' END, y.days, request,
                            decided_at);
                END IF;
            END LOOP;
        END IF;
    END LOOP;
END
$$;
