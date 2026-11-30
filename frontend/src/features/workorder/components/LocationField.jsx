import { Field } from "../../../components/ui";
import { listLocations } from "../../asset/locationApi";
import { useQuery } from "../hooks/useQuery";
import { sameId } from "../utils/ids";

export function LocationField({ scope, value, onChange, disabled = false }) {
  const q = useQuery(JSON.stringify(scope), (s) =>
    listLocations(scope.organizationId, scope.complexId, s),
  );
  const active = (q.data ?? []).filter((x) => x.status === "ACTIVE");
  return (
    <div className="grid gap-2">
      {active.length > 0 ? (
        <Field
          label="작업 위치"
          as="select"
          required
          value={value}
          disabled={disabled}
          onChange={(e) => onChange(e.target.value)}
        >
          <option value="">위치 선택</option>
          {value && !active.some((x) => sameId(x.id, value)) && (
            <option value={value}>기존 위치 #{value}</option>
          )}
          {active.map((x) => (
            <option key={x.id} value={x.id}>
              {x.name} (#{x.id})
            </option>
          ))}
        </Field>
      ) : (
        <Field
          label="장소 ID (임시 통합용)"
          type="number"
          min="1"
          step="1"
          required
          value={value}
          disabled={disabled}
          onChange={(e) => onChange(e.target.value)}
          hint={
            q.loading
              ? "위치 목록 조회 중…"
              : q.error
                ? "위치 목록 조회 불가: 테스트용 실제 장소 ID를 입력하세요."
                : "등록된 활성 위치가 없습니다. 테스트용 실제 ID를 입력하세요."
          }
        />
      )}
    </div>
  );
}
