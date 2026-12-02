import { inScope, sameId } from "./ids";

export function assetName(ctx, assetId) {
  if (assetId == null || assetId === "") return "미지정";
  const asset = (ctx.assets ?? []).find((item) => sameId(item.id, assetId));
  if (asset) return asset.name || "설비 이름 확인 불가";
  if (ctx.assetsLoading) return "설비 이름 조회 중…";
  if (ctx.assetsError) return "설비 이름 조회 실패";
  return "설비 이름 확인 불가";
}

// 신규 등록에 사용할 수 있는 선택한 위치의 활성 설비
export function selectableAssets(ctx, locationId) {
  if (locationId == null || locationId === "" || ctx.assetsLoading || ctx.assetsError) {
    return [];
  }

  return (ctx.assets ?? [])
    .filter((item) =>
      inScope(item, ctx.scope) &&
      sameId(item.locationId, locationId) &&
      item.status === "ACTIVE",
    )
    .sort((a, b) =>
      String(a.name ?? "").localeCompare(String(b.name ?? ""), "ko-KR", {
        numeric: true,
        sensitivity: "base",
      }),
    );
}
