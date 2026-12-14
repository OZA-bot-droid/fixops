// FIXOPS_HOME_MODULAR_V3
import {
  allowsBusinessRoute,
  allowsBuildingOnboarding,
} from "../../features/member/businessPermissionPolicy.mjs";
import { memberRouteAllowed } from "../../features/member/memberManagementPolicy.mjs";
import { canAccessAI } from "../../features/ai/aiPermissionPolicy.mjs";
import { canAccessInventory } from "../../features/inventory/inventoryPermissionPolicy.mjs";
import NotificationBell from "./NotificationBell";
import {
  canShowNotifications,
  toastProviderScope,
} from "../../api/notificationPolicy.mjs";
import { ToastProvider } from "../ui/ToastProvider";
import {
  canSeeNavigation,
  isHousehold,
  canUseOrganizationFeature,
} from "../../features/member/onboardingPolicy";
import {
  OnboardingAccessProvider,
  useOnboardingAccess,
} from "../../features/member/OnboardingAccessProvider";
import { useEffect, useState } from "react";
import { joinNotificationCount } from "../../api/notificationApi";
import { Outlet, useLocation } from "react-router-dom";
import { useAuth } from "../../features/member/AuthProvider";
import { useOrganization } from "../../features/member/OrganizationProvider";
import ComplexSelector from "./ComplexSelector";
import { ContextIcon } from "./ContextSelector";
import Sidebar from "./Sidebar";
import AIChatDrawer from "../../features/ai/AIChatDrawer.jsx";
import { nav } from "./sidebarNavigation";

