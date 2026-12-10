import api, { unwrap } from "../../../api/client";

/**
 * WorkOrder 상세 화면에서 사용하는 Inventory 연동 API.
 *
 * Inventory 서비스의 기존 전역 scope를 변경하지 않고
 * 현재 조직 및 단지를 명시적으로 전달한다.
 */
function scopeParams(scope) {
  const organizationId = Number(scope.organizationId);

  if (!Number.isSafeInteger(organizationId) || organizationId <= 0) {
    throw new Error("유효하지 않은 조직입니다.");
  }

  const params = {
    organizationId,
  };

  if (scope.complexId != null) {
    const complexId = Number(scope.complexId);

    if (!Number.isSafeInteger(complexId) || complexId <= 0) {
      throw new Error("유효하지 않은 단지입니다.");
    }

    params.complexId = complexId;
  }

  return params;
}

/**
 * 활성 부품 목록 조회
 */
export async function listWorkOrderParts(
  scope,
  { q = "", page = 0, size = 20 } = {},
  signal,
) {
  return unwrap(
    await api.get("/inventory/parts", {
      params: {
        ...scopeParams(scope),
        q: q.trim() || undefined,
        status: "ACTIVE",
        lowStockOnly: false,
        page,
        size,
        sort: "sku,asc",
      },
      signal,
    }),
  );
}

/**
 * 현재 작업지시에 사용한 부품 일괄 등록
 */
export async function registerWorkOrderPartUsage(scope, body, idempotencyKey) {
  if (!idempotencyKey) {
    throw new Error("멱등성 키가 필요합니다.");
  }

  const operationKey = `usage-batch-${idempotencyKey}`;

  return unwrap(
    await api.post(
      "/inventory/usages/batch",
      {
        workOrderId: body.workOrderId,
        items: body.items,
        operationKey,
      },
      {
        params: scopeParams(scope),
        headers: {
          "Idempotency-Key": operationKey,
        },
      },
    ),
  );
}
