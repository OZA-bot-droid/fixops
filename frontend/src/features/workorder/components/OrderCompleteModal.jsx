import { useEffect, useMemo, useRef, useState } from "react";

import { Alert, Button, Field, Modal } from "../../../components/ui";
import { AnimatedAccordion } from "./AnimatedAccordion";

import { orders } from "../api/workOrderApi";

import {
  listWorkOrderPartUsages,
  returnWorkOrderPartUsage,
} from "../api/workOrderInventoryApi";

import {
  groupPartUsages,
  buildPartReturnPlan,
} from "../utils/partReturnPlan.mjs";

import { message } from "../utils/errors";
import {
  completionReportValid,
  normalizeCompletionReport,
  COMPLETION_REPORT_MAX,
} from "../utils/completionReport.mjs";

/**
 * 서버에서 처리됐지만 응답이 유실되었을 가능성이 있는 오류
 */
function isAmbiguousError(error) {
  const status = error.response?.status;

  return !error.response || status === 408 || status >= 500;
}

export function OrderCompleteModal({
  workOrder,
  actor,
  inventoryCaps,
  scope,
  onClose,
  onSuccess,
}) {
  // 최신 작업지시 정보
  const [currentOrder, setCurrentOrder] = useState(workOrder);

  // 부품 사용 내역 및 반환 수량
  const [usages, setUsages] = useState([]);
  const [quantities, setQuantities] = useState({});
  const [usageExpanded, setUsageExpanded] = useState(false);

  const [loading, setLoading] = useState(true);
  const [loaded, setLoaded] = useState(false);
  const [busy, setBusy] = useState(false);
  const [confirmed, setConfirmed] = useState(false);
  const [failureCause, setFailureCause] = useState("");
  const [workContent, setWorkContent] = useState("");

  const [error, setError] = useState("");
  const [progress, setProgress] = useState("");
  const [notice, setNotice] = useState("");

  const [revision, setRevision] = useState(0);
  const [retryRequired, setRetryRequired] = useState(false);
  const [completionBlocked, setCompletionBlocked] = useState(false);

  const [open, setOpen] = useState(true);

  const closing = useRef(false);
  const exitResult = useRef(null);
  const refreshRequired = useRef(false);

  // 중복 클릭 방지
  const lock = useRef(false);

  // 완료 API 중복 실행 방지
  const completed = useRef(false);

  // 반환 요청과 멱등성 키를 보존한다.
  const transaction = useRef(null);

  const organizationId = scope.organizationId;
  const complexId = scope.complexId;

  /**
   * 부품 사용 내역 조회
   */
  /**
   * 최신 작업지시 및 부품 사용 내역 조회
   */
  useEffect(() => {
    const controller = new AbortController();

    setLoading(true);
    setLoaded(false);
    setError("");
    setConfirmed(false);

    async function load() {
      try {
        // 작업지시와 부품 사용 내역을 함께 조회
        const [latestOrder, result] = await Promise.all([
          orders.detail(workOrder.id, controller.signal),

          listWorkOrderPartUsages(
            {
              organizationId,
              complexId,
            },
            workOrder.id,
            controller.signal,
          ),
        ]);

        if (controller.signal.aborted) {
          return;
        }

        // 최신 작업 상태 검증
        if (latestOrder.status !== "IN_PROGRESS") {
          throw new Error("진행 중인 작업만 완료할 수 있습니다.");
        }

        // 현재 담당 기술자 검증
        if (String(latestOrder.assignedTo) !== String(actor)) {
          throw new Error("본인에게 배정된 작업만 완료할 수 있습니다.");
        }

        // 최신 조직 및 단지 검증
        if (
          String(latestOrder.organizationId) !== String(organizationId) ||
          String(latestOrder.complexId ?? "") !== String(complexId ?? "")
        ) {
          throw new Error("현재 업무 범위에 속하지 않는 작업지시입니다.");
        }

        // 최신 작업지시 정보 반영
        setCurrentOrder(latestOrder);

        // 최신 부품 사용 내역 반영
        setUsages(result);

        // 반환 예정 수량 초기화
        setQuantities({});

        // 조회 완료
        setLoaded(true);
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
  }, [organizationId, complexId, workOrder.id, actor, revision]);

  /**
   * 동일한 부품 사용 내역 합산
   */
  const grouped = useMemo(() => {
    try {
      return {
        groups: groupPartUsages(usages, actor, inventoryCaps),
        error: "",
      };
    } catch (e) {
      return {
        groups: [],
        error: e.message,
      };
    }
  }, [usages, actor, inventoryCaps]);

  const groups = grouped.groups;

  /**
   * 전체 등록 수량
   */
  const totalRegistered = groups.reduce(
    (sum, group) => sum + group.quantity,
    0,
  );

  /**
   * 이미 반환된 수량
   */
  const totalReturned = groups.reduce(
    (sum, group) => sum + group.returnedQuantity,
    0,
  );

  /**
   * 현재 사용자 입력 반환 계획 검증
   */
  const planned = useMemo(() => {
    try {
      return {
        items: buildPartReturnPlan(groups, quantities),
        error: "",
      };
    } catch (e) {
      return {
        items: [],
        error: e.message,
      };
    }
  }, [groups, quantities]);

  /**
   * 이번 작업 완료 시 반환 예정 수량
   */
  const totalPlanned = planned.items.reduce(
    (sum, item) => sum + item.quantity,
    0,
  );

  /**
   * 반환 완료 이후 최종 사용 예정 수량
   */
  const finalUsed = totalRegistered - totalReturned - totalPlanned;

  /**
   * 반환 수량 변경
   */
  function changeQuantity(partId, value) {
    if (lock.current || transaction.current || completionBlocked) {
      return;
    }

    setQuantities((previous) => ({
      ...previous,
      [String(partId)]: String(value),
    }));

    // 수량 변경 시 최종 확인을 다시 받는다.
    setConfirmed(false);
    setError("");
  }

  /**
   * 부품 사용 내역 새로고침
   */
  function reload() {
    if (lock.current || transaction.current || completionBlocked) {
      return;
    }

    setRevision((previous) => previous + 1);
  }

  /**
   * 모달 닫기
   */
  function close() {
    if (lock.current || transaction.current || closing.current) {
      return;
    }

    closing.current = true;
    setOpen(false);
  }

  async function handleExited() {
    const result = exitResult.current;

    exitResult.current = null;

    if (result !== null) {
      try {
        await onSuccess(result.data);
      } catch (e) {
        console.error("[작업 완료 모달] 성공 콜백 오류:", e);

        onClose({ refresh: true });
      }

      return;
    }

    onClose({
      refresh: refreshRequired.current,
    });
  }

  /**
   * 실패 후 최신 정보 조회
   *
   * 이미 성공한 반환은 취소되지 않는다.
   */
  function resetAfterFailure() {
    transaction.current = null;

    setRetryRequired(false);
    setConfirmed(false);
    setProgress("");

    setNotice(
      "이미 성공한 부품 반환은 유지됩니다. " +
        "최신 내역을 확인한 후 다시 진행해 주세요.",
    );

    setRevision((previous) => previous + 1);
  }

  /**
   * 미사용 부품 일괄 반환 및 작업 완료
   */
  async function completeWorkOrder() {
    if (
      lock.current ||
      closing.current ||
      completed.current ||
      completionBlocked ||
      loading ||
      !loaded ||
      grouped.error
    ) {
      return;
    }

    // 최초 실행인 경우 최종 사용자 확인 필수
    if (
      !transaction.current &&
      (!confirmed ||
        !completionReportValid(failureCause, workContent) ||
        planned.error ||
        error)
    ) {
      return;
    }

    lock.current = true;

    setBusy(true);
    setError("");

    let phase = "prepare";

    try {
      /**
       * 최초 실행 시에만 반환 계획 및 멱등성 키 생성
       *
       * 재시도 시 기존 요청 내용을 유지한다.
       */
      if (!transaction.current) {
        const items = buildPartReturnPlan(groups, quantities);

        transaction.current = {
          // 반환 재시도 중에는 동일한 작업 보고서를 유지한다.
          completionReport: normalizeCompletionReport(
            failureCause,
            workContent,
          ),
          items: items.map((item) => ({
            ...item,

            operationKey: `return-${crypto.randomUUID()}`,

            done: false,
          })),
        };
      }

      const tx = transaction.current;

      const requestScope = {
        organizationId,
        complexId,
      };

      // 최신 작업지시 조회
      const latestOrder = await orders.detail(workOrder.id);

      // 작업 상태 검증
      if (latestOrder.status !== "IN_PROGRESS") {
        throw new Error("진행 중인 작업만 완료할 수 있습니다.");
      }

      // 담당 기술자 검증
      if (String(latestOrder.assignedTo) !== String(actor)) {
        throw new Error("본인에게 배정된 작업만 완료할 수 있습니다.");
      }

      // 마지막 최신 정보 조회 이후 작업지시 변경 여부 검증
      if (latestOrder.version !== currentOrder.version) {
        throw new Error(
          "작업지시 정보가 변경되었습니다. 최신 정보를 다시 조회해 주세요.",
        );
      }

      // 예약 정보 누락 시 안전하게 중단
      if (!latestOrder.bookingSummary) {
        throw new Error("방문 예약 상태를 확인할 수 없습니다.");
      }

      const bookingState = latestOrder.bookingSummary.state;

      // 기존 일정 협의 중인 예약은 완료 불가
      if (["PENDING", "COUNTER_PROPOSED"].includes(bookingState)) {
        throw new Error("방문 일정 협의가 진행 중입니다.");
      }

      // 확정 예약은 시작 시각 검증
      if (bookingState === "CONFIRMED") {
        const startTime = Date.parse(latestOrder.bookingSummary.startAt);

        if (!Number.isFinite(startTime) || Date.now() < startTime) {
          throw new Error(
            "방문 예약 시작 시각 이후에 작업을 완료할 수 있습니다.",
          );
        }
      }

      refreshRequired.current = true;

      /**
       * 사용 기록별 순차 반환
       */

      phase = "return";

      for (let i = 0; i < tx.items.length; i++) {
        const item = tx.items[i];

        // 이미 성공한 반환은 재실행하지 않는다.
        if (item.done) {
          continue;
        }

        setProgress(
          `미사용 부품 반환 중 (${i + 1}/${tx.items.length})` +
            ` · ${item.partName} ${item.quantity}개`,
        );

        await returnWorkOrderPartUsage(
          requestScope,
          {
            usageId: item.usageId,
            quantity: item.quantity,
            reason: item.reason,
          },
          item.operationKey,
        );

        item.done = true;
      }

      /**
       * 모든 반환 요청 성공 이후에만
       * WorkOrder 상태 변경 API 실행
       */
      phase = "complete";

      setProgress("작업 완료 처리 중…");

      const result = await orders.status(workOrder.id, {
        status: "COMPLETED",
        expectedVersion: latestOrder.version,
        ...tx.completionReport,
      });

      completed.current = true;

      transaction.current = null;

      setRetryRequired(false);
      setCompletionBlocked(true);
      setProgress("작업 완료 처리 성공");

      // 성공 결과 임시 저장
      exitResult.current = {
        data: result,
      };

      // 공통 닫기 애니메이션 시작
      closing.current = true;
      setOpen(false);
    } catch (e) {
      /**
       * Inventory 반환 오류
       */
      if (phase === "return") {
        if (isAmbiguousError(e)) {
          // 같은 요청과 멱등성 키로 재시도
          setRetryRequired(true);

          setError(
            `${message(e)} ` +
              "반환 결과가 불명확합니다. " +
              "동일 요청 재시도를 눌러 주세요.",
          );
        } else {
          // 명시적으로 실패한 경우 최신 사용 내역 조회
          resetAfterFailure();

          setNotice(
            `${message(e)} ` +
              "일부 반환이 이미 성공했을 수 있습니다. " +
              "최신 사용 내역을 확인해 주세요.",
          );
        }
      } else if (phase === "complete") {
        /**
         * 부품 반환 이후 작업 완료 요청 실패
         * 이미 성공한 부품 반환은 재실행하지 않는다.
         */

        const hasReturnedParts =
          transaction.current?.items.some((item) => item.done) ?? false;

        transaction.current = null;

        setRetryRequired(false);
        setCompletionBlocked(true);
        setConfirmed(false);
        setQuantities({});
        setProgress("");

        setError(
          `${message(e)} ` +
            (hasReturnedParts ? "부품 반환은 처리되었으나 " : "") +
            (isAmbiguousError(e)
              ? "작업 완료 결과를 확인할 수 없습니다. "
              : "작업 완료에 실패했습니다. ") +
            "모달을 닫고 최신 작업지시 상태와 " +
            "부품 사용 내역을 확인한 후 다시 진행해 주세요.",
        );
      } else {
        transaction.current = null;

        setRetryRequired(false);
        setError(message(e));
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  // 입력 및 제출 방지 조건
  const inputDisabled =
    !open || busy || loading || retryRequired || completionBlocked;

  const submitDisabled =
    !open ||
    busy ||
    loading ||
    !loaded ||
    completionBlocked ||
    !!grouped.error ||
    (!retryRequired &&
      (!confirmed ||
        !completionReportValid(failureCause, workContent) ||
        !!planned.error ||
        !!error));

  return (
    <Modal
      open={open}
      title="작업 완료"
      description={
        "미사용 부품의 반환 수량과 작업 보고서를 확인한 후 완료해 주세요."
      }
      onClose={close}
      onExited={handleExited}
    >
      <form
        className="grid gap-4"
        onSubmit={(e) => {
          e.preventDefault();

          completeWorkOrder();
        }}
      >
        {/* 작업지시 기본 정보 */}
        <div className="rounded-xl bg-fixops-background p-4">
          <p className="text-xs text-fixops-muted">WO-{currentOrder.id}</p>

          <p className="font-bold">{currentOrder.title}</p>
        </div>

        {/* 수량 요약 */}
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          <div className="rounded-xl bg-fixops-background p-3">
            <p className="text-xs text-fixops-muted">등록 수량</p>

            <p className="text-lg font-bold">{totalRegistered}개</p>
          </div>

          <div className="rounded-xl bg-fixops-background p-3">
            <p className="text-xs text-fixops-muted">기존 반환</p>

            <p className="text-lg font-bold">{totalReturned}개</p>
          </div>

          <div className="rounded-xl bg-fixops-background p-3">
            <p className="text-xs text-fixops-muted">반환 예정</p>

            <p className="text-lg font-bold text-emerald-600">
              {totalPlanned}개
            </p>
          </div>

          <div className="rounded-xl bg-fixops-background p-3">
            <p className="text-xs text-fixops-muted">최종 사용 예정</p>

            <p className="text-lg font-bold">{finalUsed}개</p>
          </div>
        </div>

        {/* 부품 사용 내역: 공통 아코디언, 기본 접힘 */}
        <AnimatedAccordion
          expanded={usageExpanded}
          onToggle={() => setUsageExpanded((previous) => !previous)}
          summary={
            <span className="min-w-0 font-semibold">
              부품 사용 내역{" "}
              <span className="text-xs font-normal text-fixops-muted">
                ({loading ? "조회 중…" : `${groups.length}종`})
              </span>
            </span>
          }
        >
          <div className="grid min-w-0 gap-3 border-t border-fixops-border p-4">
            <div className="flex justify-end">
              <Button
                type="button"
                variant="secondary"
                disabled={inputDisabled}
                onClick={reload}
              >
                {loading ? "조회 중…" : "최신 정보 조회"}
              </Button>
            </div>

            {loading && (
              <p className="py-5 text-center text-sm text-fixops-muted">
                부품 사용 내역을 조회하고 있습니다.
              </p>
            )}

            {!loading && loaded && !grouped.error && groups.length === 0 && (
              <div className="rounded-xl border border-fixops-border p-4 text-sm">
                본인이 등록한 부품 사용 내역이 없습니다.
              </div>
            )}

            {!loading &&
              groups.map((group) => {
                const key = String(group.partId);

                const quantity = quantities[key] ?? "0";

                const number = Number(quantity);

                const valid =
                  quantity.trim() !== "" &&
                  Number.isSafeInteger(number) &&
                  number >= 0 &&
                  number <= group.returnable;

                const finalQuantity =
                  group.currentQuantity - (valid ? number : 0);

                return (
                  <div key={key} className="grid gap-3 rounded-xl border border-fixops-border p-4">
                    {/* 부품명 및 SKU */}
                    <div>
                      <p className="text-xs text-fixops-muted">{group.sku}</p>

                      <p className="font-bold">{group.partName}</p>
                    </div>

                    {/* 합산된 부품 사용 수량 */}
                    <div className="grid grid-cols-3 gap-2">
                      <div>
                        <p className="text-xs text-fixops-muted">등록 수량</p>

                        <p className="font-semibold">{group.quantity}개</p>
                      </div>

                      <div>
                        <p className="text-xs text-fixops-muted">반환 가능</p>

                        <p className="font-semibold text-emerald-600">
                          {group.returnable}개
                        </p>
                      </div>

                      <div>
                        <p className="text-xs text-fixops-muted">최종 사용</p>

                        <p className="font-semibold">{finalQuantity}개</p>
                      </div>
                    </div>

                    {/* 본인 부품 반환 수량 입력 */}
                    {group.returnable > 0 ? (
                      <div className="grid gap-2 border-t border-fixops-border pt-3">
                        <div className="flex justify-between gap-2">
                          <label
                            htmlFor={`return-${key}`}
                            className="text-sm font-medium"
                          >
                            미사용 반환 수량
                          </label>

                          <span className="text-xs text-fixops-muted">
                            최대 {group.returnable}개
                          </span>
                        </div>

                        <div className="flex items-center gap-2">
                          <Button
                            type="button"
                            variant="secondary"
                            disabled={inputDisabled || !valid || number <= 0}
                            onClick={() =>
                              changeQuantity(group.partId, number - 1)
                            }
                          >
                            −
                          </Button>

                          <input
                            id={`return-${key}`}
                            type="number"
                            min={0}
                            max={group.returnable}
                            step={1}
                            value={quantity}
                            disabled={inputDisabled}
                            onChange={(e) =>
                              changeQuantity(group.partId, e.target.value)
                            }
                            className={
                              "min-w-0 flex-1 rounded-lg " +
                              "border border-fixops-border px-3 py-2 text-center " +
                              "disabled:opacity-50"
                            }
                          />

                          <Button
                            type="button"
                            variant="secondary"
                            disabled={
                              inputDisabled ||
                              !valid ||
                              number >= group.returnable
                            }
                            onClick={() =>
                              changeQuantity(group.partId, number + 1)
                            }
                          >
                            +
                          </Button>

                          <Button
                            type="button"
                            variant="secondary"
                            disabled={inputDisabled}
                            onClick={() =>
                              changeQuantity(group.partId, group.returnable)
                            }
                          >
                            전량
                          </Button>
                        </div>

                        {!valid && (
                          <p className="text-xs text-red-600">
                            0부터 {group.returnable}까지의 정수를 입력해 주세요.
                          </p>
                        )}
                      </div>
                    ) : (
                      <p className="text-xs text-fixops-muted">
                        현재 반환 가능한 수량이 없습니다.
                      </p>
                    )}

                    {/* 상세 사용 이력 — 필요시 펼쳐 확인 */}
                    <details className="border-t border-fixops-border pt-2">
                      <summary className="cursor-pointer text-xs text-fixops-muted">
                        상세 사용 이력 ({group.usages.length}건)
                      </summary>

                      <div className="mt-2 grid gap-2">
                        {group.usages.map((usage) => (
                          <div
                            key={usage.usageId}
                            className="rounded-lg bg-fixops-background p-2 text-xs"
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
                );
              })}
          </div>
        </AnimatedAccordion>

        {/* 기술자가 작성하는 내부 작업 보고서 */}
        <div className="grid gap-3 rounded-xl border border-fixops-border p-4">
          <h3 className="font-semibold">작업 보고서</h3>
          <p className="text-xs text-fixops-muted">
            관리자와 담당 기술자가 확인하는 내부 보고서입니다.
          </p>
          <Field
            label="고장 원인"
            as="textarea"
            required
            maxLength={COMPLETION_REPORT_MAX}
            value={failureCause}
            disabled={inputDisabled}
            placeholder="점검 결과 확인된 고장 원인을 입력하세요."
            onChange={(e) => {
              setFailureCause(e.target.value);
              setConfirmed(false);
            }}
          />
          <p className="text-right text-xs text-fixops-muted">
            {failureCause.length}/{COMPLETION_REPORT_MAX}자
          </p>
          <Field
            label="작업 내용"
            as="textarea"
            required
            maxLength={COMPLETION_REPORT_MAX}
            value={workContent}
            disabled={inputDisabled}
            placeholder="수리·교체 등 실제 수행한 작업과 점검 결과를 입력하세요."
            onChange={(e) => {
              setWorkContent(e.target.value);
              setConfirmed(false);
            }}
          />
          <p className="text-right text-xs text-fixops-muted">
            {workContent.length}/{COMPLETION_REPORT_MAX}자
          </p>
        </div>

        {/* 오류 메시지 */}
        {(error || grouped.error || planned.error) && (
          <Alert tone="error">{error || grouped.error || planned.error}</Alert>
        )}

        {notice && <Alert tone="error">{notice}</Alert>}

        {/* 일괄 반환 진행 상태 */}
        {progress && (
          <p aria-live="polite" className="text-sm text-fixops-muted">
            {progress}
          </p>
        )}

        {/* 최종 사용자 확인 */}
        <label className={"flex items-start gap-2 rounded-xl border p-3"}>
          <input
            type="checkbox"
            checked={confirmed}
            disabled={
              inputDisabled ||
              !loaded ||
              !completionReportValid(failureCause, workContent) ||
              !!grouped.error ||
              !!planned.error
            }
            onChange={(e) => setConfirmed(e.target.checked)}
          />

          <span className="text-sm">
            작업 보고서와 부품 사용·반환 내역을 확인했으며 작업 완료에
            동의합니다.
          </span>
        </label>

        {/* 하단 버튼 */}
        <div className="flex flex-wrap justify-end gap-2">
          <Button
            type="button"
            variant="secondary"
            disabled={!open || busy || retryRequired}
            onClick={close}
          >
            {completionBlocked ? "닫고 최신 정보 확인" : "취소"}
          </Button>

          <Button type="submit" disabled={submitDisabled}>
            {busy
              ? "처리 중…"
              : retryRequired
                ? "동일 요청 재시도"
                : totalPlanned > 0
                  ? `${totalPlanned}개 반환 및 작업 완료`
                  : "작업 완료 확정"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
