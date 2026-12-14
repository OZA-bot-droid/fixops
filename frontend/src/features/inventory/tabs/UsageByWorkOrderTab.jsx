import { useOrganization } from "../../member/OrganizationProvider";
import { usageCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useState } from "react";
import { Button } from "../../../components/ui";
import { listParts } from "../inventoryApi";
import UsePartModal from "./UsePartModal";
import WorkOrderUsageBoard from "./WorkOrderUsageBoard";
import useLoad from "./useLoad";

/**
 * ADMIN · 작업별 부품 사용 (Figma 26, 2026-12-07 작업지시별로 변경)
 *   목록·상세는 기술자 "사용 내역" 과 같은 WorkOrderUsageBoard (관리자 모드)
 *     목록 : "작업 관리" 와 같은 조직 전체 작업지시 (GET /work-orders) 에 부품 사용 합계를 붙인다 (2026-12-07 A안)
 *            작업지시(제목) · 상태 · 배정 기사 · 부품 종류 · 가져간 · 반납 · 실사용 · 마지막 등록
 *            [전체][작업 중][배정 완료][접수][완료] · 부품 쓴 작업만 · 부품 등록 기간 · 배정 기사 · 번호·제목 찾기 · CSV
 *     상세 : 그 작업지시의 부품별 가져간 · 반납 · 실사용 · 등록 기사 · 등록 시각
 *     관리자는 반납하지 않는다 (2026-12-07 결정, 반납은 기록한 기사가)
 *     기사 이름: ✅ GET /organizations/{id}/members (Member)
 *   사용 등록: ✅ POST /inventory/usages/batch (여러 부품 한 번에, 창 안에서 [+ 부품 추가])
 */
export default function UsageByWorkOrderTab() {
  const caps=usageCapabilities(useOrganization());
  const [open, setOpen] = useState(false);
  // 창을 열 때마다 새로 만든다(key). 닫힘 애니메이션 동안 부품 목록이 비지 않게, 목록은 연 횟수(seq) 기준으로 불러 둔다 (2026-12-14)
  const [seq, setSeq] = useState(0);
  const openUse = () => { setSeq((n) => n + 1); setOpen(true); };
  const [notice, setNotice] = useState("");
  const parts = useLoad((signal) => seq > 0 && caps.write ? listParts({ status: "ACTIVE", size: 100 }, signal) : Promise.resolve(null), [seq,caps.write]);

  return (
    <>
      {notice && <p className="mb-3 text-[13px] text-emerald-700">{notice}</p>}
      {caps.read ? <WorkOrderUsageBoard admin reloadKey={notice} actions={caps.write && <Button onClick={openUse}>+ 부품 사용 등록</Button>} /> : caps.write && <Button onClick={openUse}>+ 부품 사용 등록</Button>}
      {seq > 0 && caps.write && (
        <UsePartModal key={seq} open={open} onClose={() => setOpen(false)} parts={parts.data?.content || []}
          onDone={(r) => setNotice(`부품 ${r.usages?.length ?? 0}종 사용을 등록했습니다 (WO-${r.workOrderId}, ${new Date().toLocaleTimeString("ko-KR")}).`)} />
      )}
    </>
  );
}
