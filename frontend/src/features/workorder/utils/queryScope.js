// 목록 조회 범위는 서버로 전달한다. 공장의 complexId는 쿼리에서 생략한다.
export function listScope(ctx) {
  const { organizationId, complexId } = ctx.scope;
  const params = { organizationId };
  if (complexId != null) params.complexId = complexId;
  if (ctx.role === "USER" && ctx.building) {
    const id = ctx.residentLocationId;
    if (!Number.isSafeInteger(id) || id <= 0)
      throw new Error("본인 세대 장소 ID를 먼저 선택하세요.");
    params.locationId = id;
  }
  return params;
}

// 서버가 신규 범위 계약을 반영하지 않은 경우 잘못된 페이지를 표시하지 않는다.
// 이 검사는 보안 경계가 아니다. 실제 데이터 접근 권한은 반드시 서버에서 제한한다.
export function assertListScope(data, params) {
  if (!Array.isArray(data?.content))
    throw new Error("목록 응답 형식이 올바르지 않습니다.");
  const same = (a, b) =>
    a == null || b == null ? a == null && b == null : String(a) === String(b);
  if (
    data.content.some(
      (row) =>
        !same(row.organizationId, params.organizationId) ||
        !same(row.complexId, params.complexId) ||
        (params.locationId != null && params.includePublicFacilities !== true &&
          !same(row.locationId, params.locationId)),
    )
  ) {
    throw new Error(
      "서버 목록 조회 범위가 요청과 일치하지 않습니다. 인증 연동 및 목록 API 수정 여부를 확인하세요.",
    );
  }
  return data;
}
