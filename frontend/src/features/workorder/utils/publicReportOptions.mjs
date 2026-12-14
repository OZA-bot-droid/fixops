// Asset의 두 기존 조회 계약을 조합한다. 카테고리를 하드코딩하지 않는다.
const validId = (id) => {
  const n = Number(id);
  if (!Number.isSafeInteger(n) || n <= 0) throw new Error("조회 ID가 올바르지 않습니다.");
  return n;
};
const validLabel = (value) =>
  typeof value === "string" && value.trim().length > 0 && value.length <= 200;

export function buildPublicReportOptions(categories, assets, organizationId, homeLocationId) {
  if (!Array.isArray(categories) || !Array.isArray(assets)) {
    throw new Error("공용시설 조회 응답이 올바르지 않습니다.");
  }

  const org = validId(organizationId);
  const home = validId(homeLocationId);
  const ids = new Set();
  const byName = new Map();
  const publicCategories = categories.map((row) => {
    const id = validId(row?.id);
    if (validId(row?.organizationId) !== org || row.industryType !== "BUILDING" ||
        ids.has(id) || !validLabel(row.name) || byName.has(row.name)) {
      throw new Error("공용시설 종류 조회 응답이 올바르지 않습니다.");
    }
    ids.add(id);
    byName.set(row.name, true);
    return { key: row.name, name: row.name };
  });

  const seen = new Set();
  const publicAssets = [];
  for (const row of assets) {
    const id = validId(row?.id), locationId = validId(row?.locationId);
    if (seen.has(id) || locationId === home || !validLabel(row.name) ||
        !validLabel(row.locationName) || !validLabel(row.categoryName)) {
      throw new Error("공용설비 조회 응답이 올바르지 않습니다.");
    }
    seen.add(id);

    // report-options의 서버 인가/필터 결과가 실제 신고 후보의 기준이다.
    // canonical 공용시설 종류 외에 COMMON_AREA에서 허용된 종류도 표시한다.
    if (!byName.has(row.categoryName)) {
      byName.set(row.categoryName, true);
      publicCategories.push({ key: row.categoryName, name: row.categoryName });
    }
    publicAssets.push({ id, name: row.name, locationId, locationName: row.locationName,
      categoryName: row.categoryName, categoryKey: row.categoryName });
  }

  return { categories: publicCategories, assets: publicAssets };
}

export function assetsForCategory(assets, categoryKey) {
  if (categoryKey == null || categoryKey === "") return [];
  return assets.filter((asset) => asset.categoryKey === categoryKey);
}
