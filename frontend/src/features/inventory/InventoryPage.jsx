import TabTransition from "../../components/ui/TabTransition";
import { inventoryTabKeys } from "./inventoryPermissionPolicy.mjs";
import { Alert, Card } from "../../components/ui";
import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { PageHeader } from "../../components/layout/AppLayout";
import { useOrganization } from "../member/OrganizationProvider";
import { Tabs } from "./inventoryUi";
import { setInventoryScope } from "./inventoryApi";
import PartListTab from "./tabs/PartListTab";
import PartReceiveTab from "./tabs/PartReceiveTab";
import UsageByWorkOrderTab from "./tabs/UsageByWorkOrderTab";
import StockHistoryTab from "./tabs/StockHistoryTab";
import PartUseTab from "./tabs/PartUseTab";
import PartRequestTab from "./tabs/PartRequestTab";
import PartRequestAdminTab from "./tabs/PartRequestAdminTab";
import UsageHistoryTab from "./tabs/UsageHistoryTab";

/**
 * 부품·재고 (/inventory) — 하위 메뉴 대신 한 페이지 안에서 탭으로 전환한다.
 *
 * ADMIN      : 부품·재고 목록 · 부품 등록·입고 · 작업별 부품 사용 · 재고 변동 이력 (Figma 24~27) · 부품 요청 관리
 * TECHNICIAN : 부품 사용 · 부품 요청 · 사용 내역                               (Figma 36 + 부품 요청)
 *              사용 내역은 2026-12-07 에 "부품 사용" 탭 안의 카드에서 따로 탭으로 뺐다
 *
 * 탭을 숨기는 것은 화면 편의일 뿐이고, 권한은 서버(inventory-service)가 최종 확인한다.
 */
const TABS = {
  ADMIN: [
    { key: "list", label: "부품·재고 목록", element: PartListTab },
    { key: "receive", label: "부품 등록·입고", element: PartReceiveTab },
    { key: "usage", label: "작업별 부품 사용", element: UsageByWorkOrderTab },
    { key: "history", label: "재고 변동 이력", element: StockHistoryTab },
    { key: "requests", label: "부품 요청 관리", element: PartRequestAdminTab },
    // "부품 요청 등록" 탭은 뺐다 (2026-12-09): 관리자는 요청을 받아 처리하고, 필요한 부품은 바로 입고한다
  ],
  TECHNICIAN: [
    { key: "use", label: "부품 사용", element: PartUseTab },
    { key: "request", label: "부품 요청", element: PartRequestTab },
    { key: "usages", label: "사용 내역", element: UsageHistoryTab },
  ],
};

export default function InventoryPage() {
  const scope = useOrganization();
  const [searchParams] = useSearchParams();
  const requestedTab = searchParams.get("tab");
  const { activeRole, activeOrganizationId, activeOrganizationKind, activeComplexId } = scope;
  // 모든 API 요청에 붙일 조직·단지 (BUILDING 일 때만 단지). 화면을 그리기 전에 정해 둔다
  setInventoryScope({ organizationId: activeOrganizationId, complexId: activeOrganizationKind === "BUILDING" ? activeComplexId : null });
  const allowed = inventoryTabKeys(scope);
  const tabs = (TABS[activeRole] || []).filter(t => allowed.includes(t.key));
  const permissionKey = JSON.stringify([activeOrganizationId, activeComplexId, activeRole, scope.adminPermissions]);
  const initialTab = tabs.some(t=>t.key===requestedTab)?requestedTab:tabs[0]?.key;
  return <InventoryTabs key={JSON.stringify([permissionKey,requestedTab])} tabs={tabs} activeRole={activeRole} initialTab={initialTab} />;
}

function InventoryTabs({tabs,activeRole,initialTab}) {
  const [tab, setTab] = useState(initialTab);
  const [prefill, setPrefill] = useState(null);   // 다른 탭으로 넘길 값 (예: 요청할 부품)
  const navigate = (key, payload = null) => { if (!tabs.some(t => t.key === key)) return; setPrefill(payload); setTab(key); };
  const Current = tabs.find((t) => t.key === tab)?.element;

  return (
    <>
      <PageHeader
        title={activeRole === "TECHNICIAN" ? "부품 사용" : "부품·재고"}
        description={activeRole === "TECHNICIAN"
          ? "배정된 작업에 필요한 부품을 확인하고 사용·요청합니다."
          : "부품 등록부터 입고, 작업별 사용, 재고 변동까지 한 곳에서 관리합니다."}
      />
      {!tabs.length && <Card className="p-7"><Alert tone="error">사용 가능한 재고 업무가 없습니다.</Alert></Card>}
      <Tabs tabs={tabs} value={tab} onChange={(key) => navigate(key)} />
      {/* 다른 탭에서 바뀐 재고가 보이도록, 탭을 바꿀 때마다 새로 그린다 */}
      <TabTransition value={tab}>{Current && <Current key={tab} onNavigate={navigate} prefill={prefill} />}</TabTransition>
    </>
  );
}
