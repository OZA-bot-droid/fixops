import { useState } from "react";
import { inventoryErrorMessage, listAllMovements } from "../inventoryApi";
import { downloadCsv, formatDateTime, movementLabel } from "../inventoryUi";

/**
 * 재고 변동 이력 [CSV 내려받기] 버튼 (2026-12-03). 재고 변동 이력 탭과 부품별 이력 패널이 함께 쓴다.
 *   지금 조건(구분 type · 검색 q · 부품 partId)의 이력 전부(모든 쪽)를 100건씩 받아 CSV 로 저장한다 (최대 10,000건).
 *   모양은 옆의 [전체]·[입고] 버튼(Pills)과 같게.
 *
 *   total   : 건수를 알면 글자에 "(250건)" 으로 보여 준다. 0 이면 누를 수 없다
 *   disabled: 이력이 없을 때 등
 *   fileHint: 파일 이름에 넣을 말 (부품별 이력이면 SKU)
 *   onError : 실패·잘림 문구를 부모 화면이 보여 준다 ("" 이면 지움)
 */
export default function MovementCsvButton({ type = "ALL", q = "", partId, from, to, period = "", total, disabled = false, fileHint = "", onError, className = "" }) {
  const [progress, setProgress] = useState(null);   // 내려받는 중이면 { done, total }

  async function exportCsv() {
    onError?.("");
    setProgress({ done: 0, total: total ?? 0 });
    try {
      const { items, truncated } = await listAllMovements({ type, q, partId, from, to }, { onProgress: (done, all) => setProgress({ done, total: all }) });
      const headers = ["일시", "SKU", "부품명", "구분", "변동", "변동 후 재고", "작업지시", "처리자", "메모"];
      const rows = items.map((m) => [
        formatDateTime(m.occurredAt), m.sku, m.name, movementLabel(m.type), m.delta, m.remaining,
        m.workOrderId ? `WO-${m.workOrderId}` : "", m.actorId ? `회원 #${m.actorId}` : "", m.rawNote,
      ]);
      const stamp = formatDateTime(new Date().toISOString()).replace(/[-: ]/g, "").slice(0, 12);   // 202612031405
      // period: 기간 ("2026-12-01~2026-12-07"), 파일 이름에 넣는다
      const what = [fileHint, period, type !== "ALL" && movementLabel(type), q.trim()].filter(Boolean).join("_");
      downloadCsv(`재고변동이력_${stamp}${what ? `_${what}` : ""}.csv`, headers, rows);
      if (truncated) onError?.("이력이 너무 많아 최근 10,000건만 내려받았습니다. 구분이나 검색으로 범위를 줄여 주세요.");
    } catch (err) {
      onError?.(inventoryErrorMessage(err));
    } finally {
      setProgress(null);
    }
  }

  return (
    <button type="button" onClick={exportCsv} disabled={!!progress || disabled || total === 0}
      title="지금 고른 조건의 이력 전부를 엑셀에서 열리는 CSV 파일로 받습니다"
      className={`rounded-full bg-fixops-background px-4 py-2 text-[12px] font-semibold text-fixops-muted hover:text-fixops-text disabled:cursor-not-allowed disabled:opacity-50 ${className}`}>
      {progress ? `내려받는 중… ${progress.done}/${progress.total}` : `CSV 내려받기${total ? ` (${total}건)` : ""}`}
    </button>
  );
}
