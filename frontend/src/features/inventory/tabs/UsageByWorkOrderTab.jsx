import { useEffect, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { listParts, listUsagesPage } from "../inventoryApi";
import { Pagination, Table, formatTime } from "../inventoryUi";
import UsePartModal from "./UsePartModal";
import ReturnModal, { UsedQuantity, canReturn } from "./ReturnModal";
import useLoad, { PAGE_SIZE, usePage } from "./useLoad";

/**
 * ADMIN · 작업별 부품 사용 (Figma 26)
 *   사용 내역 조회: ✅ GET /inventory/usages?workOrderId= (D12)
 *   사용 등록    : ✅ POST /inventory/usages/batch (여러 부품 한 번에, 창 안에서 [+ 부품 추가], 2026-12-07)
 */
export default function UsageByWorkOrderTab() {
  const [workOrderId, setWorkOrderId] = useState("");
  const [open, setOpen] = useState(false);
  const [returning, setReturning] = useState(null);   // 반납할 사용 기록 (D14, 내가 기록한 것만)
  const [notice, setNotice] = useState("");
  const [page, setPage, fixEmpty] = usePage(workOrderId);   // 작업지시 번호를 바꾸면 1쪽부터
  const usages = useLoad((signal) => listUsagesPage({ workOrderId, page, size: PAGE_SIZE }, signal), [workOrderId, page]);
  useEffect(() => fixEmpty(usages.data), [usages.data, fixEmpty]);
  const parts = useLoad((signal) => listParts({ status: "ACTIVE", size: 100 }, signal), [open]);

  const columns = [
    { key: "workOrder", label: "작업지시", className: "font-semibold", render: (u) => <>WO-{u.workOrderId} <span className="font-normal text-fixops-muted">{u.workOrderTitle}</span></> },
    { key: "partName", label: "부품" },
    { key: "quantity", label: "수량", render: (u) => <UsedQuantity usage={u} /> },
    { key: "memberName", label: "사용자" },
    { key: "occurredAt", label: "사용 시각", render: (u) => formatTime(u.occurredAt) },
    { key: "actions", label: "", className: "text-right", render: (u) => canReturn(u)
      ? <Button variant="secondary" size="sm" onClick={() => setReturning(u)}>반납</Button> : null },
  ];

  return (
    <>
      <Card className="mb-5 p-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <input value={workOrderId} onChange={(e) => setWorkOrderId(e.target.value.replace(/\D/g, ""))} placeholder="⌕ 작업지시 번호로 찾기 (예: 1045)"
            className="h-10 w-full flex-1 rounded-[9px] sm:w-auto sm:min-w-[260px] bg-fixops-background px-4 text-[13px] outline-none focus:ring-2 focus:ring-blue-100" />
          <Button onClick={() => setOpen(true)}>+ 부품 사용 등록</Button>
        </div>
      </Card>
      <Card className="p-3">
        {usages.error && <div className="p-3"><Alert tone="error">{usages.error}</Alert></div>}
        {usages.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
          : <Table columns={columns} rows={usages.data?.items || []} rowKey={(u) => u.usageId} empty="사용 내역이 없습니다." />}
        {!usages.loading && usages.data && <Pagination page={page} size={PAGE_SIZE} total={usages.data.total} onChange={setPage} />}
      </Card>
      {notice && <p className="mt-3 text-[13px] text-emerald-700">{notice}</p>}
      <p className="mt-3 text-[12px] text-fixops-muted">반납은 그 사용을 기록한 사람이 확정합니다. 다른 사람의 사용은 수량 옆에 반납 합계만 보입니다.</p>
      {returning && (
        <ReturnModal usage={returning} onClose={() => setReturning(null)}
          onDone={(r, qty) => { setReturning(null); setNotice(`${qty}개를 반납했습니다. 현재 재고 ${r.remainingQuantity}`); usages.reload(); }} />
      )}
      {open && <UsePartModal open onClose={() => setOpen(false)} parts={parts.data?.content || []}
        onDone={(r) => { setNotice(`부품 ${r.usages?.length ?? 0}종 사용을 등록했습니다 (WO-${r.workOrderId}).`); usages.reload(); }} />}
    </>
  );
}
