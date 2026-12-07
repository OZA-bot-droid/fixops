import WorkOrderUsageBoard from "./WorkOrderUsageBoard";

/**
 * TECHNICIAN · 사용 내역 (2026-12-07)
 *   "부품 사용" 탭 안에 있던 카드를 "부품 요청" 옆 탭으로 옮기고, 작업지시별로 묶어서 보여 준다.
 *   화면은 관리자 "작업별 부품 사용" 과 같은 WorkOrderUsageBoard 를 쓴다 (기술자: [오늘]/[전체], 내 사용 [반납]).
 *
 * prefill.usageFilter: 다른 탭에서 넘어올 때 처음 보기 (부품 사용 탭의 "오늘 사용 작업" 카드 → "TODAY")
 */
export default function UsageHistoryTab({ prefill }) {
  return <WorkOrderUsageBoard prefill={prefill} />;
}
