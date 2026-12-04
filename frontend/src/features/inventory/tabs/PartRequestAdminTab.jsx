import { useEffect, useState } from "react";
import { Alert, Button, Card, Field, Modal } from "../../../components/ui";
import { decidePartRequest, inventoryErrorMessage, listPartRequestsPage, listParts } from "../inventoryApi";
import { Pagination, Pills, RequestBadge, Table, formatTime } from "../inventoryUi";
import { RequestImageThumbs } from "../inventoryImages";
import useLoad, { PAGE_SIZE, usePage } from "./useLoad";
import { ReactivateTag } from "./PartRequestTab";

/**
 * ADMIN · 부품 요청 관리
 *   TECHNICIAN 이 보낸 부품 요청을 승인·반려한다.
 *   승인은 "기록만" 한다. 재고는 바뀌지 않고, 실제 입고는 관리자가 따로 등록한다
 *   → 승인된 요청의 [입고 등록] 버튼이 "부품 등록·입고" 탭으로 부품·수량을 채워서 보낸다.
 *   ✅ GET /inventory/part-requests, POST /{id}/approve, POST /{id}/reject (D12)
 *   다시 사용 요청(REACTIVATE, 2026-12-02): 기술자가 사용 중지된 부품을 다시 쓰게 해 달라는 요청.
 *     승인하면 서버가 부품을 다시 사용 중(ACTIVE)으로 바꾼다. 입고 등록은 없다.
 */
