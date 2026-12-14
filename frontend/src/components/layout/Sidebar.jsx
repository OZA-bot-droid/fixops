import { isHousehold } from "../../features/member/onboardingPolicy";
import Icon from "../ui/Icon";
import { useEffect, useState } from "react";
import { Link, matchPath, useLocation } from "react-router-dom";
import { navigationGroups } from "./sidebarNavigation";
import SidebarLink from "./SidebarLink";
import SidebarGroup from "./SidebarGroup";
import SidebarScrollArea from "./SidebarScrollArea";

const groupIcons = {
  홈: "dashboard",
  "시설 운영": "wrench",
  "조직·구성원": "users",
  "입주자 관리": "house",
  "시스템 관리": "settings",
  "플랫폼 관리": "settings",
};
const platformItems = [
  { url: "/platform/monitoring", name: "장애 현황", icon: "settings" },
  {
    url: "/platform/organizations",
    name: "플랫폼 조직 개설 관리",
    icon: "building-plus",
  },
  {
    url: "/platform/complex-managements",
    name: "플랫폼 단지 심사",
    icon: "clipboard-check",
  },
];
function matches(item, pathname) {
  return Boolean(
    matchPath({ path: item.url, end: item.url === "/member" }, pathname),
  );
}
export default function Sidebar({
  open,
  onClose,
  visibleNav,
  user,
  roleLabel,
  signOut,
  signingOut,
}) {
  const { pathname } = useLocation();
  const groups = navigationGroups
    .map((group) => ({
      ...group,
      items: group.urls
        .map((url) => visibleNav.find((item) => item.url === url))
        .filter(Boolean),
    }))
    .filter((group) => group.items.length);
  if (user?.platformAdmin)
    groups.push({ title: "플랫폼 관리", items: platformItems });
  // 단지 등록 화면은 단지 관리 메뉴의 관련 경로다.
  const activePath =
    pathname === "/complexes/register" ? "/complexes/manage" : pathname;
  const activeGroup =
    groups.find((group) =>
      group.items.some((item) => matches(item, activePath)),
    )?.title ?? null;
  const expandableGroup =
    groups.find(
      (group) => group.title === activeGroup && group.items.length > 1,
    )?.title ?? null;
  const [expandedGroup, setExpandedGroup] = useState(expandableGroup);
  useEffect(() => {
    setExpandedGroup(expandableGroup);
  }, [pathname, expandableGroup]);
  useEffect(() => {
    if (!open) return;
    const handleKey = (event) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [open, onClose]);
  return (
    <aside
      id="fixops-sidebar"
      className={`fixops-responsive-sidebar fixed inset-y-0 left-0 z-30 flex w-[244px] flex-col bg-fixops-sidebar px-[14px] py-7 text-white transition-[translate,transform,visibility] duration-250 ease-in-out motion-reduce:transition-none lg:visible lg:translate-x-0 lg:pointer-events-auto ${open ? "visible translate-x-0" : "invisible -translate-x-full pointer-events-none"}`}
    >
      <Link
        to="/member"
        onClick={onClose}
        className="shrink-0 px-4 text-[28px] font-bold tracking-tight"
      >
        ✦ FixOps
      </Link>
      <p className="mt-1 shrink-0 px-4 text-[9px] tracking-[.25em] text-[#91a1bc]">
        FACILITY OPERATIONS
      </p>
      <SidebarScrollArea revealKey={`${pathname}:${expandableGroup}:${open}`}>
        {groups.map((group) => (
          <SidebarGroup
            key={group.title}
            title={group.title}
            icon={groupIcons[group.title]}
            items={group.items}
            active={group.title === activeGroup}
            expanded={expandedGroup === group.title}
            onToggle={() =>
              setExpandedGroup((old) =>
                old === group.title ? null : group.title,
              )
            }
            onNavigate={onClose}
          />
        ))}
        {isHousehold(user) && <div className="grid gap-1 border-t border-white/10 pt-3"><SidebarLink to="/household/profile" icon="user" onClick={onClose}>내 세대 정보</SidebarLink></div>}
        {!isHousehold(user) && <div className="grid gap-1 border-t border-white/10 pt-3">
          {user?.emailVerified === true && !user?.platformAdmin && (
            <SidebarLink
              to="/member/applications"
              icon="file-clock"
              onClick={onClose}
            >
              내 신청 내역
            </SidebarLink>
          )}
          <SidebarLink to="/profile" icon="user" onClick={onClose}>
            내 프로필
          </SidebarLink>
        </div>}
      </SidebarScrollArea>
      <div className="mt-3 shrink-0 rounded-xl bg-[#1e2c46] px-3 py-3">
        <p className="truncate text-[13px] font-semibold">
          {user?.name || "FixOps 사용자"}
        </p>
        <p className="mt-1 text-[11px] text-[#a8b6cc]">{roleLabel}</p>
        <button
          type="button"
          onClick={() => signOut().catch(console.error)}
          disabled={signingOut}
          className="mt-3 flex min-h-[42px] w-full items-center justify-center gap-2 rounded-[9px] border border-white/15 text-[13px] font-medium text-[#b2bed1] transition-colors duration-150 hover:border-white/20 hover:bg-fixops-sidebar-active hover:text-white active:bg-fixops-sidebar-active/60 disabled:cursor-not-allowed disabled:opacity-50 motion-reduce:transition-none"
        >
          <Icon name="logout" size={18} />
          {signingOut ? "로그아웃 중…" : "로그아웃"}
        </button>
      </div>
    </aside>
  );
}
