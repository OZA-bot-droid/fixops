import { listMembers } from "../../member/organizationApi";
import { useQuery } from "./useQuery";

export function useMemberNames(scope, role, actor) {
  const { organizationId, complexId } = scope;

  // 관리자만 조직 구성원 목록 조회 가능
  const enabled = role === "ADMIN" && organizationId != null && actor != null;

  const queryKey = JSON.stringify([
    "memberNames",
    actor,
    role,
    organizationId,
    complexId,
    enabled,
  ]);

  const query = useQuery(queryKey, async (signal) => {
    if (!enabled) {
      return [];
    }

    const members = [];
    const size = 100;

    let page = 0;

    // 전체 페이지 조회
    while (true) {
      signal.throwIfAborted();

      const rows = await listMembers(organizationId, page, size, signal);

      if (!Array.isArray(rows)) {
        throw new Error("조직 구성원 응답 형식이 올바르지 않습니다.");
      }

      // 이름 표시에 필요한 정보만 보관
      members.push(
        ...rows.map((row) => ({
          member_id: row.member_id,
          display_name: row.display_name,
          role: row.role,
        })),
      );

      if (rows.length < size) {
        break;
      }

      page++;
    }

    return members;
  });

  return {
    members:
      enabled && !query.loading && !query.error ? (query.data ?? []) : [],

    membersLoading: enabled && query.loading,

    membersError: enabled ? query.error : "",

    reloadMembers: query.reload,
  };
}