export default function PartRequestAdminTab({ onNavigate }) {
  const [status, setStatus] = useState("REQUESTED");
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [rejecting, setRejecting] = useState(null);   // 반려 사유를 입력할 요청
  const [page, setPage, fixEmpty] = usePage(status);   // 상태 필터를 바꾸면 1쪽부터
  const { loading, data, reload } = useLoad((signal) => listPartRequestsPage({ status, page, size: PAGE_SIZE }, signal), [status, page]);
  useEffect(() => fixEmpty(data), [data, fixEmpty]);   // 승인·반려로 이 쪽이 비면 앞 쪽으로
  const rows = data?.items || [];
  // 등록된 부품의 지금 안전 재고 (요청의 안전 재고와 다르면 "변경 제안"으로 보여 준다)
  const parts = useLoad((signal) => listParts({ status: "ALL", size: 100 }, signal), []);
  const currentSafety = (partId) => parts.data?.content?.find((p) => p.id === partId)?.safetyStock;
  const currentPart = (partId) => parts.data?.content?.find((p) => p.id === partId);
  // 수량 0 = 정보 변경 요청 (2026-12-04). 승인하면 제안한 안전 재고·분류·사진이 부품에 바로 반영된다
  const isInfoChange = (r) => r.requestType !== "REACTIVATE" && r.partId && r.quantity === 0;

  async function decide(req, approve, rejectReason) {
    setError(""); setNotice("");
    try {
      await decidePartRequest(req.requestId, { approve, rejectReason });
      setNotice(approve
        ? req.requestType === "REACTIVATE"
          ? `${req.partName} 을(를) 다시 사용합니다. 입고·사용·요청을 다시 할 수 있습니다.`
          : isInfoChange(req)
            ? `${req.partName} 정보 변경을 반영했습니다.`
            : `${req.partName} ${req.quantity}개 요청을 승인했습니다. 부품이 들어오면 [입고 등록]으로 입고하세요.`
        : `${req.partName} 요청을 반려했습니다.`);
      setRejecting(null);
      reload();
    } catch (e) {
      setError(inventoryErrorMessage(e));
    }
  }

  const columns = [
    { key: "requestedAt", label: "요청 시각", render: (r) => formatTime(r.requestedAt) },
    { key: "requester", label: "요청자" },
    { key: "partName", label: "부품", render: (r) => (
      <div>
        <p className="font-semibold">{r.partName}<ReactivateTag request={r} />{!r.partId && <span className="ml-2 rounded bg-amber-50 px-2 py-0.5 text-[11px] font-normal text-amber-700">미등록 부품</span>}</p>
        {!r.partId && r.sku && <p className="mt-1 text-[11px] text-fixops-muted">{r.sku} · {r.category || "분류 없음"} · {r.unit || "단위 없음"} · 안전 {r.safetyStock ?? 0}</p>}
        {r.requestType !== "REACTIVATE" && r.partId && r.safetyStock != null && currentSafety(r.partId) != null && r.safetyStock !== currentSafety(r.partId) && (
          <p className="mt-1 text-[11px] font-semibold text-fixops-primary">안전 재고 변경 제안 {currentSafety(r.partId)} → {r.safetyStock}</p>
        )}
        {/* 분류 변경 제안 (2026-12-04). "" 는 분류를 없애자는 제안 */}
        {r.requestType !== "REACTIVATE" && r.partId && r.category != null && currentPart(r.partId) && r.category !== (currentPart(r.partId).category || "") && (
          <p className="mt-1 text-[11px] font-semibold text-fixops-primary">분류 변경 제안 {currentPart(r.partId).category || "없음"} → {r.category || "없음"}</p>
        )}
      </div>
    ) },
    { key: "quantity", label: "수량", render: (r) => (r.requestType === "REACTIVATE" ? "—" : isInfoChange(r) ? "정보 변경" : r.quantity) },
    { key: "reason", label: "사유", render: (r) => <div>{r.reason || "—"}<RequestImageThumbs request={r} /></div> },
    { key: "status", label: "상태", render: (r) => <div><RequestBadge status={r.status} />{r.receivedAt && <p className="mt-1 text-[11px] font-semibold text-fixops-success">입고 완료 · {formatTime(r.receivedAt)}</p>}{r.rejectReason && <p className="mt-1 text-[11px] text-fixops-muted">{r.rejectReason}</p>}</div> },
    { key: "actions", label: "", className: "text-right", render: (r) => (
      <div className="flex justify-end gap-2">
        {r.status === "REQUESTED" && <>
          <Button size="sm" onClick={() => decide(r, true)}>{r.requestType === "REACTIVATE" ? "승인 (다시 사용)" : isInfoChange(r) ? "승인 (반영)" : "승인"}</Button>
          <Button size="sm" variant="secondary" onClick={() => setRejecting(r)}>반려</Button>
        </>}
        {/* 이 요청으로 입고를 마쳤으면 [입고 등록 →] 대신 "입고 완료" (서버 기록 receivedAt, 2026-12-03) */}
        {r.status === "APPROVED" && isInfoChange(r) && (
          <Button size="sm" variant="secondary" disabled>반영 완료 ✓</Button>
        )}
        {r.status === "APPROVED" && r.requestType !== "REACTIVATE" && !isInfoChange(r) && r.receivedAt && (
          <Button size="sm" variant="secondary" disabled title={`입고 완료 ${formatTime(r.receivedAt)}`}>입고 완료 ✓</Button>
        )}
        {r.status === "APPROVED" && r.requestType !== "REACTIVATE" && !isInfoChange(r) && !r.receivedAt && (
          <Button size="sm" variant="secondary"
            onClick={() => onNavigate("receive", { requestId: r.requestId, partId: r.partId, partName: r.partName, sku: r.sku, category: r.category, unit: r.unit, safetyStock: r.safetyStock, quantity: r.quantity,
              // 요청에 사진이 있으면 입고 화면의 사진칸으로 불러온다
              image: r.images?.[0] ? { requestId: r.requestId, imageId: r.images[0].imageId, fileName: r.images[0].fileName } : null })}>
            입고 등록 →
          </Button>
        )}
      </div>
    ) },
  ];

  return (
    <>
      {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
      {error && <div className="mb-4"><Alert tone="error">{error}</Alert></div>}
      <Card className="mb-5 flex flex-wrap items-center justify-between gap-3 p-5">
        <Pills value={status} onChange={setStatus}
          options={[{ value: "REQUESTED", label: "대기 중" }, { value: "APPROVED", label: "승인" }, { value: "REJECTED", label: "반려" }, { value: "ALL", label: "전체" }]} />
        <p className="text-[12px] text-fixops-muted">승인은 기록만 합니다. 재고는 입고를 등록해야 늘어납니다.</p>
      </Card>
      <Card className="p-3">
        {loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
          : <Table columns={columns} rows={rows} rowKey={(r) => r.requestId} empty="해당하는 요청이 없습니다." />}
        {!loading && data && <Pagination page={page} size={PAGE_SIZE} total={data.total} onChange={setPage} />}
      </Card>
      {rejecting && <RejectModal request={rejecting} onClose={() => setRejecting(null)} onSubmit={(reason) => decide(rejecting, false, reason)} />}
    </>
  );
}

function RejectModal({ request, onClose, onSubmit }) {
  const [reason, setReason] = useState("");
  return (
    <Modal open onClose={onClose} title="부품 요청 반려" description={`${request.requester} · ${request.partName} ${request.quantity}개`}
      footer={<><Button variant="secondary" onClick={onClose}>취소</Button><Button variant="danger" disabled={!reason.trim()} onClick={() => onSubmit(reason.trim())}>반려</Button></>}>
      <Field label="반려 사유" as="textarea" placeholder="예: 기존 PRT-0001로 대체 가능" value={reason} onChange={(e) => setReason(e.target.value)} hint="요청한 기술자에게 그대로 보입니다." />
    </Modal>
  );
}
