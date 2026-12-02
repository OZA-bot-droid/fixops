-- 부품 요청 종류 (2026-12-02)
--   STOCK      : 부품을 사 달라는 요청 (기존 요청은 모두 이것)
--   REACTIVATE : 사용 중지된 부품을 다시 쓰게 해 달라는 요청 (기술자 → 관리자). 승인하면 부품이 ACTIVE 가 된다
--                수량은 의미가 없어 1 로 저장한다 (quantity > 0 제약을 그대로 두기 위해)
ALTER TABLE part_request
    ADD COLUMN request_type VARCHAR(16) NOT NULL DEFAULT 'STOCK'
        CHECK (request_type IN ('STOCK', 'REACTIVATE'));

-- 같은 부품의 다시 사용 요청은 처리 전(REQUESTED) 한 건만. 동시에 눌러도 DB 가 막는다
CREATE UNIQUE INDEX uq_part_request_reactivate_pending
    ON part_request (part_id)
    WHERE request_type = 'REACTIVATE' AND status = 'REQUESTED';
