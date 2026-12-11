import { useEffect, useRef, useState } from "react";

import { Alert, Button, Field } from "../../../components/ui";

import { ActionModal } from "./ActionModal";

import {
  listWorkOrderParts,
  registerWorkOrderPartUsage,
} from "../api/workOrderInventoryApi";

import { inventoryErrorMessage } from "../../inventory/inventoryApi";

import { WorkOrderPartImage } from "./WorkOrderPartImage";

import { RegisteredPartUsages } from "./RegisteredPartUsages";

const MAX_ITEMS = 20;
const PAGE_SIZE = 100;

let rowSeq = 0;

/**
 * 신규 부품 선택 줄
 */
function newRow() {
  return {
    rowId: ++rowSeq,
    partId: "",
    quantity: 1,
    choosing: true,
  };
}

/**
 * 작업지시 상세 화면 전용 부품 사용 등록 모달.
 *
 * Inventory의 기존 부품 사용 등록 방식을 따르되,
 * 작업지시는 현재 작업지시로 고정한다.
 */
export function OrderPartUsageModal({
  workOrder,
  actor, // 현재 로그인한 기술자 ID
  inventoryCaps, // 기존 Inventory 권한 정보
  scope,
  onClose,
  onSuccess,
}) {
  const organizationId = scope.organizationId;
  const complexId = scope.complexId;

  const [parts, setParts] = useState([]);
  const [rows, setRows] = useState(() => [newRow()]);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [errorPartId, setErrorPartId] = useState(null);

  const [revision, setRevision] = useState(0);

  const reloadLock = useRef(false);

  /**
   * 활성 부품 목록 조회.
   * 부품이 100개를 초과하면 다음 페이지까지 조회한다.
   */
  useEffect(() => {
    const controller = new AbortController();

    reloadLock.current = true;
    setLoading(true);
    setError("");

    async function loadParts() {
      try {
        const allParts = [];

        let page = 0;
        let totalPages = 1;

        do {
          const result = await listWorkOrderParts(
            {
              organizationId,
              complexId,
            },
            {
              page,
              size: PAGE_SIZE,
            },
            controller.signal,
          );

          if (controller.signal.aborted) {
            return;
          }

          allParts.push(...(result?.content ?? []));

          totalPages = result?.totalPages ?? 1;

          page += 1;
        } while (page < totalPages);

        const uniqueParts = [
          ...new Map(allParts.map((part) => [String(part.id), part])).values(),
        ];

        setParts(uniqueParts.filter((part) => part.status !== "INACTIVE"));
      } catch (err) {
        if (!controller.signal.aborted) {
          setError(inventoryErrorMessage(err));
          setParts([]);
        }
      } finally {
        if (!controller.signal.aborted) {
          reloadLock.current = false;
          setLoading(false);
        }
      }
    }

    loadParts();

    return () => {
      controller.abort();
    };
  }, [organizationId, complexId, revision]);

  /**
   * 부품 ID로 조회된 부품 찾기
   */
  function findPart(id) {
    return parts.find((part) => String(part.id) === String(id));
  }

  const chosenIds = rows.map((row) => row.partId).filter(Boolean);

  /**
   * 선택 가능한 부품이 남아있는지 확인
   */
  const canAddRow =
    !loading &&
    !error &&
    rows.length < MAX_ITEMS &&
    parts.some(
      (part) => part.quantity > 0 && !chosenIds.includes(String(part.id)),
    );

  /**
   * 부품 선택 줄 수정
   */
  function updateRow(rowId, patch) {
    setRows((previous) =>
      previous.map((row) => (row.rowId === rowId ? { ...row, ...patch } : row)),
    );

    setErrorPartId(null);
  }

  /**
   * 부품 선택
   */
  function pickPart(rowId, partId) {
    const value = String(partId);

    setRows((previous) => {
      const duplicated = previous.some(
        (row) => row.rowId !== rowId && row.partId === value,
      );

      if (value && duplicated) {
        return previous;
      }

      return previous.map((row) =>
        row.rowId === rowId
          ? {
              ...row,
              partId: value,
              quantity: 1,
              choosing: !value,
            }
          : row,
      );
    });

    setErrorPartId(null);
  }

  /**
   * 부품 선택 줄 추가
   */
  function addRow() {
    setRows((previous) => {
      if (previous.length >= MAX_ITEMS) {
        return previous;
      }

      return [...previous, newRow()];
    });
  }

  /**
   * 부품 선택 줄 삭제.
   * 마지막 줄은 빈 선택 칸으로 초기화한다.
   */
  function removeRow(rowId) {
    setRows((previous) =>
      previous.length === 1
        ? [newRow()]
        : previous.filter((row) => row.rowId !== rowId),
    );

    setErrorPartId(null);
  }

  /**
   * 수량 - / + 조절
   */
  function step(row, delta) {
    const part = findPart(row.partId);

    if (!part || part.quantity <= 0) {
      return;
    }

    const current = Number(row.quantity) || 0;

    const next = Math.min(Math.max(1, current + delta), part.quantity);

    updateRow(row.rowId, {
      quantity: next,
    });
  }

  /**
   * 부품 목록 재조회
   */
  function reloadParts() {
    if (reloadLock.current) {
      return;
    }

    reloadLock.current = true;

    setLoading(true);
    setError("");

    setRevision((value) => value + 1);
  }

  /**
   * Batch API 요청 데이터 생성
   */
  function buildRequest() {
    setErrorPartId(null);

    if (loading || reloadLock.current) {
      throw new Error("부품 목록 조회가 완료될 때까지 기다려 주세요.");
    }

    if (error) {
      throw new Error("부품 목록을 다시 조회해 주세요.");
    }

    const workOrderId = Number(workOrder.id);

    if (!Number.isSafeInteger(workOrderId) || workOrderId <= 0) {
      throw new Error("유효하지 않은 작업지시입니다.");
    }

    const selected = rows.filter((row) => row.partId);

    if (selected.length === 0) {
      throw new Error("사용할 부품을 1개 이상 선택해 주세요.");
    }

    if (selected.length > MAX_ITEMS) {
      throw new Error("부품은 최대 20종까지 등록할 수 있습니다.");
    }

    const usedIds = new Set();

    const items = selected.map((row) => {
      const part = findPart(row.partId);

      const partId = Number(row.partId);
      const quantity = Number(row.quantity);

      if (!Number.isSafeInteger(partId) || partId <= 0 || !part) {
        setErrorPartId(row.partId);

        throw new Error("사용 가능한 부품인지 확인해 주세요.");
      }

      if (usedIds.has(partId)) {
        setErrorPartId(row.partId);

        throw new Error("동일한 부품을 중복 등록할 수 없습니다.");
      }

      usedIds.add(partId);

      if (!Number.isSafeInteger(quantity) || quantity <= 0) {
        setErrorPartId(row.partId);

        throw new Error(`${part.name}: 사용 수량을 확인해 주세요.`);
      }

      if (quantity > part.quantity) {
        setErrorPartId(row.partId);

        throw new Error(
          `${part.name}: 재고(${part.quantity})보다 많이 사용할 수 없습니다.`,
        );
      }

      return {
        partId,
        quantity,
      };
    });

    return {
      workOrderId,
      items,
    };
  }

  /**
   * Inventory Batch API 호출
   */
  async function execute(body, key) {
    try {
      return await registerWorkOrderPartUsage(
        {
          organizationId,
          complexId,
        },
        body,
        key,
      );
    } catch (err) {
      const badId = err?.response?.data?.error?.details?.partId;

      if (badId != null) {
        setErrorPartId(String(badId));
      }

      throw err;
    }
  }

  return (
    <ActionModal
      title="부품 사용 등록"
      description={
        "현재 작업지시에 사용할 부품을 등록합니다. " +
        "여러 부품은 한 번에 처리됩니다."
      }
      idempotent
      build={buildRequest}
      execute={execute}
      formatError={(err) =>
        err?.response
          ? inventoryErrorMessage(err)
          : err?.message || "부품 사용 등록에 실패했습니다."
      }
      onClose={onClose}
      onSuccess={onSuccess}
    >
      {/* 작업지시는 현재 상세 페이지로 고정 */}
      <Field
        label="작업지시"
        value={`WO-${workOrder.id} · ${workOrder.title}`}
        readOnly
      />

      {/* 기존 부품 사용 등록 내역 */}
      <RegisteredPartUsages
        workOrderId={workOrder.id}
        actor={actor}
        inventoryCaps={inventoryCaps}
        scope={scope}
      />

      {error && <Alert tone="error">{error}</Alert>}

      {loading && (
        <p className="text-sm text-fixops-muted" role="status">
          부품 목록을 불러오는 중…
        </p>
      )}

      {!loading && !error && (
        <div className="grid gap-2">
          <div className="flex items-center justify-between">
            <p className="text-[13px] font-semibold">
              사용할 부품{" "}
              <span className="font-normal text-fixops-muted">
                ({chosenIds.length}종)
              </span>
            </p>
          </div>

          {rows.map((row, index) => (
            <UsageRow
              key={row.rowId}
              scope={scope}
              row={row}
              index={index}
              parts={parts}
              part={findPart(row.partId)}
              takenIds={chosenIds.filter((id) => id !== row.partId)}
              invalid={errorPartId != null && errorPartId === row.partId}
              onPick={(partId) => pickPart(row.rowId, partId)}
              onChange={(patch) => updateRow(row.rowId, patch)}
              onStep={(delta) => step(row, delta)}
              onRemove={() => removeRow(row.rowId)}
              canRemove={rows.length > 1 || !!row.partId}
            />
          ))}

          {/* 기존 Inventory와 동일한 추가 버튼 */}
          <button
            type="button"
            onClick={addRow}
            disabled={!canAddRow}
            className="h-[46px] rounded-[9px] border border-dashed border-fixops-primary text-[14px] font-semibold text-fixops-primary disabled:border-fixops-border disabled:text-fixops-muted"
          >
            + 부품 추가
          </button>

          {parts.length === 0 && (
            <p className="text-sm text-fixops-muted">
              사용할 수 있는 부품이 없습니다.
            </p>
          )}
        </div>
      )}

      {/* 재고 목록 재조회 */}
      <div className="flex justify-end">
        <Button
          type="button"
          variant="secondary"
          size="sm"
          disabled={loading}
          onClick={reloadParts}
        >
          {loading ? "조회 중…" : "재고 새로고침"}
        </Button>
      </div>
    </ActionModal>
  );
}

