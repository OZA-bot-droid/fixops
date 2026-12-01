-- 기본 카테고리 원본을 조직 생성 시점과 분리해 저장한다.
CREATE TABLE asset_category_default (
    industry_type VARCHAR(20) NOT NULL,
    name VARCHAR(100) NOT NULL,
    CONSTRAINT pk_asset_category_default PRIMARY KEY (industry_type, name),
    CONSTRAINT chk_asset_category_default_industry CHECK (industry_type IN ('BUILDING', 'FACTORY'))
);

INSERT INTO asset_category_default (industry_type, name)
VALUES
    ('BUILDING', '승강기'),
    ('BUILDING', '보일러·열교환기'),
    ('BUILDING', '급수펌프'),
    ('BUILDING', '배수·집수정펌프'),
    ('BUILDING', '급탕순환펌프'),
    ('BUILDING', '저수조'),
    ('BUILDING', '공조기·환기팬'),
    ('BUILDING', '비상발전기'),
    ('BUILDING', '변압기·수배전반'),
    ('BUILDING', '소화펌프'),
    ('BUILDING', '화재수신반'),
    ('BUILDING', 'CCTV'),
    ('BUILDING', '주차차단기'),
    ('BUILDING', '어린이놀이시설'),
    ('BUILDING', '공용조명'),
    ('FACTORY', '머시닝센터(MCT)'),
    ('FACTORY', 'CNC 선반'),
    ('FACTORY', '범용 선반'),
    ('FACTORY', '밀링기'),
    ('FACTORY', '연삭기'),
    ('FACTORY', '방전기'),
    ('FACTORY', '프레스'),
    ('FACTORY', '사출성형기'),
    ('FACTORY', '레이저 절단기'),
    ('FACTORY', '절곡기'),
    ('FACTORY', '용접기'),
    ('FACTORY', '용접로봇'),
    ('FACTORY', '자동 조립기'),
    ('FACTORY', '체결기'),
    ('FACTORY', '충진기'),
    ('FACTORY', '포장기'),
    ('FACTORY', '컨베이어'),
    ('FACTORY', '호이스트'),
    ('FACTORY', '비전검사기'),
    ('FACTORY', '삼차원측정기(CMM)'),
    ('FACTORY', '에어컴프레서'),
    ('FACTORY', '칠러'),
    ('FACTORY', '집진기'),
    ('FACTORY', '보일러'),
    ('FACTORY', '공조·환기설비'),
    ('FACTORY', '급수·배수펌프'),
    ('FACTORY', '전기·제어반');

-- 조직별 기본 분류는 한 번만 복사해, 이후 사용자가 조정한 목록을 보존한다.
CREATE TABLE asset_category_initialization (
    organization_id BIGINT NOT NULL,
    industry_type VARCHAR(20) NOT NULL,
    initialized_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_asset_category_initialization PRIMARY KEY (organization_id, industry_type),
    CONSTRAINT chk_asset_category_initialization_industry CHECK (industry_type IN ('BUILDING', 'FACTORY'))
);

-- V4까지 생성된 조직별 목록은 이미 초기화된 것으로 기록한다.
INSERT INTO asset_category_initialization (organization_id, industry_type)
SELECT DISTINCT organization_id, industry_type
FROM asset_category
ON CONFLICT (organization_id, industry_type) DO NOTHING;
