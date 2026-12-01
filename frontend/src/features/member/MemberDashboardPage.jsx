import { Link } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import { useOrganization } from "./OrganizationProvider";
import {
  canApplyOrganization,
  canJoinOrganization,
  canEnrollResident,
} from "./onboardingPolicy";
import { Card, StatusBadge } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";

const roles = {
  ADMIN: "조직 관리자",
  TECHNICIAN: "현장 기술자",
  USER: "일반 사용자",
};
const actionStyle =
  "mt-5 inline-block text-sm font-semibold text-fixops-primary";
function ActionCard({ title, description, to, label }) {
  return (
    <Card className="grid content-start gap-3 p-7">
      <h2 className="text-lg font-semibold">{title}</h2>
      <p className="text-sm text-fixops-muted">{description}</p>
      <div>
        <Link className={actionStyle} to={to}>
          {label} →
        </Link>
      </div>
    </Card>
  );
}
export default function MemberDashboardPage() {
  const { user } = useAuth();
  const scope = useOrganization();
  const memberships = Array.isArray(user?.memberships) ? user.memberships : [];
  const platform = user?.platformAdmin === true;
  const verified = user?.emailVerified === true;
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
          ? "업무 조직을 선택해 주세요"
          : `${roles[role] || "구성원"} 업무 현황`;
  const description = platform
    ? "신규 조직과 단지 관리권 신청을 확인하세요."
    : !verified
      ? "이메일 인증 후 조직 가입 또는 주민 등록을 진행할 수 있습니다."
      : !memberships.length
        ? "조직 가입 신청 또는 주민 등록을 진행하고 각 화면에서 신청 결과를 확인하세요."
        : !active
          ? "상단 조직 선택 메뉴에서 업무 범위를 지정하세요."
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
            <Link to="/email-verification" className={actionStyle}>
              이메일 인증하기 →
            </Link>
          </div>
        )}
      </Card>
      <div className="mb-6 grid gap-5 lg:grid-cols-3">
        {[
          ["내 조직 수", memberships.length],
          ["계정 인증", verified ? "완료" : "미인증"],
          [
            "현재 조직",
            scope.activeOrganizationName || (platform ? "플랫폼" : "미선택"),
          ],
        ].map(([label, value]) => (
          <Card key={label} className="p-7">
            <p className="text-sm text-fixops-muted">{label}</p>
            <div className="mt-5 break-all text-xl font-bold">
              {label === "계정 인증" ? (
                <StatusBadge
                  status={verified ? "VERIFIED" : "PENDING_VERIFICATION"}
                />
              ) : (
                value
              )}
            </div>
          </Card>
        ))}
      </div>
      <div className="grid gap-5 lg:grid-cols-2">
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
            title="조직 가입·초대"
            description="조직을 검색하고 가입 신청 또는 초대 수락, 신청 이력 확인을 진행합니다."
            to="/organizations/join"
            label="조직 가입 및 내역"
          />
        )}
        {canEnrollResident(user) && (
          <ActionCard
            title="주민 등록·세대 연결"
            description="거주 단지를 선택하고 등록 코드로 인증하거나 신청 내역을 확인합니다."
            to="/residents/enroll"
            label="주민 등록 및 내역"
          />
        )}
        {canApplyOrganization(user) && (
          <ActionCard
            title="서비스 도입"
            description="신규 조직 개설 신청과 진행 상태를 확인합니다."
            to="/organizations/apply"
            label="서비스 도입 신청"
          />
        )}
        {!platform && verified && active && role === "ADMIN" && (
          <ActionCard
            title="구성원 관리"
            description="조직 가입 심사, 구성원 검색, 역할 변경을 진행합니다."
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
              <ActionCard
                title="주민 등록 심사"
                description="선택된 단지의 주민 등록 신청을 확인합니다."
                to="/residents/review"
                label="주민 등록 심사"
              />
              <ActionCard
                title="입주자 명부"
                description="선택된 단지의 명부 업로드 및 검증을 진행합니다."
                to="/roster"
                label="명부 관리"
              />
            </>
          )}
        <ActionCard
          title="내 계정"
          description="프로필, 연결된 조직과 보안 설정을 확인합니다."
          to="/profile"
          label="프로필 보기"
        />
      </div>
    </>
  );
}
