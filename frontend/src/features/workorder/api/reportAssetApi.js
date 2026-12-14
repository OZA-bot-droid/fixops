import api from "../../../api/client";

// 신고 화면의 공용설비 목록 조회. Asset의 기존 API를 사용한다.
export async function listReportAssets(organizationId, complexId, signal) {
  const { data } = await api.get("/assets/report-options", {
    params: { organizationId, complexId },
    signal,
  });
  if (!Array.isArray(data)) throw new Error("INVALID_RESPONSE");
  return data;
}

// 기존 공용시설 종류 API를 그대로 사용한다.
export async function listPublicFacilityCategories(organizationId, complexId, signal) {
  const { data } = await api.get("/assets/public-facility-categories", {
    params: { organizationId, complexId },
    signal,
  });
  if (!Array.isArray(data)) throw new Error("INVALID_RESPONSE");
  return data;
}
