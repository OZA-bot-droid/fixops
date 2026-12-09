import { useOrganization } from "./OrganizationProvider";
import { memberCapabilities } from "./memberManagementPolicy.mjs";
import AdminInvitationPanel from "./AdminInvitationPanel";
import { PageHeader } from "../../components/layout/AppLayout";
import { Alert } from "../../components/ui";

export default function AdminPermissionManagementPage() {
  const scope = useOrganization();
  if (!memberCapabilities(scope).owner) return <Alert tone="error">권한 관리에 접근할 수 없습니다.</Alert>;
  return <>
    <PageHeader title="권한 관리" description={`${scope.activeOrganizationName || "선택한 조직"} · 위임 관리자 초대 및 업무 권한 관리`} />
    <AdminInvitationPanel key={String(scope.activeOrganizationId)} orgId={scope.activeOrganizationId} kind={scope.activeOrganizationKind} complexes={scope.complexes} />
  </>;
}
