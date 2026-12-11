import { canReturnOwnUsage } from "../../inventory/inventoryPermissionPolicy.mjs";

/**
 * 동일한 부품의 사용 내역을 하나로 합산한다.
 *
 * 반환 요청에는 기존 usageId가 필요하므로
 * 원본 사용 기록도 유지한다.
 */
export function groupPartUsages(usages, actor, inventoryCaps) {
  const groups = new Map();

  for (const usage of usages) {
    const usedById = usage.usedById ?? usage.usedBy;

    // 본인이 등록한 부품 사용 기록인지 확인
    const isOwn =
      actor != null && usedById != null && String(usedById) === String(actor);

    // 타인이 등록한 사용 기록은 제외
    if (!isOwn) {
      continue;
    }

    const key = String(usage.partId);

    const quantity = Number(usage.quantity);

    const returnedQuantity = Number(usage.returnedQuantity ?? 0);

    if (
      !Number.isSafeInteger(quantity) ||
      quantity < 0 ||
      !Number.isSafeInteger(returnedQuantity) ||
      returnedQuantity < 0 ||
      returnedQuantity > quantity
    ) {
      throw new Error("올바르지 않은 부품 사용 수량입니다.");
    }

    const remaining = quantity - returnedQuantity;

    const normalized = {
      ...usage,
      usedById,
      quantity,
      returnedQuantity,
      returnable: remaining,
    };

    // 기존 Inventory 반환 권한 정책 유지
    const returnAllowed = canReturnOwnUsage(normalized, actor, inventoryCaps);

    if (!groups.has(key)) {
      groups.set(key, {
        partId: usage.partId,
        sku: usage.sku,
        partName: usage.partName,

        quantity: 0,
        returnedQuantity: 0,
        currentQuantity: 0,
        returnable: 0,

        usages: [],
        ownUsages: [],
      });
    }

    const group = groups.get(key);

    group.quantity += quantity;
    group.returnedQuantity += returnedQuantity;
    group.currentQuantity += remaining;

    group.usages.push(normalized);

    if (returnAllowed) {
      group.returnable += remaining;

      group.ownUsages.push(normalized);
    }
  }

  return Array.from(groups.values()).sort((a, b) =>
    String(a.sku ?? "").localeCompare(String(b.sku ?? "")),
  );
}

/**
 * 부품별 입력 수량을 실제 usageId별 반환 요청으로 변환한다.
 *
 * 먼저 등록된 사용 기록부터 반환한다.
 */
export function buildPartReturnPlan(groups, quantities) {
  const plan = [];

  const allowedPartIds = new Set(groups.map((group) => String(group.partId)));

  for (const key of Object.keys(quantities)) {
    if (!allowedPartIds.has(key)) {
      throw new Error("반환할 수 없는 부품이 포함되어 있습니다.");
    }
  }

  for (const group of groups) {
    const key = String(group.partId);

    const rawQuantity = quantities[key] ?? "0";

    const requestedQuantity = Number(rawQuantity);

    if (
      String(rawQuantity).trim() === "" ||
      !Number.isSafeInteger(requestedQuantity) ||
      requestedQuantity < 0 ||
      requestedQuantity > group.returnable
    ) {
      throw new Error(`${group.partName}: 반환 가능 수량을 확인해 주세요.`);
    }

    if (requestedQuantity === 0) {
      continue;
    }

    let remaining = requestedQuantity;

    const ownUsages = [...group.ownUsages].sort((a, b) => {
      const dateA = Date.parse(a.occurredAt);
      const dateB = Date.parse(b.occurredAt);

      if (Number.isFinite(dateA) && Number.isFinite(dateB) && dateA !== dateB) {
        return dateA - dateB;
      }

      return Number(a.usageId) - Number(b.usageId);
    });

    for (const usage of ownUsages) {
      if (remaining === 0) {
        break;
      }

      const quantity = Math.min(remaining, usage.returnable);

      if (quantity <= 0) {
        continue;
      }

      plan.push({
        usageId: usage.usageId,
        partId: group.partId,
        partName: group.partName,
        quantity,
        reason: "작업 완료 전 미사용 부품 반환",
      });

      remaining -= quantity;
    }

    if (remaining !== 0) {
      throw new Error(`${group.partName}: 반환 가능 수량이 부족합니다.`);
    }
  }

  return plan;
}
