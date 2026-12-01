import { listLocations } from "../../asset/locationApi";
import { useQuery } from "./useQuery";

export function useLocationNames(scope, role, actor, building) {
  const { organizationId, complexId } = scope;

  // 관리자 및 기술자만 장소 목록 조회
  const enabled =
    (role === "ADMIN" || role === "TECHNICIAN") &&
    organizationId != null &&
    actor != null &&
    (!building || complexId != null);

  // 사용자 및 조직·단지별 조회 범위 구분
  const queryKey = JSON.stringify([
    "locationNames",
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

    return await listLocations(organizationId, complexId, signal);
  });

  return {
    locations:
      enabled && !query.loading && !query.error ? (query.data ?? []) : [],

    locationsLoading: enabled && query.loading,

    locationsError: enabled ? query.error : "",

    reloadLocations: query.reload,
  };
}
