import TabTransition from "../../components/ui/TabTransition";
import { useSearchParams } from "react-router-dom";
import { useOrganization } from "./OrganizationProvider";
import { memberCapabilities } from "./memberManagementPolicy.mjs";
import AdminInvitationPanel from "./AdminInvitationPanel";
import ComplexAccessPage from "./ComplexAccessPage";
import { PageHeader } from "../../components/layout/AppLayout";
import { Alert } from "../../components/ui";
export default function AdminPermissionManagementPage() {
  const scope = useOrganization(),
    caps = memberCapabilities(scope);
  const [params, setParams] = useSearchParams();
  const work = caps.owner,
    complex = caps.read && scope.activeOrganizationKind === "BUILDING";
  if (!work && !complex)
    return <Alert tone="error">권한 관리에 접근할 수 없습니다.</Alert>;
  const tab =
    complex && (!work || params.get("tab") === "complex") ? "complex" : "work";
  return (
    <>
      <PageHeader
        title="권한 관리"
        description="위임 관리자의 업무 권한과 단지별 접근 범위를 설정하고 관리합니다."
      />
      <div
        className="mb-4 flex gap-4 border-b border-fixops-border"
        aria-label="권한 관리 유형"
      >
        {[
          ["work", "업무 권한", work],
          ["complex", "단지 접근 권한", complex],
        ]
          .filter((x) => x[2])
          .map(([id, label]) => (
            <button
              type="button"
              key={id}
              aria-pressed={tab === id}
              className={`border-b-2 px-3 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none ${tab === id ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted"}`}
              onClick={() => setParams({ tab: id })}
            >
              {label}
            </button>
          ))}
      </div>
      <TabTransition value={tab}>
        {tab === "work" && work ? (
          <AdminInvitationPanel
            key={String(scope.activeOrganizationId)}
            orgId={scope.activeOrganizationId}
            kind={scope.activeOrganizationKind}
            complexes={scope.complexes}
          />
        ) : (
          <ComplexAccessPage embedded />
        )}
      </TabTransition>
    </>
  );
}
