-- 작업지시별 예약 주체
ALTER TABLE work_order
    ADD COLUMN booking_owner_role VARCHAR(20);

-- 신고 기반이 아닌 기존 작업은 관리자 예약
UPDATE work_order w
SET booking_owner_role = 'ADMIN'
WHERE NOT EXISTS (SELECT 1
                  FROM report r
                  WHERE r.work_order_id = w.id);

-- 허용된 예약 주체 검증
ALTER TABLE work_order
    ADD CONSTRAINT chk_work_order_booking_owner_role
        CHECK (
            booking_owner_role IN (
                                   'ADMIN',
                                   'USER',
                                   'TECHNICIAN'
                )
            );