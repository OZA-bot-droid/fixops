import { useOrganization } from "./OrganizationProvider";
import { PageHeader } from "../../components/layout/AppLayout";
import { Alert } from "../../components/ui";
import HouseholdAccountsPanel from "./HouseholdAccountsPanel";

export default function HouseholdManagementPage(){
  const {activeRole,activeOrganizationKind,activeOrganizationId,activeOrganizationName,activeComplexId,complexes}=useOrganization();
  const complex=complexes.find(c=>String(c.id)===String(activeComplexId));
  return <>
    <PageHeader title="세대 계정 관리" description={activeOrganizationName || "공동주택 세대 계정 운영"} />
    {activeRole!=="ADMIN"||activeOrganizationKind!=="BUILDING"||activeOrganizationId==null||!complex||complex.access_scope!=="ADMIN"
      ? <Alert>관리 권한이 있는 공동주택 단지를 선택해 주세요.</Alert>
      : <><p className="mb-4 font-semibold">{complex.display_name}</p><HouseholdAccountsPanel key={`${activeOrganizationId}:${activeComplexId}`} orgId={activeOrganizationId} complexId={activeComplexId}/></>}
  </>;
}
