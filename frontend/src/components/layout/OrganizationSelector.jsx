import { useOrganization } from "../../features/member/OrganizationProvider";
export default function OrganizationSelector() {
  const { memberships, activeOrganizationName } = useOrganization();
  return <div className="min-w-0 px-2 py-1">
    <p className="text-xs text-fixops-muted">소속 조직</p>
    <p className="truncate text-sm font-medium">{memberships.length > 1 ? "조직 소속 확인 필요" : activeOrganizationName || "소속 조직 없음"}</p>
  </div>;
}
