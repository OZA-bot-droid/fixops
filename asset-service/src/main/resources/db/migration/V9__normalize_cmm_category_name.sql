-- V5 이름에 이미 포함된 MCT·CMM 약어만 이름에서 빼고, 별도 코드로 표시한다.
UPDATE asset_category_default
SET name = '머시닝센터'
WHERE industry_type = 'FACTORY' AND name = '머시닝센터(MCT)';

UPDATE asset_category_default
SET name = '삼차원 측정기'
WHERE industry_type = 'FACTORY' AND name IN ('삼차원측정기(CMM)', '삼차원 측정기(CMM)');

UPDATE asset_category
SET name = '머시닝센터'
WHERE industry_type = 'FACTORY' AND name = '머시닝센터(MCT)';

UPDATE asset_category
SET name = '삼차원 측정기'
WHERE industry_type = 'FACTORY' AND name IN ('삼차원측정기(CMM)', '삼차원 측정기(CMM)');
