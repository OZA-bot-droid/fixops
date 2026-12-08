import NotificationBell from "./NotificationBell";
import { ToastProvider } from "../ui/ToastProvider";
import { canSeeNavigation } from "../../features/member/onboardingPolicy";
import {
  OnboardingAccessProvider,
  useOnboardingAccess,
} from "../../features/member/OnboardingAccessProvider";
import { useState } from "react";
import { Outlet, useLocation } from "react-router-dom";
import { useAuth } from "../../features/member/AuthProvider";
import { useOrganization } from "../../features/member/OrganizationProvider";
import OrganizationSelector from "./OrganizationSelector";
import ComplexSelector from "./ComplexSelector";
import { ContextIcon } from "./ContextSelector";
import Sidebar from "./Sidebar";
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
  "/organizations/apply": "서비스 도입 신청",
  "/organizations/join": "조직 가입·초대 수락",
  "/platform/organizations": "조직 승인 관리",
  "/members/manage": "회원·역할 관리",
  "/profile": "내 프로필·계정 설정",
  "/audit": "권한 변경 감사 로그",
  "/email-verification": "이메일 인증",
  "/complexes/register": "단지 등록·관리권 신청",
  "/complexes/manage": "단지 관리",
  "/complexes/access": "단지 접근 권한",
  "/roster": "입주자 명부 관리",
  "/residents/enroll": "주민 등록·세대 연결",
  "/residents/registration-codes": "입주자 등록 코드 관리",
  "/residents/review": "주민 등록 심사",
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
  const { applications } = useOnboardingAccess();
  const { user, signOut, signingOut } = useAuth();
  const loc = useLocation();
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
  } = useOrganization();
  const visibleNav = nav.filter((item) =>
    canSeeNavigation(
      user,
      item,
      { activeRole, activeOrganizationId, activeOrganizationKind },
      applications,
    ),
  );
  return (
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
          roleLabels[activeRole] ||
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
              FixOps <span className="mx-2">/</span> {title}
            </p>
            <NotificationBell
              user={user}
              organizationId={activeOrganizationId}
              membershipId={activeMembershipId}
              role={activeRole}
              kind={activeOrganizationKind}
              complexId={activeComplexId}
            />
          </div>
          <div className="flex min-w-0 flex-col items-stretch gap-2 sm:flex-row sm:flex-wrap sm:items-center xl:justify-end">
            {user?.platformAdmin !== true && (
              <>
                <OrganizationSelector />
                <ComplexSelector />
              </>
            )}
            <span className="inline-flex min-h-9 shrink-0 items-center gap-2 self-start rounded-full bg-fixops-background px-3 py-2 text-[13px] font-semibold sm:self-auto">
              <ContextIcon
                name="shield"
                className="h-4 w-4 text-fixops-primary"
              />
              {roleLabels[activeRole] ||
                (user?.platformAdmin ? "플랫폼 관리자" : "조직 미선택")}
            </span>
          </div>
        </header>
        <main className="fixops-page mx-auto max-w-[1480px] px-5 py-10 lg:px-11">
          <ToastProvider key={String(user?.id ?? "none") + ":" + `${activeOrganizationId ?? "none"}:${activeMembershipId ?? "none"}:${activeRole ?? "none"}:${activeComplexId ?? "none"}`}>
            <Outlet
              key={`${activeOrganizationId ?? "none"}:${activeMembershipId ?? "none"}:${activeRole ?? "none"}:${activeComplexId ?? "none"}`}
            />
          </ToastProvider>
        </main>
      </div>
    </div>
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
