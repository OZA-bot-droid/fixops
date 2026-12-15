// 보고서 조회 전용: 반환 권한 및 등록자와 관계없이 조회 가능한 작업의 순사용 수량을 합산한다.
export function summarizeReportPartUsages(usages, workOrderId) {
  const groups = new Map();

  for (const usage of usages) {
    if (String(usage.workOrderId) !== String(workOrderId)) {
      throw new Error("작업지시와 부품 사용 내역이 일치하지 않습니다.");
    }

    const partId = String(usage.partId ?? "");
    const quantity = Number(usage.quantity);
    const returned = Number(usage.returnedQuantity ?? 0);
    if (
      !partId ||
      !Number.isSafeInteger(quantity) ||
      !Number.isSafeInteger(returned) ||
      quantity < 0 ||
      returned < 0 ||
      returned > quantity
    ) {
      throw new Error("올바르지 않은 부품 사용 수량입니다.");
    }

    const group = groups.get(partId) ?? {
      partId,
      sku: usage.sku,
      partName: usage.partName || "이름 미등록 부품",
      currentQuantity: 0,
    };
    group.currentQuantity += quantity - returned;
    if (!Number.isSafeInteger(group.currentQuantity)) {
      throw new Error("올바르지 않은 부품 사용 수량입니다.");
    }
    groups.set(partId, group);
  }

  return [...groups.values()]
    .filter((part) => part.currentQuantity > 0)
    .sort((a, b) => String(a.sku ?? "").localeCompare(String(b.sku ?? "")));
}
