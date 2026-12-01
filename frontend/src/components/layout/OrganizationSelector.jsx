import { useOrganization } from "../../features/member/OrganizationProvider";
import ContextSelector from "./ContextSelector";
const roles = {
  ADMIN: "조직 관리자",
  TECHNICIAN: "현장 기술자",
  USER: "일반 사용자",
};
export default function OrganizationSelector() {
  const { memberships, activeOrganizationId, selectOrganization } =
    useOrganization();
  const options = memberships.map((m) => ({
    value: String(m.organizationId),
    label: m.organizationName || `조직 #${m.organizationId}`,
    icon: m.organizationKind === "FACTORY" ? "factory" : "building",
    description: `${m.organizationKind === "BUILDING" ? "공동주택" : m.organizationKind === "FACTORY" ? "공장" : "유형 미확인"} · ${roles[m.role] ?? m.role}`,
  }));
  if (options.length)
    options.unshift({
      value: "",
      label: "조직 선택",
      description: "업무 조직 선택 해제",
    });
  return (
    <ContextSelector
      label="업무 조직"
      icon="building"
      options={options}
      value={activeOrganizationId}
      onChange={selectOrganization}
      placeholder={memberships.length ? "조직 선택" : "소속 조직 없음"}
      emptyMessage="소속 조직이 없습니다."
    />
  );
}
