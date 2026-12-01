import { Alert, Button, Card, Field } from "../../../components/ui";

export function ResidentScopeField({
  residentUnits,
  value,
  onChange,
  loading,
  error,
  onReload,
}) {
  return (
    <Card className="mb-4 grid gap-3 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="font-bold">본인 세대 정보</h2>

        <Button variant="secondary" disabled={loading} onClick={onReload}>
          새로고침
        </Button>
      </div>

      {loading ? (
        <p className="text-sm text-fixops-muted">
          본인 세대 정보를 조회하고 있습니다.
        </p>
      ) : error ? (
        <Alert tone="error">{error}</Alert>
      ) : residentUnits.length === 0 ? (
        <Alert>
          현재 단지에 등록된 활성 세대가 없습니다. 관리자에게 세대 등록 상태를
          확인해 주세요.
        </Alert>
      ) : (
        <>
          <Field
            label="세대 선택"
            as="select"
            value={value ?? ""}
            disabled={residentUnits.length === 1}
            onChange={(e) => onChange(e.target.value)}
            className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
          >
            <option value="">세대를 선택하세요.</option>

            {residentUnits.map((unit) => (
              <option key={unit.locationId} value={unit.locationId}>
                {unit.buildingNo}동 {unit.unitNo}호
              </option>
            ))}
          </Field>

          <p className="text-sm text-fixops-muted">
            등록된 본인 세대를 기준으로 신고 및 예약을 조회합니다.
          </p>
        </>
      )}
    </Card>
  );
}
