-- =====================================================
-- 공장 조직 지원을 위한 complex_id 선택값 변경
-- =====================================================

-- 1. 신고 단지 ID NOT NULL 해제
ALTER TABLE report
    ALTER COLUMN complex_id DROP NOT NULL;

-- 2. 작업지시 단지 ID NOT NULL 해제
ALTER TABLE work_order
    ALTER COLUMN complex_id DROP NOT NULL;


-- =====================================================
-- 3. 신고 ID 검증 제약조건 변경
-- =====================================================

ALTER TABLE report
DROP
CONSTRAINT chk_report_positive_ids;

ALTER TABLE report
    ADD CONSTRAINT chk_report_positive_ids
        CHECK (
            organization_id > 0
                AND (complex_id IS NULL OR complex_id > 0)
                AND location_id > 0
                AND reported_by > 0
            );


-- =====================================================
-- 4. 작업지시 ID 검증 제약조건 변경
-- =====================================================

ALTER TABLE work_order
DROP
CONSTRAINT chk_work_order_positive_ids;

ALTER TABLE work_order
    ADD CONSTRAINT chk_work_order_positive_ids
        CHECK (
            organization_id > 0
                AND (complex_id IS NULL OR complex_id > 0)
                AND location_id > 0
                AND reported_by > 0
                AND (asset_id IS NULL OR asset_id > 0)
                AND (assigned_to IS NULL OR assigned_to > 0)
            );