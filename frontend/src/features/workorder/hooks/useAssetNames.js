import { listAssets } from "../../asset/assetApi";
import { inScope } from "../utils/ids";
import { useQuery } from "./useQuery";

export function useAssetNames(scope, role, actor, building) {
  const { organizationId, complexId } = scope;
  const enabled =
    ["ADMIN", "TECHNICIAN"].includes(role) &&
    actor != null &&
    organizationId != null &&
    (!building || complexId != null);

  const key = JSON.stringify([
    "assetNames",
    actor,
    role,
    organizationId,
    complexId,
    enabled,
  ]);

  const query = useQuery(key, async (signal) => {
    if (!enabled) return [];
    const assets = await listAssets(organizationId, complexId, signal);
    return assets.filter((asset) => inScope(asset, scope));
  });

  return {
    assets: enabled && !query.loading && !query.error ? (query.data ?? []) : [],
    assetsLoading: enabled && query.loading,
    assetsError: enabled ? query.error : "",
    reloadAssets: query.reload,
  };
}
