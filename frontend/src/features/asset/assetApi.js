import api from "../../api/client";

const scope = (organizationId, complexId) => ({
  organizationId,
  ...(complexId != null ? { complexId } : {}),
});

// 조직과 단지 범위에 속한 설비 목록을 조회한다. 공장은 complexId를 생략한다.
export async function listAssets(organizationId, complexId, signal) {
  const { data } = await api.get("/assets", { params: scope(organizationId, complexId), signal });
  if (!Array.isArray(data)) throw new Error("INVALID_RESPONSE");
  return data;
}

export async function listAssetCategories(organizationId, industryType, complexId, signal) {
  const { data } = await api.get("/assets/categories", {
    params: { ...scope(organizationId, complexId), industryType },
    signal,
  });
  if (!Array.isArray(data)) throw new Error("INVALID_RESPONSE");
  return data;
}

export async function createAsset(organizationId, complexId, values) {
  const { data } = await api.post("/assets", {
    ...values,
    organizationId,
    complexId: complexId ?? null,
  });
  return data;
}

// 같은 설비를 여러 설치 위치에 한 번에 등록한다.
export async function createAssets(organizationId, complexId, values) {
  const { data } = await api.post("/assets/bulk", {
    ...values,
    organizationId,
    complexId: complexId ?? null,
  });
  if (!Array.isArray(data)) throw new Error("INVALID_RESPONSE");
  return data;
}

export async function updateAsset(organizationId, complexId, id, values) {
  const { data } = await api.patch(`/assets/${id}`, values, {
    params: scope(organizationId, complexId),
  });
  return data;
}
