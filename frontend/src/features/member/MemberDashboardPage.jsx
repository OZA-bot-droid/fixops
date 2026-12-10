import AdminStatisticsAuditPanel from "./AdminStatisticsAuditPanel";
import {allowsStatisticsAudit} from "./statisticsAuditPolicy.mjs";
import {memberRouteAllowed} from "./memberManagementPolicy.mjs";
import {allowsBusinessRoute} from "./businessPermissionPolicy.mjs";
import AdminStatisticsPanel from "./AdminStatisticsPanel";
import { allowsAdminOperation } from "./businessPermissionPolicy.mjs";
import LinkButton from "../../components/ui/LinkButton";
import { isHousehold } from "./onboardingPolicy";
import { useAuth } from "./AuthProvider";
import { useOrganization } from "./OrganizationProvider";
import {
  canApplyOrganization,
  canJoinOrganization,
} from "./onboardingPolicy";
import { Card } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";

const roles = {
  ADMIN: "조직 관리자",
  TECHNICIAN: "현장 기술자",
  USER: "일반 사용자",
};
function ActionCard({ title, description, to, label }) {
  return (
    <Card className="grid content-start gap-3 p-6">
      <h2 className="text-lg font-semibold">{title}</h2>
      <p className="text-sm text-fixops-muted">{description}</p>
      <div>
        <LinkButton to={to}>{label}</LinkButton>
      </div>
    </Card>
  );
}
export default function MemberDashboardPage() {
  const { user } = useAuth();
  const scope = useOrganization();
  const memberships = Array.isArray(user?.memberships) ? user.memberships : [];
  const platform = user?.platformAdmin === true;
  const household = isHousehold(user);
  const verified = household || user?.emailVerified === true;
  const active = scope.activeOrganizationId != null;
  const role = scope.activeRole;
  const building = scope.activeOrganizationKind === "BUILDING";
  const headline = platform
    ? "플랫폼 운영 관리"
    : !verified
      ? "이메일 인증을 완료해 주세요"
      : !memberships.length
        ? "소속 시설을 연결해 주세요"
        : !active
          ? "조직 소속 확인이 필요합니다"
          : `${roles[role] || "구성원"} 업무 현황`;
  const description = platform
    ? "신규 조직과 단지 관리권 신청을 확인하세요."
    : !verified
      ? "이메일 인증 후 조직 이용을 진행할 수 있습니다."
      : !memberships.length
        ? "관리자 초대를 수락하거나 조직 개설을 진행하세요. 아파트 입주민은 관리사무소에서 세대 계정을 발급받으세요."
        : !active
          ? "관리자에게 소속 상태를 확인해 주세요."
          : "선택한 조직의 권한에 맞는 업무를 이용하세요.";
  return (
    <>
      <PageHeader
        title="대시보드"
        description="계정 상태와 다음 업무를 확인하세요."
      />
      <Card className="mb-6 grid gap-3 p-7">
        <h2 className="text-xl font-bold">{headline}</h2>
        <p className="text-sm text-fixops-muted">{description}</p>
        {!platform && !verified && (
          <div>
            <LinkButton to="/email-verification" variant="primary">
              이메일 인증하기
            </LinkButton>
          </div>
        )}
      </Card>
      <div className="mb-6 grid gap-4 sm:grid-cols-3">
        {[
          ["내 조직 수", memberships.length],
          ["계정 인증", verified ? "완료" : "미인증"],
          [
            "현재 조직",
            scope.activeOrganizationName || (platform ? "플랫폼" : "미선택"),
          ],
        ].map(([label, value]) => (
          <Card key={label} className="p-5">
            <p className="text-sm text-fixops-muted">{label}</p>
            <p className="mt-3 break-all text-xl font-semibold">{value}</p>
          </Card>
        ))}
      </div>
      {!platform && verified && allowsAdminOperation(scope,"STATISTICS_READ") && <AdminStatisticsPanel key={JSON.stringify([scope.activeOrganizationId,scope.activeComplexId])} organizationId={scope.activeOrganizationId} complexId={building?scope.activeComplexId:null}/>}
      {!platform && verified && !household && allowsStatisticsAudit(scope) && <AdminStatisticsAuditPanel key={JSON.stringify([user?.id,scope.activeOrganizationId,scope.activeComplexId])} organizationId={scope.activeOrganizationId} complexId={building?scope.activeComplexId:null}/>}
      <div className="grid gap-4 lg:grid-cols-2">
        {platform && (
          <>
            <ActionCard
              title="조직 개설 관리"
              description="개설 신청과 초대 내역을 관리합니다."
              to="/platform/organizations"
              label="조직 개설 관리"
            />
            <ActionCard
              title="단지 심사"
              description="단지 관리권 신청을 확인합니다."
              to="/platform/complex-managements"
              label="단지 심사"
            />
          </>
        )}
        {canJoinOrganization(user) && (
          <ActionCard
            title="기존 조직 초대 수락"
            description="관리자에게 받은 초대 코드로 기존 조직에 연결합니다."
            to="/organizations/join"
            label="초대 수락"
          />
        )}
        {canApplyOrganization(user) && (
          <ActionCard
            title="새로운 조직 개설"
            description="신규 조직 개설 신청과 진행 상태를 확인합니다."
            to="/organizations/apply"
            label="조직 개설 신청"
          />
        )}
        {!platform && verified && active && role === "ADMIN" && memberRouteAllowed(scope,"/members/manage") && (
          <ActionCard
            title="구성원 관리"
            description="구성원 초대, 검색 및 역할 변경을 진행합니다."
            to="/members/manage"
            label="회원·역할 관리"
          />
        )}
        {!platform &&
          verified &&
          active &&
          role === "ADMIN" &&
          building &&
          scope.activeComplexId != null && (
            <>
              {allowsBusinessRoute(scope,"/households/manage")&&<ActionCard title="세대 계정 관리" description="세대 계정 발급 및 활성화 정보를 관리합니다." to="/households/manage" label="세대 계정 관리" />}
              {allowsBusinessRoute(scope,"/roster")&&<ActionCard
                title="입주자 명부"
                description="선택된 단지의 명부 업로드 및 검증을 진행합니다."
                to="/roster"
                label="명부 관리"
              />}
            </>
          )}
        {!household && <ActionCard
          title="내 계정"
          description="프로필, 연결된 조직과 보안 설정을 확인합니다."
          to="/profile"
          label="프로필 보기"
        />}
      </div>
    </>
  );
}
