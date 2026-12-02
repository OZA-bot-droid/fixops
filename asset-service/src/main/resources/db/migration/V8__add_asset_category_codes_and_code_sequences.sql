-- 카테고리 약어를 저장해 새 설비 관리번호 생성에 사용한다.
ALTER TABLE asset_category_default ADD COLUMN code VARCHAR(12);
ALTER TABLE asset_category ADD COLUMN code VARCHAR(12);

UPDATE asset_category_default SET code = CASE name
    WHEN '승강기' THEN 'EL'
    WHEN '보일러·열교환기' THEN 'BLRHE'
    WHEN '급수펌프' THEN 'WP'
    WHEN '배수·집수정펌프' THEN 'DSP'
    WHEN '급탕순환펌프' THEN 'HWP'
    WHEN '저수조' THEN 'WT'
    WHEN '공조기·환기팬' THEN 'AHUEF'
    WHEN '비상발전기' THEN 'EG'
    WHEN '변압기·수배전반' THEN 'TRSWBD'
    WHEN '소화펌프' THEN 'FP'
    WHEN '화재수신반' THEN 'FACP'
    WHEN 'CCTV' THEN 'CCTV'
    WHEN '주차차단기' THEN 'BARR'
    WHEN '어린이놀이시설' THEN 'PLAY'
    WHEN '공용조명' THEN 'LTG'
    WHEN '머시닝센터(MCT)' THEN 'MCT'
    WHEN 'CNC 선반' THEN 'CNC'
    WHEN '범용 선반' THEN 'LTH'
    WHEN '밀링기' THEN 'MIL'
    WHEN '연삭기' THEN 'GRD'
    WHEN '방전기' THEN 'EDM'
    WHEN '프레스' THEN 'PRS'
    WHEN '사출성형기' THEN 'INJ'
    WHEN '레이저 절단기' THEN 'LSR'
    WHEN '절곡기' THEN 'BND'
    WHEN '용접기' THEN 'WLD'
    WHEN '용접로봇' THEN 'WDR'
    WHEN '자동 조립기' THEN 'ASM'
    WHEN '체결기' THEN 'FAS'
    WHEN '충진기' THEN 'FIL'
    WHEN '포장기' THEN 'PKG'
    WHEN '컨베이어' THEN 'CNV'
    WHEN '호이스트' THEN 'HST'
    WHEN '비전검사기' THEN 'VIS'
    WHEN '삼차원측정기(CMM)' THEN 'CMM'
    WHEN '에어컴프레서' THEN 'CMP'
    WHEN '칠러' THEN 'CHL'
    WHEN '집진기' THEN 'DCT'
    WHEN '보일러' THEN 'BLR'
    WHEN '공조·환기설비' THEN 'HVAC'
    WHEN '급수·배수펌프' THEN 'WDP'
    WHEN '전기·제어반' THEN 'CTRL'
END;

-- 기존 조직별 카테고리는 기본 목록 약어를 적용하고, 사용자 정의 카테고리는 충돌하지 않는 코드를 만든다.
UPDATE asset_category category
SET code = COALESCE(
    (SELECT default_category.code
       FROM asset_category_default default_category
      WHERE default_category.industry_type = category.industry_type
        AND default_category.name = category.name),
    'CUS' || upper(substr(md5(category.id::text || ':' || category.organization_id::text), 1, 8))
);

ALTER TABLE asset_category_default ALTER COLUMN code SET NOT NULL;
ALTER TABLE asset_category ALTER COLUMN code SET NOT NULL;
ALTER TABLE asset_category_default
    ADD CONSTRAINT uq_asset_category_default_industry_code UNIQUE (industry_type, code);
ALTER TABLE asset_category
    ADD CONSTRAINT uq_asset_category_org_industry_code UNIQUE (organization_id, industry_type, code);

-- 단지·조직 및 카테고리별 순번은 DB에서 원자적으로 올려 동시 등록에도 중복되지 않게 한다.
CREATE TABLE asset_code_sequence (
    organization_id BIGINT NOT NULL,
    site_code VARCHAR(40) NOT NULL,
    category_id BIGINT NOT NULL REFERENCES asset_category(id),
    last_number BIGINT NOT NULL,
    CONSTRAINT pk_asset_code_sequence PRIMARY KEY (organization_id, site_code, category_id),
    CONSTRAINT chk_asset_code_sequence_positive CHECK (last_number > 0)
);

-- 공장 루트 위치에서 사업자등록번호를 한 번 입력해 설비 코드에 재사용한다.
ALTER TABLE location
    ADD COLUMN business_registration_number VARCHAR(10);

ALTER TABLE location
    ADD CONSTRAINT chk_location_business_registration_number
    CHECK (business_registration_number IS NULL OR business_registration_number ~ '^[0-9]{10}$');

ALTER TABLE location
    ADD CONSTRAINT chk_location_business_registration_number_root
    CHECK (business_registration_number IS NULL OR (location_type = 'FACTORY' AND parent_id IS NULL));

-- 기존 번호 누락 데이터는 유지하되, 앞으로 생성·수정되는 공장 루트는 번호를 필수로 한다.
ALTER TABLE location
    ADD CONSTRAINT chk_factory_root_requires_business_registration_number
    CHECK (location_type <> 'FACTORY' OR parent_id IS NOT NULL OR business_registration_number IS NOT NULL)
    NOT VALID;
