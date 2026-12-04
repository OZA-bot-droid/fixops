-- 작업지시 예상 방문 소요시간 추가
ALTER TABLE work_order
    ADD COLUMN estimated_duration_minutes INTEGER
        NOT NULL DEFAULT 60;


-- 예상 방문 소요시간 범위 및 단위 제한
ALTER TABLE work_order
    ADD CONSTRAINT chk_work_order_estimated_duration
        CHECK (
            estimated_duration_minutes BETWEEN 30 AND 480
                AND estimated_duration_minutes % 30 = 0
    );