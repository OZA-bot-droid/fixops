import {useOrganization} from "../../features/member/OrganizationProvider";
import {allowsBuildingOnboarding} from "../../features/member/businessPermissionPolicy.mjs";
import { Link, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "../../features/member/AuthProvider";
import { useOnboardingAccess } from "../../features/member/OnboardingAccessProvider";
import {
  canApplyOrganization,
  canJoinOrganization,
} from "../../features/member/onboardingPolicy";
import { Alert, Button, Card } from "../ui";
export default function OnboardingGuard({ feature }) {
  const { user } = useAuth();
  const scope=useOrganization();
  const {pathname}=useLocation();
  const mode=pathname.replace(/\/+$/, "")==="/complexes/register"?"register":"manage";
  const { eligible, loading, error, reload } = useOnboardingAccess();
  if (feature === "building" && !eligible.size && loading)
    return (
      <Card className="p-7">
        <p role="status">단지 등록 권한 확인 중…</p>
      </Card>
    );
  if (feature === "building" && !eligible.size && error)
    return (
      <Card className="grid gap-4 p-7">
        <Alert tone="error">{error}</Alert>
        <Button onClick={reload}>권한 다시 확인</Button>
      </Card>
    );
  if(feature==="building" && !allowsBuildingOnboarding(scope,eligible,mode) && scope.activeRole==="ADMIN" && scope.activeOrganizationKind==="BUILDING"){
    if(scope.adminPermissionsLoading) return <Card className="p-7"><p role="status">관리자 권한 확인 중…</p></Card>;
    if(scope.adminPermissionsError) return <Card className="grid gap-4 p-7"><Alert tone="error">{scope.adminPermissionsError}</Alert><Button onClick={scope.reloadAdminPermissions}>권한 다시 확인</Button></Card>;
  }
  const allowed =
    feature === "building"
      ? allowsBuildingOnboarding(scope,eligible,mode)
      : feature === "apply"
        ? canApplyOrganization(user)
        : feature === "join"
          ? canJoinOrganization(user)
          : false;
  return allowed ? (
    <Outlet />
  ) : (
    <Card className="grid gap-4 p-7">
      <Alert tone="error">
        현재 계정에는 이 기능을 이용할 권한이 없습니다.
      </Alert>
      <Link className="text-fixops-primary underline" to="/member">
        대시보드로 돌아가기
      </Link>
    </Card>
  );
}
