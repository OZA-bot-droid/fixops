-- 부품 요청의 입고 완료 기록 (2026-12-03)
--   승인된 요청으로 입고를 등록하면, 그 입고 원장 행과 시각을 요청에 남긴다.
--   화면은 이 값으로 [입고 등록 →] 대신 "입고 완료"를 보여 주고, 같은 요청으로 두 번 입고하는 것을 막는다.
ALTER TABLE part_request
    ADD COLUMN received_movement_id BIGINT REFERENCES stock_movement (id),
    ADD COLUMN received_at          TIMESTAMPTZ;
