-- 즉시 확정 예약은 협의 만료 시각이 필요하지 않음
ALTER TABLE maintenance_schedule
    ALTER COLUMN negotiation_expires_at DROP NOT NULL;


-- 최초 예약 기본 상태 변경
ALTER TABLE maintenance_schedule
    ALTER COLUMN status SET DEFAULT 'CONFIRMED';


-- 실제 예약 요청 사항 보존
ALTER TABLE maintenance_schedule
    ADD COLUMN request_reason TEXT;