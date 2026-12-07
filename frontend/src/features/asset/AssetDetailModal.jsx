import { Button, Modal, StatusBadge } from "../../components/ui";
import AssetWorkHistory from "./AssetWorkHistory";

export default function AssetDetailModal({ open, asset, locationPath, organizationId, complexId, role, writable, onClose, onEdit }) {
  if (!asset) return null;
  return <Modal open={open} onClose={onClose} title={asset.name} description="설비 상세 정보와 전체 작업 이력입니다.">
    <div className="grid max-h-[65vh] gap-6 overflow-y-auto pr-1 sm:grid-cols-[minmax(0,0.75fr)_minmax(0,1.25fr)]">
      <dl className="grid content-start grid-cols-[88px_1fr] gap-3 text-sm">
        <dt className="text-fixops-muted">설비코드</dt><dd className="break-all font-medium">{asset.assetCode || "—"}</dd>
        <dt className="text-fixops-muted">카테고리</dt><dd>{asset.categoryName || "미분류"}</dd>
        <dt className="text-fixops-muted">설치 위치</dt><dd>{locationPath || `위치 #${asset.locationId}`}</dd>
        <dt className="text-fixops-muted">상태</dt><dd><StatusBadge status={asset.status} /></dd>
        <dt className="text-fixops-muted">설명</dt><dd className="whitespace-pre-wrap">{asset.description || "등록된 설명이 없습니다."}</dd>
      </dl>
      <div className="grid content-start gap-4"><div><h3 className="font-bold">전체 작업 이력</h3><p className="mt-1 text-sm text-fixops-muted">최신순으로 표시하며, 페이지를 이동해 이전 내역을 확인할 수 있습니다.</p></div><AssetWorkHistory key={asset.id} organizationId={organizationId} complexId={complexId} assetId={asset.id} role={role} /></div>
    </div>
    <div className="flex justify-end gap-2">{writable && <Button variant="secondary" onClick={onEdit}>설비 수정</Button>}<Button onClick={onClose}>닫기</Button></div>
  </Modal>;
}
