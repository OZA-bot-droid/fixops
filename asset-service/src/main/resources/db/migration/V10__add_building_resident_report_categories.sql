-- 주민 신고에서 선택할 공동주택 수리 유형을 기본 카테고리로 제공한다.
ALTER TABLE asset_category_default
    ADD COLUMN public_reportable BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE asset_category
    ADD COLUMN public_reportable BOOLEAN NOT NULL DEFAULT FALSE;

-- 주민이 신고할 수 있는 공용시설은 수리 유형과 구분해 별도 표시한다.
UPDATE asset_category_default
SET public_reportable = TRUE
WHERE industry_type = 'BUILDING'
  AND name IN ('승강기', 'CCTV', '주차차단기', '어린이놀이시설', '공용조명');

UPDATE asset_category
SET public_reportable = TRUE
WHERE industry_type = 'BUILDING'
  AND name IN ('승강기', 'CCTV', '주차차단기', '어린이놀이시설', '공용조명');

INSERT INTO asset_category_default (industry_type, name, code)
VALUES
    ('BUILDING', '배관·누수', 'PLMB'),
    ('BUILDING', '욕실·배수', 'BATH'),
    ('BUILDING', '난방', 'HEAT'),
    ('BUILDING', '전기', 'ELEC'),
    ('BUILDING', '문·창문', 'DOOR'),
    ('BUILDING', '기타', 'ETC')
ON CONFLICT DO NOTHING;

-- 이미 기본 카테고리 초기화가 끝난 공동주택 조직에도 새 유형을 추가한다.
INSERT INTO asset_category (organization_id, industry_type, name, code)
SELECT organizations.organization_id, defaults.industry_type, defaults.name, defaults.code
FROM (
    SELECT DISTINCT organization_id
    FROM asset_category
    WHERE industry_type = 'BUILDING'
) organizations
CROSS JOIN asset_category_default defaults
WHERE defaults.industry_type = 'BUILDING'
  AND defaults.name IN ('배관·누수', '욕실·배수', '난방', '전기', '문·창문', '기타')
ON CONFLICT DO NOTHING;
