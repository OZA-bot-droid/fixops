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

/**
 * 현재 작업지시의 부품 사용 내역 전체 조회.
 *
 * Inventory의 기존 사용 내역 API 사용.
 * 반환 합계를 포함하여 반환 가능 수량을 계산한다.
 */
export async function listWorkOrderPartUsages(scope, workOrderId, signal) {
  const id = Number(workOrderId);

  if (!Number.isSafeInteger(id) || id <= 0) {
    throw new Error("유효하지 않은 작업지시입니다.");
  }

  const items = [];
  const size = 100;

  let page = 0;
  let totalPages = 1;

  do {
    const result = unwrap(
      await api.get("/inventory/usages", {
        params: {
          ...scopeParams(scope),
          workOrderId: id,
          page,
          size,
        },
        signal,
      }),
    );

    const content = result.content ?? [];

    items.push(...content);

    totalPages = result.totalPages ?? 1;

    page += 1;
  } while (page < totalPages);

  return items.map((usage) => {
    const returned = usage.returnedQuantity ?? 0;

    return {
      usageId: usage.usageId,
      workOrderId: usage.workOrderId,
      partId: usage.partId,
      sku: usage.sku,
      partName: usage.partName,
      quantity: Number(usage.quantity),
      returnedQuantity: Number(usage.returnedQuantity ?? 0),
      usedById: usage.usedBy,
      occurredAt: usage.occurredAt,
      returnable: Number(usage.quantity) - Number(usage.returnedQuantity ?? 0),
    };
  });
}

/**
 * 미사용 부품 반환.
 *
 * 기존 Inventory 반환 처리 API를 사용한다.
 */
export async function returnWorkOrderPartUsage(scope, body, operationKey) {
  if (!operationKey) {
    throw new Error("멱등성 키가 필요합니다.");
  }

  const usageId = Number(body.usageId);
  const quantity = Number(body.quantity);

  if (!Number.isSafeInteger(usageId) || usageId <= 0) {
    throw new Error("유효하지 않은 사용 기록입니다.");
  }

  if (!Number.isSafeInteger(quantity) || quantity <= 0) {
    throw new Error("반환 수량을 확인해 주세요.");
  }

  return unwrap(
    await api.post(
      "/inventory/returns",
      {
        usageId,
        quantity,
        reason: body.reason?.trim() || "작업 완료 전 미사용 부품 반환",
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

export async function fetchWorkOrderPartImage(scope, partId, signal) {
  const id = Number(partId);

  if (!Number.isSafeInteger(id) || id <= 0) {
    throw new Error("유효하지 않은 부품입니다.");
  }

  const response = await api.get(`/inventory/parts/${id}/image`, {
    params: scopeParams(scope),
    responseType: "blob",
    signal,
  });

  return response.data;
}
