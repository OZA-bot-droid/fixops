import { Alert, Button, Field } from "../../../components/ui";
import { sameId } from "../utils/ids";
import { assetName, selectableAssets } from "../utils/assets";

export function AssetField({ ctx, locationId, value, onChange }) {
  const active = selectableAssets(ctx, locationId);
  const unavailableSelection =
    Boolean(value) && !active.some((item) => sameId(item.id, value));
  const options = [
    { value: "", label: "설비 선택 안 함" },
    ...(unavailableSelection
      ? [
          {
            value: String(value),
            label: `기존 설비: ${assetName(ctx, value)}`,
            disabled: true,
          },
        ]
      : []),
    ...active.map((item) => ({
      value: String(item.id),
      label: item.name || "이름 확인 불가",
      description: item.assetCode || "",
    })),
  ];

  return (
    <div className="grid gap-2">
      <Field
        label="설비 (선택)"
        as="select"
        searchable
        value={String(value ?? "")}
        options={options}
        disabled={
          !locationId ||
          (!value && (ctx.assetsLoading || Boolean(ctx.assetsError)))
        }
        onChange={(e) => onChange(e.target.value)}
      />

      {!locationId ? (
        <p className="text-xs text-fixops-muted">
          작업 위치를 먼저 선택해 주세요.
        </p>
      ) : ctx.assetsLoading ? (
        <p className="text-xs text-fixops-muted">설비 목록 조회 중…</p>
      ) : ctx.assetsError ? (
        <>
          <Alert tone="error">설비 목록 조회에 실패했습니다.</Alert>
          <Button
            type="button"
            variant="secondary"
            disabled={ctx.assetsLoading}
            onClick={ctx.reloadAssets}
          >
            {ctx.assetsLoading ? "조회 중…" : "다시 조회"}
          </Button>
        </>
      ) : active.length === 0 ? (
        <p className="text-xs text-fixops-muted">
          해당 위치에 활성 설비가 없습니다.
        </p>
      ) : null}

      {unavailableSelection && !ctx.assetsLoading && !ctx.assetsError && (
        <Alert tone="error">
          기존 설비를 선택할 수 없습니다. 다른 설비를 선택하거나 선택 안 함으로
          변경해 주세요.
        </Alert>
      )}
    </div>
  );
}
