import { listReportAssets, listPublicFacilityCategories } from "../api/reportAssetApi";
import { useQuery } from "./useQuery";
import { buildPublicReportOptions } from "../utils/publicReportOptions.mjs";

export function useReportAssets(base, homeLocationId) {
  const { organizationId, complexId } = base.scope;
  const enabled = base.role === "USER" && base.household && base.building &&
    base.actor != null && organizationId != null && complexId != null && homeLocationId != null;
  const query = useQuery(
    JSON.stringify(["reportAssets", base.actor, organizationId, complexId, homeLocationId, enabled]),
    async (signal) => {
      if (!enabled) return { categories: [], assets: [] };
      const [categories, assets] = await Promise.all([
        listPublicFacilityCategories(organizationId, complexId, signal),
        listReportAssets(organizationId, complexId, signal),
      ]);
      return buildPublicReportOptions(categories, assets, organizationId, homeLocationId);
    },
  );
  const ready = enabled && !query.loading && !query.error;
  return {
    reportCategories: ready ? (query.data?.categories ?? []) : [],
    reportAssets: ready ? (query.data?.assets ?? []) : [],
    reportAssetsLoading: enabled && query.loading,
    reportAssetsError: enabled ? query.error : "",
    reloadReportAssets: query.reload,
  };
}
