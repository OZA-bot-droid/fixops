import { listMembers } from "../member/organizationApi";
import { useOrganization } from "../member/OrganizationProvider";
import useLoad from "./tabs/useLoad";

/**
 * 기사 이름 (2026-12-07) — 사용 기록에는 회원 번호(usedBy)만 있어서, 이름은 Member 서비스에서 가져온다.
 *   ✅ GET /organizations/{id}/members (조직 구성원 목록, ADMIN 만 볼 수 있다)
 *   100명씩 끝까지 받아 { 회원 번호 → 이름 } 표를 만든다. 작업지시 화면(useMemberNames)과 같은 방법.
 *   enabled 가 false(기술자)면 부르지 않는다 → 이름 대신 "회원 #번호"
 *   status 기본값이 ACTIVE 라, 조직을 떠난 회원은 이름 없이 번호로 보인다.
 */
export function useMemberNames(enabled) {
  const { activeOrganizationId } = useOrganization();
  const query = useLoad(async (signal) => {
    if (!enabled || activeOrganizationId == null) return new Map();
    const names = new Map();
    const size = 100;
    for (let page = 0; page < 50; page += 1) {   // 최대 5,000명 (끝없이 돌지 않게)
      const rows = await listMembers(activeOrganizationId, page, size, signal);
      if (!Array.isArray(rows)) break;
      rows.forEach((r) => names.set(Number(r.member_id), r.display_name));
      if (rows.length < size) break;
    }
    return names;
  }, [enabled, activeOrganizationId]);
  return { names: query.data || new Map(), loading: query.loading, error: query.error };
}