/**
 * 개별 부품 선택 줄.
 *
 * 기존 Inventory UsePartModal의 부품 추가 UX를
 * WorkOrder 전용 컴포넌트에서 사용한다.
 */
function UsageRow({
  scope,
  row,
  index,
  parts,
  part,
  takenIds,
  invalid,
  onPick,
  onChange,
  onStep,
  onRemove,
  canRemove,
}) {
  const max = part?.quantity ?? 0;
  const qty = Number(row.quantity);

  const box = `
    min-w-0 rounded-xl border p-2
    ${
      invalid
        ? "border-fixops-danger bg-red-50"
        : "border-fixops-border bg-fixops-background"
    }
  `;

  const removeButton = canRemove && (
    <button
      type="button"
      onClick={onRemove}
      aria-label={`부품 ${index + 1} 줄 삭제`}
      className="grid h-8 w-8 shrink-0 place-items-center rounded-full text-base text-fixops-muted hover:bg-white"
    >
      ✕
    </button>
  );

  /**
   * 부품 선택 전 또는 기존 부품 변경 중
   */
  if (!part || row.choosing) {
    return (
      <div className={`${box} flex items-center gap-2`}>
        <div className="min-w-0 flex-1">
          <Field
            label={`부품 ${index + 1}`}
            as="select"
            searchable
            value={row.partId}
            onChange={(e) => onPick(e.target.value)}
          >
            <option value="">부품을 선택하세요</option>

            {parts.map((p) => {
              const taken = takenIds.includes(String(p.id));

              return (
                <option
                  key={p.id}
                  value={p.id}
                  disabled={p.quantity <= 0 || taken}
                >
                  {p.sku} · {p.name} (재고 {p.quantity})
                  {taken ? " · 이미 추가됨" : ""}
                </option>
              );
            })}
          </Field>
        </div>

        {part ? (
          <Button
            type="button"
            size="sm"
            variant="secondary"
            className="mt-6 shrink-0"
            onClick={() =>
              onChange({
                choosing: false,
              })
            }
          >
            취소
          </Button>
        ) : (
          <div className="mt-6">{removeButton}</div>
        )}
      </div>
    );
  }

  /**
   * 부품 선택 완료 상태
   */
  return (
    <div className={`${box} flex items-center gap-2`}>
      {/* 부품 이미지 */}
      <div className="h-10 w-10 shrink-0 overflow-hidden max-[359px]:hidden rounded-lg border border-fixops-border bg-white">
        <WorkOrderPartImage part={part} scope={scope} />{" "}
      </div>

      {/* 부품 이름을 누르면 변경 가능 */}
      <button
        type="button"
        onClick={() =>
          onChange({
            choosing: true,
          })
        }
        title="눌러서 다른 부품으로 변경"
        className="min-w-0 flex-1 rounded-md px-1 py-0.5 text-left hover:bg-white"
      >
        <p className="truncate text-[11px] text-fixops-muted">
          {part.sku} · 재고 {part.quantity}
        </p>

        <p className="truncate text-[13px] font-semibold underline decoration-dotted decoration-fixops-muted underline-offset-2">
          {part.name}
        </p>
      </button>

      {/* 수량 조절 */}
      <div
        className="flex shrink-0 items-center gap-1"
        role="group"
        aria-label={`${part.name} 사용 수량`}
      >
        <button
          type="button"
          onClick={() => onStep(-1)}
          disabled={qty <= 1}
          aria-label="1개 줄이기"
          className="grid h-9 w-9 place-items-center rounded-lg border border-fixops-border bg-white text-lg disabled:opacity-40"
        >
          −
        </button>

        <input
          type="number"
          inputMode="numeric"
          min="1"
          step="1"
          max={max || undefined}
          value={row.quantity}
          aria-label="사용 수량"
          onChange={(e) =>
            onChange({
              quantity: e.target.value,
            })
          }
          className="h-9 w-12 rounded-lg border border-fixops-border bg-white text-center [appearance:textfield] [&::-webkit-inner-spin-button]:appearance-none [&::-webkit-outer-spin-button]:appearance-none text-[14px] font-semibold outline-none focus:border-fixops-primary focus:ring-2 focus:ring-blue-100"
        />

        <button
          type="button"
          onClick={() => onStep(1)}
          disabled={qty >= max}
          aria-label="1개 늘리기"
          className="grid h-9 w-9 place-items-center rounded-lg border border-fixops-border bg-white text-lg disabled:opacity-40"
        >
          +
        </button>
      </div>

      {removeButton}
    </div>
  );
}
