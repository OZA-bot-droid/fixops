-- 수량 0 부품 요청 (2026-12-04)
--   등록된 부품의 안전 재고·분류·사진 변경만 요청할 때 수량 0 을 허용한다 (부품을 사 달라는 것이 아님).
--   새 부품 요청과 다시 사용 요청은 지금처럼 1 이상.
-- V3 의 열 제약 "quantity > 0" 은 이름을 직접 붙이지 않아 PostgreSQL 이 이름을 지었으므로, 정의로 찾아서 지운다.
DO $$
DECLARE
    c text;
BEGIN
    FOR c IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'part_request'::regclass AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%quantity > 0%'
    LOOP
        EXECUTE format('ALTER TABLE part_request DROP CONSTRAINT %I', c);
    END LOOP;
END $$;

ALTER TABLE part_request
    ADD CONSTRAINT ck_part_request_quantity
        CHECK (quantity > 0 OR (quantity = 0 AND part_id IS NOT NULL AND request_type = 'STOCK'));
