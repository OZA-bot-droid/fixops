import { allowsAdminOperation } from "../../member/businessPermissionPolicy.mjs";
import { useOrganization } from "../../member/OrganizationProvider";
import { useAuth } from "../../member/AuthProvider";
import { sameId } from "../utils/ids";
import { useLocationNames } from "./useLocationNames";
import { useMemberNames } from "./useMemberNames";

export function useScope() {
  const o = useOrganization();
  const { user } = useAuth();

  const building = o.activeOrganizationKind === "BUILDING";

  const scope = {
    organizationId: o.activeOrganizationId,
    complexId: building ? o.activeComplexId : null,
  };

  // 현재 선택한 단지
  const complex = o.complexes.find((item) => sameId(item.id, scope.complexId));

  // 관리자 및 기술자의 장소 목록 조회
  const locationData = useLocationNames(
    scope,
    o.activeRole,
    user?.id,
    building,
  );

  // 회원 목록
  const memberData = useMemberNames(scope, o.activeRole, user?.id);

  return {
    scope,

    role: o.activeRole,
    household: user?.accountType === "HOUSEHOLD",
    hasOperation: code=>allowsAdminOperation(o,code),

    actor: user?.id,

    actorName: user?.name ?? null,

    orgName: o.activeOrganizationName,

    complexName: complex?.display_name ?? complex?.displayName ?? null,

    building,

    // 장소 목록 정보 추가
    ...locationData,

    ...memberData,
  };
}
