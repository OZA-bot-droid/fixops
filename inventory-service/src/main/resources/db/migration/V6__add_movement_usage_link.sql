-- D14 보상 원장: 반납(STOCK_RETURN) 원장이 어느 사용 기록(part_usage)을 되돌리는지 연결한다.
-- 사용한 양보다 많이 반납하지 못하게 "이 사용의 반납 합계"를 계산하는 데 쓴다. 입고·사용·조정 원장은 비워 둔다.
ALTER TABLE stock_movement ADD COLUMN usage_id BIGINT REFERENCES part_usage (id);
CREATE INDEX idx_stock_movement_usage ON stock_movement (usage_id) WHERE usage_id IS NOT NULL;
