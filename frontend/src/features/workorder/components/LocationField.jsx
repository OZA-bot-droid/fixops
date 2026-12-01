import { Alert, Button, Field } from "../../../components/ui";
import { sameId } from "../utils/ids";
import { locationName } from "../utils/displayNames";

export function LocationField({ ctx, value, onChange, disabled = false }) {
  const active = (ctx.locations ?? []).filter(
    (item) => item.status === "ACTIVE",
  );

  return (
    <div className="grid gap-2">
      <Field
        label="작업 위치"
        as="select"
        required
        value={value ?? ""}
        disabled={
          disabled ||
          ctx.locationsLoading ||
          Boolean(ctx.locationsError) ||
          active.length === 0
        }
        onChange={(e) => onChange(e.target.value)}
        className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
      >
        <option value="">
          {ctx.locationsLoading ? "위치 조회 중…" : "작업 위치 선택"}
        </option>

        {value && !active.some((item) => sameId(item.id, value)) && (
          <option value={value} disabled>
            기존 위치: {locationName(ctx, value)}
          </option>
        )}

        {active.map((item) => (
          <option key={item.id} value={item.id}>
            {locationName(ctx, item.id)}
          </option>
        ))}
      </Field>

      {ctx.locationsError && (
        <>
          <Alert tone="error">작업 위치 조회에 실패했습니다.</Alert>

          <Button
            type="button"
            variant="secondary"
            onClick={ctx.reloadLocations}
          >
            다시 조회
          </Button>
        </>
      )}

      {!ctx.locationsLoading && !ctx.locationsError && active.length === 0 && (
        <Alert>등록된 활성 작업 위치가 없습니다.</Alert>
      )}
    </div>
  );
}
