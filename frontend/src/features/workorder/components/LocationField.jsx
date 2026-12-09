import { Alert, Button, Field } from "../../../components/ui";
import { sameId } from "../utils/ids";
import { locationName } from "../utils/displayNames";

export function LocationField({ ctx, value, onChange, disabled = false }) {
  const active = (ctx.locations ?? [])
    .filter((item) => item.status === "ACTIVE")
    .sort((a, b) =>
      locationName(ctx, a.id).localeCompare(locationName(ctx, b.id), "ko-KR", {
        numeric: true,
        sensitivity: "base",
      }),
    );

  const options = [
    {
      value: "",
      label: ctx.locationsLoading ? "위치 조회 중…" : "작업 위치 선택",
    },

    ...(value && !active.some((item) => sameId(item.id, value))
      ? [
          {
            value: String(value),
            label: `기존 위치: ${locationName(ctx, value)}`,
            disabled: true,
          },
        ]
      : []),

    ...active.map((item) => ({
      value: String(item.id),
      label: locationName(ctx, item.id),
    })),
  ];

  return (
    <div className="grid gap-2">
      <Field
        label="작업 위치"
        as="select"
        searchable
        required
        value={String(value ?? "")}
        options={options}
        disabled={
          disabled ||
          ctx.locationsLoading ||
          Boolean(ctx.locationsError) ||
          active.length === 0
        }
        onChange={(e) => onChange(e.target.value)}
        className="
    disabled:bg-fixops-background
    disabled:text-fixops-muted
    disabled:cursor-not-allowed
    disabled:opacity-100
  "
      />

      {ctx.locationsError && (
        <>
          <Alert tone="error">작업 위치 조회에 실패했습니다.</Alert>

          <Button
            type="button"
            variant="secondary"
            disabled={disabled || ctx.locationsLoading}
            onClick={ctx.reloadLocations}
          >
            {ctx.locationsLoading ? "조회 중…" : "다시 조회"}
          </Button>
        </>
      )}

      {!ctx.locationsLoading && !ctx.locationsError && active.length === 0 && (
        <Alert>등록된 활성 작업 위치가 없습니다.</Alert>
      )}
    </div>
  );
}