const roleLabels = {
  ADMIN: "조직 관리자",
  TECHNICIAN: "현장 기술자",
  USER: "일반 사용자",
  PLATFORM_ADMIN: "플랫폼 관리자",
};
const titles = {
  "/member/applications": "내 신청 내역",
  "/member": "내 대시보드",
  "/organizations/apply": "새로운 조직 개설",
  "/organizations/join": "기존 조직 초대 수락",
  "/platform/organizations": "조직 승인 관리",
  "/members/manage": "구성원 관리",
  "/members/permissions": "권한 관리",
  "/profile": "내 프로필·계정 설정",
  "/household/profile": "내 세대 정보",
  "/audit": "권한 변경 감사 로그",
  "/email-verification": "이메일 인증",
  "/complexes/register": "단지 등록·관리권 신청",
  "/complexes/manage": "단지 관리",
  "/complexes/access": "단지 접근 권한",
  "/roster": "입주자 명부 관리",
  "/platform/complex-managements": "플랫폼 단지 심사",
};
export default function AppLayout() {
  return (
    <OnboardingAccessProvider>
      <LayoutContent />
    </OnboardingAccessProvider>
  );
}
function LayoutContent() {
  const { applications, eligible } = useOnboardingAccess();
  const { user, signOut, signingOut } = useAuth();
  const loc = useLocation();
  const [organizationNoticeReady,setOrganizationNoticeReady]=useState(null);
  useEffect(()=>{
    const c=new AbortController();setOrganizationNoticeReady(null);
    if(user?.emailVerified!==true||(user.accountType??"PERSONAL")!=="PERSONAL")return ()=>c.abort();
    const key=JSON.stringify([String(user.id),user.platformAdmin===true]);
    let timer;
    const probe=()=>joinNotificationCount(null,null,c.signal).then(()=>{if(!c.signal.aborted)setOrganizationNoticeReady(key);}).catch(e=>{if(!c.signal.aborted&&e?.response?.status!==404)timer=setTimeout(probe,10000);});
    probe();return ()=>{c.abort();clearTimeout(timer);};
  },[user?.id,user?.accountType,user?.emailVerified,user?.platformAdmin]);
  const [joinReady, setJoinReady] = useState(null);

  useEffect(() => {
    const c = new AbortController();
    setJoinReady(null);

    if (
      user?.platformAdmin !== true &&
      user?.emailVerified === true &&
      (user.accountType ?? "PERSONAL") === "PERSONAL"
    ) {
      joinNotificationCount(null, null, c.signal)
        .then(() => {
          if (!c.signal.aborted) {
            setJoinReady(String(user.id));
          }
        })
        .catch(() => {});
    }

    return () => c.abort();
  }, [user?.id, user?.accountType, user?.emailVerified, user?.platformAdmin]);
  const [open, setOpen] = useState(false);
  const title =
    titles[loc.pathname] ||
    nav.find((x) => loc.pathname.startsWith(x.url))?.name ||
    "FixOps";
  const {
    activeRole,
    activeOrganizationId,
    activeMembershipId,
    activeComplexId,
    activeOrganizationKind,
    activeOrganizationName,
    memberships,
    complexes,
    complexesError,
    adminKind,
    hasAdminPermission,
    adminPermissionsLoading,
    adminPermissionsError,
  } = useOrganization();
  const breadcrumbOrganization =
    user?.platformAdmin === true
      ? "FixOps"
      : memberships?.length > 1
        ? "조직 소속 확인 필요"
        : activeOrganizationName?.trim() || "FixOps";
  const notificationProps = {
    user,
    organizationId: activeOrganizationId,
    membershipId: activeMembershipId,
    role: activeRole,
    kind: activeOrganizationKind,
    complexId: activeComplexId,
    adminKind,
    hasAdminPermission,
    adminPermissionsLoading,
    adminPermissionsError,
  };
  const toastScope = toastProviderScope({
    ...notificationProps,
    notificationAllowed: canShowNotifications(notificationProps),
  });
  const visibleNav = nav.filter((item) =>
    item.buildingManagement
      ? allowsBuildingOnboarding(
          {
            activeRole,
            activeOrganizationId,
            activeOrganizationKind,
            adminKind,
            adminPermissionsLoading,
            adminPermissionsError,
          },
          eligible,
          "manage",
        )
      : allowsBusinessRoute(
          {
            activeRole,
            activeOrganizationId,
            activeOrganizationKind,
            activeComplexId,
            adminKind,
            hasAdminPermission,
            adminPermissionsLoading,
            adminPermissionsError,
          },
          item.url,
        ) &&
        memberRouteAllowed(
          {
            activeRole,
            activeOrganizationId,
            activeOrganizationKind,
            adminKind,
            hasAdminPermission,
            adminPermissionsLoading,
            adminPermissionsError,
          },
          item.url,
        ) &&
        (item.url !== "/ai" ||
          canAccessAI({
            activeRole,
            activeOrganizationId,
            activeOrganizationKind,
            activeComplexId,
            hasAdminPermission,
            adminPermissionsLoading,
            adminPermissionsError,
          })) &&
        (item.url !== "/inventory" ||
          canAccessInventory({
            activeRole,
            activeOrganizationId,
            activeOrganizationKind,
            activeComplexId,
            hasAdminPermission,
            adminPermissionsLoading,
            adminPermissionsError,
          })) &&
        canSeeNavigation(
          user,
          item,
          {
            activeRole,
            activeOrganizationId,
            activeOrganizationKind,
            activeComplexId,
          },
          applications,
        ),
  );
  const aiScope = {
    activeRole,
    activeOrganizationId,
    activeOrganizationKind,
    activeComplexId,
    hasAdminPermission,
    adminPermissionsLoading,
    adminPermissionsError,
  };
  // AI 경로와 동일한 계정·조직·단지·업무 권한을 확인한다.
  const aiAllowed =
    canUseOrganizationFeature(user, aiScope, {
      roles: ["ADMIN", "TECHNICIAN"],
    }) &&
    canAccessAI(aiScope) &&
    !(activeOrganizationKind === "BUILDING" && complexesError);
  const aiFullPage = /^\/ai\/*$/i.test(loc.pathname);

  return (
    <ToastProvider key={toastScope}>
      <div className="min-h-screen bg-fixops-background text-fixops-text">
        <button
          type="button"
          className={`fixed inset-0 z-20 bg-black/30 transition-[opacity,visibility] duration-250 ease-in-out motion-reduce:transition-none lg:hidden ${open ? "visible opacity-100" : "invisible pointer-events-none opacity-0"}`}
          onClick={() => setOpen(false)}
          aria-label="메뉴 닫기"
          aria-hidden={!open}
          tabIndex={open ? 0 : -1}
        />
        <Sidebar
          open={open}
          onClose={() => setOpen(false)}
          visibleNav={visibleNav}
          user={user}
          roleLabel={
            (isHousehold(user) ? "세대 사용자" : roleLabels[activeRole]) ||
            (user?.platformAdmin ? "플랫폼 관리자" : "조직 미선택")
          }
          signOut={signOut}
          signingOut={signingOut}
        />
        <div className="fixops-layout-content lg:pl-[244px]">
          <header className="fixops-layout-header sticky top-0 z-10 flex min-h-[87px] flex-col gap-3 border-b border-fixops-border bg-white px-5 py-3 lg:px-11 xl:flex-row xl:items-center xl:justify-between">
            <div className="flex min-w-0 items-center gap-3">
              <button
                type="button"
                className="inline-flex size-11 shrink-0 items-center justify-center rounded-lg bg-fixops-sidebar text-white lg:hidden"
                onClick={() => setOpen(true)}
                aria-label="메뉴 열기"
                aria-expanded={open}
                aria-controls="fixops-sidebar"
              >
                ☰
              </button>

              <p className="min-w-0 break-words text-sm text-fixops-muted">
                <span className="font-medium text-fixops-text">
                  {breadcrumbOrganization}
                </span>{" "}
                <span className="mx-2">/</span> {title}
              </p>
              <NotificationBell {...notificationProps} />
            {organizationNoticeReady===JSON.stringify([String(user?.id),user?.platformAdmin===true])&&<NotificationBell user={user} personalJoin/>}

              {joinReady === String(user?.id) &&
                !canShowNotifications(notificationProps) && (
                  <NotificationBell user={user} personalJoin />
                )}
            </div>
            <div className="flex min-w-0 flex-col items-stretch gap-2 sm:flex-row sm:flex-wrap sm:items-center xl:justify-end">
              {isHousehold(user) ? (
                <div
                  className="flex flex-wrap gap-2 text-sm"
                  aria-label="고정 세대 소속"
                >
                  <span className="rounded-lg border border-fixops-border px-3 py-2">
                    {complexes[0]?.name || "소속 단지"}
                  </span>
                </div>
              ) : (
                user?.platformAdmin !== true && <ComplexSelector />
              )}
              <span className="inline-flex min-h-9 shrink-0 items-center gap-2 self-start rounded-full bg-fixops-background px-3 py-2 text-[13px] font-semibold sm:self-auto">
                <ContextIcon
                  name="shield"
                  className="h-4 w-4 text-fixops-primary"
                />
                {(isHousehold(user) ? "세대 사용자" : roleLabels[activeRole]) ||
                  (user?.platformAdmin ? "플랫폼 관리자" : "조직 미선택")}
              </span>
            </div>
          </header>
          <main className="fixops-page mx-auto max-w-[1480px] px-5 py-10 lg:px-11">
            {/* FIXOPS_HOME_MODULAR_V3 */}
            <Outlet context={{ visibleNav }} />
            {aiAllowed && (
              <AIChatDrawer
                key={JSON.stringify([
                  user?.id,
                  activeMembershipId,
                  activeOrganizationId,
                  activeComplexId,
                  activeOrganizationKind,
                  activeRole,
                ])}
                fullPage={aiFullPage}
              />
            )}
          </main>
        </div>
      </div>
    </ToastProvider>
  );
}
export function PageHeader({ title, description, action }) {
  return (
    <div className="fixops-page-heading mb-9 flex flex-wrap items-start justify-between gap-3">
      <div>
        <h1 className="fixops-page-title text-[27px] font-bold leading-tight">
          {title}
        </h1>
        {description && (
          <p className="mt-3 text-[13px] text-fixops-muted">{description}</p>
        )}
      </div>
      {action}
    </div>
  );
}
export function ComingSoon({ name }) {
  return (
    <div className="rounded-2xl border border-fixops-border bg-white p-8">
      <h2 className="text-xl font-bold">{name}</h2>
      <p className="mt-2 text-fixops-muted">
        Figma 화면의 공동 디자인 시스템을 적용할 예정입니다. 데이터 및 API는
        담당 서비스 구현 후 연결됩니다.
      </p>
    </div>
  );
}
