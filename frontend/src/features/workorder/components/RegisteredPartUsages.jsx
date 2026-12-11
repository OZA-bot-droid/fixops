import { useEffect, useState } from "react";

import { Alert, Button } from "../../../components/ui";

import { listWorkOrderPartUsages } from "../api/workOrderInventoryApi";

import { groupPartUsages } from "../utils/partReturnPlan.mjs";

import { message } from "../utils/errors";

/**
 * 현재 작업지시의 기존 부품 사용 내역 조회.
 *
 * 작업 완료 모달과 동일하게
 * 본인이 등록한 부품 사용 내역을 부품별로 합산한다.
 *
 * 조회 전용이며 부품 반환 기능은 제공하지 않는다.
 */
export function RegisteredPartUsages({
  workOrderId,
  actor,
  inventoryCaps,
  scope,
}) {
  const { organizationId, complexId } = scope;

  const [usages, setUsages] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);

  // =====================================================
  // 1. 기존 부품 사용 내역 조회
  // =====================================================

  useEffect(() => {
    const controller = new AbortController();

    setLoading(true);
    setUsages([]);
    setError("");

    async function load() {
      try {
        const result = await listWorkOrderPartUsages(
          {
            organizationId,
            complexId,
          },
          workOrderId,
          controller.signal,
        );

        if (controller.signal.aborted) {
          return;
        }

        setUsages(result);
      } catch (e) {
        if (!controller.signal.aborted) {
          setError(message(e));
        }
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      }
    }

    load();

    return () => controller.abort();
  }, [organizationId, complexId, workOrderId, revision]);

  // =====================================================
  // 2. 동일한 부품 사용 내역 합산
  // =====================================================

  let groups = [];
  let groupError = "";

  try {
    groups = groupPartUsages(usages, actor, inventoryCaps);
  } catch (e) {
    groupError = e.message;
  }

  // =====================================================
  // 3. 기존 부품 사용 내역 표시
  // =====================================================

  return (
    <details
      className="
      rounded-xl
      border border-fixops-border p-3
    "
    >
      {/* 기존 부품 사용 내역 접기 / 펼치기 */}
      <summary
        className="
        cursor-pointer
        text-sm font-bold
      "
      >
        기존 부품 사용 내역 ({groups.length}종)
      </summary>

      <div className="mt-3 grid gap-2">
        {/* 최신 정보 조회 */}
        <div className="flex justify-end">
          <Button
            type="button"
            variant="secondary"
            disabled={loading}
            onClick={() => setRevision((previous) => previous + 1)}
          >
            {loading ? "조회 중…" : "최신 정보 조회"}
          </Button>
        </div>

        {/* 조회 중 */}
        {loading ? (
          <p role="status" className="text-sm text-fixops-muted">
            부품 사용 내역을 조회하고 있습니다.
          </p>
        ) : error || groupError ? (
          /* 조회 오류 */
          <Alert tone="error">{error || groupError}</Alert>
        ) : groups.length === 0 ? (
          /* 기존 사용 내역이 없는 경우 */
          <p className="text-sm text-fixops-muted">
            본인이 등록한 부품 사용 내역이 없습니다.
          </p>
        ) : (
          /* 기존 부품 사용 내역 목록 */
          <div
            className="
            grid max-h-[32vh] gap-2
            overflow-y-auto
          "
          >
            {groups.map((group) => (
              <div
                key={group.partId}
                className="
                grid gap-2 rounded-lg
                bg-fixops-background p-3
              "
              >
                {/* 부품명 및 현재 사용 수량 */}
                <div
                  className="
                  flex items-center
                  justify-between gap-3
                "
                >
                  <div className="min-w-0">
                    <p className="text-xs text-fixops-muted">{group.sku}</p>

                    <p className="truncate text-sm font-semibold">
                      {group.partName}
                    </p>
                  </div>

                  {/* 현재 사용 수량만 표시 */}
                  <div className="shrink-0 text-right">
                    <p className="text-xs text-fixops-muted">현재 사용</p>

                    <p className="font-bold">{group.currentQuantity}개</p>
                  </div>
                </div>

                {/* 상세 사용 이력: 기본 접힘 */}
                <details
                  className="
                  border-t border-fixops-border
                  pt-2
                "
                >
                  <summary
                    className="
                    cursor-pointer text-xs
                    text-fixops-muted
                  "
                  >
                    상세 사용 이력 ({group.usages.length}건)
                  </summary>

                  <div className="mt-2 grid gap-2">
                    {group.usages.map((usage) => (
                      <div
                        key={usage.usageId}
                        className="
                        rounded-lg bg-white
                        p-2 text-xs
                      "
                      >
                        <p>사용 기록 #{usage.usageId}</p>

                        <p>
                          등록 {usage.quantity}개{" / "}
                          반환 {usage.returnedQuantity}개
                        </p>
                      </div>
                    ))}
                  </div>
                </details>
              </div>
            ))}
          </div>
        )}
      </div>
    </details>
  );
}
