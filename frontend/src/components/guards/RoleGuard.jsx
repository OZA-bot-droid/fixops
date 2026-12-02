import { useAuth } from "../../features/member/AuthProvider";
import {
  verifiedRoles,
  canUseOrganizationFeature,
} from "../../features/member/onboardingPolicy";
import { Outlet } from "react-router-dom";
import { useOrganization } from "../../features/member/OrganizationProvider";
import { Alert, Button, Card, LinkButton } from "../ui";
import Icon from "../ui/Icon";

export default function RoleGuard({
  roles,
  requireComplex = false,
  buildingOnly = false,
}) {
  const { user } = useAuth();

  const {
    activeOrganizationId,
    activeRole,
    activeOrganizationKind,
    activeComplexId,
    complexesLoading,
    complexesError,
    complexes,
    reloadComplexes,
  } = useOrganization();

  if (verifiedRoles(user) === null)
    return (
      <Card className="p-7">
        <Alert tone="error">현재 계정의 업무 접근 권한이 없습니다.</Alert>
      </Card>
    );

  if (activeOrganizationId == null)
    return (
      <Card className="grid gap-4 p-7">
        <Alert>
          업무 조직을 먼저 선택해 주세요. 소속 조직이 없다면 가입을 신청할 수
          있습니다.
        </Alert>

        <LinkButton
          to="/organizations/join"
          variant="soft"
          className="justify-self-start"
        >
          조직 가입·초대 수락
        </LinkButton>
      </Card>
    );

  if (
    !canUseOrganizationFeature(
      user,
      {
        activeOrganizationId,
        activeRole,
        activeOrganizationKind,
      },
      { roles, buildingOnly },
    )
  )
    return (
      <Card className="grid gap-4 p-7">
        <Alert tone="error">
          선택한 조직에서는 해당 기능을 이용할 권한이 없습니다.
        </Alert>

        <LinkButton
          to="/member"
          variant="secondary"
          className="justify-self-start"
        >
          대시보드로 돌아가기
        </LinkButton>
      </Card>
    );

  if (
    requireComplex &&
    !["BUILDING", "FACTORY"].includes(activeOrganizationKind)
  )
    return (
      <Card className="p-7">
        <Alert tone="error">
          조직 유형을 확인할 수 없습니다. 회원 정보를 갱신해 주세요.
        </Alert>
      </Card>
    );

  if (requireComplex && activeOrganizationKind === "BUILDING") {
    // 조회 실패 시 기존 권한 보호 정책 유지
    if (complexesError)
      return (
        <Card className="grid gap-4 p-7">
          <Alert tone="error">{complexesError}</Alert>

          <Button
            variant="secondary"
            className="justify-self-start"
            disabled={complexesLoading}
            onClick={reloadComplexes}
          >
            <Icon name="refresh" size={16} />
            다시 조회
          </Button>
        </Card>
      );

    // 유효한 업무 단지가 없는 경우에만 로딩 화면 표시
    if (complexesLoading && activeComplexId == null)
      return (
        <Card className="p-7">
          <div
            role="status"
            className="flex items-center gap-3 text-[13px] text-fixops-muted"
          >
            <Icon
              name="refresh"
              size={18}
              className="animate-spin motion-reduce:animate-none"
            />
            접근 가능한 단지를 확인하고 있습니다…
          </div>
        </Card>
      );

    if (activeComplexId == null)
      return (
        <Card className="p-7">
          <Alert>
            {complexes.length
              ? "상단에서 업무 단지를 선택해 주세요."
              : "접근 가능한 단지가 없습니다. 조직 관리자에게 단지 권한을 문의해 주세요."}
          </Alert>
        </Card>
      );
  }

  return (
    <Outlet
      key={`${activeOrganizationId}:${activeRole}:${requireComplex ? (activeComplexId ?? "none") : "organization"}`}
    />
  );
}
